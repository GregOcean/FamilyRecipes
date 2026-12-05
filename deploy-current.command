#!/bin/bash
# Family Recipes 通用发布脚本
#
# 默认行为：从当前源码重新打包当前版本，然后部署到 familyrecipes.live。
# 如果同版本发布包已存在，会先归档旧包，再重新构建（避免 prepare-release.sh 拒绝覆盖）。
#
# 用法：
#   bash deploy-current.command                 # 重新打包 + 部署（双击也可）
#   bash deploy-current.command --existing      # 只部署已有发布包，不重新构建
#   bash deploy-current.command --build-only    # 只打包，不部署
#   bash deploy-current.command --yes           # 跳过确认（脚本化）
#   bash deploy-current.command --dry-run       # 只检查环境并打印计划，不构建、不部署
#   bash deploy-current.command --allow-dirty   # 允许未提交改动参与构建（不推荐）
#
# 注意：Android 用 versionCode 判断升级。若 versionCode 没变，已安装用户不会收到“升级”，
# 只能覆盖安装。要正式发版，请先递增 android/app/build.gradle 里的 versionCode/versionName。

set -euo pipefail

FR_ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$FR_ROOT"

MODE="build-deploy"
ASSUME_YES=0
ALLOW_DIRTY=0
DRY_RUN=0

for arg in "$@"; do
  case "$arg" in
    --existing) MODE="existing" ;;
    --build-only) MODE="build-only" ;;
    --yes|-y) ASSUME_YES=1 ;;
    --dry-run) DRY_RUN=1 ;;
    --allow-dirty) ALLOW_DIRTY=1 ;;
    --help|-h)
      awk 'NR > 1 && /^set -euo pipefail/ { exit } NR > 1 { sub(/^# ?/, ""); print }' "$0"
      exit 0
      ;;
    *)
      echo "未知参数：$arg" >&2
      echo "用 bash deploy-current.command --help 查看用法" >&2
      exit 2
      ;;
  esac
done

read -r VERSION VERSION_CODE < <(python3 - <<'PY'
import re
from pathlib import Path
s = Path('android/app/build.gradle').read_text()
name = re.search(r'versionName\s+"([^"]+)"', s)
code = re.search(r'versionCode\s+(\d+)', s)
if not name or not code:
    raise SystemExit('无法从 android/app/build.gradle 读取 versionCode/versionName')
print(name.group(1), code.group(1))
PY
)

[[ "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "无法读取版本号（得到：${VERSION}）" >&2; exit 1; }
[[ "$VERSION_CODE" =~ ^[0-9]+$ ]] || { echo "无法读取 versionCode（得到：${VERSION_CODE}）" >&2; exit 1; }

BUNDLE="familyrecipes-release/${VERSION}"
APK="${BUNDLE}/FamilyRecipes-${VERSION}.apk"
COMMIT="$(git rev-parse --short HEAD 2>/dev/null || echo unknown)"
BRANCH="$(git branch --show-current 2>/dev/null || echo unknown)"

echo "============================================================"
echo " Family Recipes 发布"
echo " 版本：${VERSION}  (versionCode ${VERSION_CODE})"
echo " 分支：${BRANCH}  提交：${COMMIT}"
echo " 模式：${MODE}"
echo "============================================================"

if [[ "$MODE" != "existing" && "$ALLOW_DIRTY" -eq 0 ]]; then
  if [[ -n "$(git status --porcelain --untracked-files=normal -- android backend scripts)" ]]; then
    echo "构建相关目录有未提交改动，发布包会混入这些内容。" >&2
    echo "请先提交；或明确使用 --allow-dirty。" >&2
    git status --short -- android backend scripts >&2
    exit 1
  fi
fi

STALE=0
if [[ -f "${BUNDLE}/VERSION" ]]; then
  NEWER="$(find android/app/src/main backend/src/main -type f -newer "${BUNDLE}/VERSION" -print -quit 2>/dev/null || true)"
  [[ -n "$NEWER" ]] && STALE=1
fi

if [[ -d "$BUNDLE" ]]; then
  echo "发现已有发布包：${BUNDLE}"
  [[ "$STALE" -eq 1 ]] && echo "警告：源码比发布包新，现有包不包含最新改动。"
else
  echo "当前版本还没有本地发布包，将先构建。"
fi

if [[ "$MODE" == "existing" ]]; then
  [[ -f "$APK" ]] || { echo "找不到 ${APK}，不能使用 --existing。" >&2; exit 1; }
  [[ "$STALE" -eq 1 ]] && echo "注意：你选择部署旧包，最新源码不会上线。" >&2
fi

if [[ "$DRY_RUN" -eq 1 ]]; then
  echo
  echo "DRY RUN：检查通过，未构建、未部署。"
  if [[ "$MODE" == "existing" ]]; then
    echo "将部署已有包：${APK}"
  else
    echo "将用当前源码构建 ${VERSION}，然后部署。"
    [[ -d "$BUNDLE" ]] && echo "现有同版本包会先归档到 familyrecipes-release/archive/。"
  fi
  exit 0
fi

if [[ "$MODE" == "build-deploy" || "$MODE" == "build-only" ]]; then
  if [[ -d "$BUNDLE" ]]; then
    if [[ "$ASSUME_YES" -eq 0 ]]; then
      echo
      echo "将归档旧包，并用当前源码重打 ${VERSION}。"
      echo "如果 versionCode 没有递增，Android 不会把它识别为升级，只能覆盖安装。"
      echo "正式发版建议先递增 versionCode/versionName，再运行本脚本。"
      read -r -p "确认重打请输入 REBUILD： " ANSWER
      [[ "$ANSWER" == "REBUILD" ]] || { echo "已取消。"; exit 1; }
    fi
    ARCHIVE_DIR="familyrecipes-release/archive"
    mkdir -p "$ARCHIVE_DIR"
    ARCHIVE="${ARCHIVE_DIR}/${VERSION}-$(date +%Y%m%d-%H%M%S)"
    mv "$BUNDLE" "$ARCHIVE"
    echo "旧包已归档：${ARCHIVE}"
    trap 'status=$?; if [[ $status -ne 0 && -d "$ARCHIVE" && ! -e "$BUNDLE" ]]; then mv "$ARCHIVE" "$BUNDLE"; echo "构建失败，已恢复旧发布包。" >&2; fi; exit $status' EXIT
  fi

  echo
  echo "==> 构建 backend JAR + release APK（可能需要几分钟）"
  bash scripts/prepare-release.sh "$VERSION"

  [[ -f "$APK" ]] || { echo "构建结束但找不到 ${APK}" >&2; exit 1; }
fi

if [[ "$MODE" == "build-only" ]]; then
  echo
  echo "已打包，未部署：${BUNDLE}"
  exit 0
fi

[[ -f "${BUNDLE}/SHA256SUMS" ]] || { echo "发布包缺少 SHA256SUMS：${BUNDLE}" >&2; exit 1; }

echo
echo "即将部署 ${VERSION} 到 familyrecipes.live（服务器 root@152.42.242.92）。"
echo "部署脚本会先备份数据库、旧 JAR、APK 和 Nginx 配置；失败会回滚。"
echo "SSH 提示 password 时，输入服务器 root 密码。"

if [[ "$ASSUME_YES" -eq 0 ]]; then
  read -r -p "确认部署请输入 DEPLOY： " ANSWER
  [[ "$ANSWER" == "DEPLOY" ]] || { echo "已取消部署；本地发布包保留在 ${BUNDLE}。"; exit 1; }
fi

echo
bash scripts/publish-release.sh "$VERSION"
echo
echo "部署流程结束。请打开 https://familyrecipes.live 检查首页、图片和 /apk/ 下载。"
