#!/bin/bash
# Family Recipes 通用部署脚本
#
# 流程：确定版本号 → （按需）递增 build.gradle → 跑后端测试 → 打包后端 JAR 与 release APK
#       → 校验发布包 → 上传部署 → 线上验收
#
# 用法：
#   bash deploy.command                     # 打包并部署 build.gradle 里的当前版本
#   bash deploy.command --next              # 自动把版本号 +1（1.1.3→1.1.4, code+1）后打包部署
#   bash deploy.command --version=1.1.4 --code=64   # 指定目标版本
#   bash deploy.command --yes               # 跳过 BUILD / DEPLOY 两次确认
#   bash deploy.command --build-only        # 只打包，不部署
#   bash deploy.command --existing          # 直接部署已打好的包，不重新构建
#   bash deploy.command --skip-tests        # 跳过后端测试（不推荐）
#   bash deploy.command --dry-run           # 只打印计划，不改文件、不构建、不部署
#
# 说明：
#   - 版本号以 android/app/build.gradle 为准；发布包放在 familyrecipes-release/<版本>/。
#   - 同版本包已存在时先归档到 familyrecipes-release/archive/ 再重打。
#   - 服务器部署脚本会先备份数据库、旧 JAR、APK 和 Nginx 配置，失败自动回滚。
#   - 出问题回滚：在服务器 /opt/familyrecipes/backups/ 下取最近一次备份还原即可。
#
# 服务器 SSH：root@152.42.242.92（publish-release.sh 会提示输入密码；可用 FR_REMOTE 改成 ssh 别名）

set -euo pipefail

FR_ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$FR_ROOT"

MODE="build-deploy"
ASSUME_YES=0
RUN_TESTS=1
DRY_RUN=0
NEXT_VERSION=0
TARGET_VERSION=""
TARGET_CODE=""

for arg in "$@"; do
  case "$arg" in
    --existing) MODE="existing" ;;
    --build-only) MODE="build-only" ;;
    --yes|-y) ASSUME_YES=1 ;;
    --skip-tests) RUN_TESTS=0 ;;
    --dry-run) DRY_RUN=1 ;;
    --next) NEXT_VERSION=1 ;;
    --version=*) TARGET_VERSION="${arg#*=}" ;;
    --code=*) TARGET_CODE="${arg#*=}" ;;
    --help|-h)
      awk 'NR > 1 && /^set -euo pipefail/ { exit } NR > 1 { sub(/^# ?/, ""); print }' "$0"
      exit 0
      ;;
    *)
      echo "未知参数：$arg" >&2
      echo "用 bash deploy.command --help 查看用法" >&2
      exit 2
      ;;
  esac
done

read -r CUR_VERSION CUR_CODE < <(python3 - <<'PY'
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

CUR_CODE=$((CUR_CODE))

# 目标版本：--next 自动 +1，否则默认沿用 build.gradle 当前版本
if [[ "$NEXT_VERSION" -eq 1 ]]; then
  [[ -z "$TARGET_VERSION" ]] || { echo "--next 与 --version 不能同时使用。" >&2; exit 2; }
  TARGET_VERSION=$(python3 - "$CUR_VERSION" <<'PY'
import sys
parts = sys.argv[1].split('.')
parts[-1] = str(int(parts[-1]) + 1)
print('.'.join(parts))
PY
)
  [[ -n "$TARGET_CODE" ]] || TARGET_CODE=$((CUR_CODE + 1))
fi
TARGET_VERSION="${TARGET_VERSION:-$CUR_VERSION}"
TARGET_CODE="${TARGET_CODE:-$CUR_CODE}"

BUNDLE="familyrecipes-release/${TARGET_VERSION}"
APK="${BUNDLE}/FamilyRecipes-${TARGET_VERSION}.apk"

# 决定是否需要改版本号：只允许上调，不允许降级
NEED_BUMP=0
if [[ "$CUR_VERSION" == "$TARGET_VERSION" ]]; then
  if [[ "$CUR_CODE" != "$TARGET_CODE" ]]; then
    echo "提示：build.gradle 已是 ${TARGET_VERSION}，versionCode 为 ${CUR_CODE}（目标 ${TARGET_CODE}），按现有 versionCode 继续。"
    TARGET_CODE="$CUR_CODE"
  fi
else
  if ! python3 - "$TARGET_VERSION" "$CUR_VERSION" <<'PYVER'
import sys
def key(v): return [int(x) if x.isdigit() else 0 for x in v.split('.')]
raise SystemExit(0 if key(sys.argv[1]) > key(sys.argv[2]) else 1)
PYVER
  then
    echo "目标版本 ${TARGET_VERSION} 不高于当前 ${CUR_VERSION}，只能升级。" >&2
    exit 1
  fi
  if [[ "$TARGET_CODE" -le "$CUR_CODE" ]]; then
    echo "目标 versionCode ${TARGET_CODE} 必须大于当前 ${CUR_CODE}（Android 用 versionCode 判断升级）。" >&2
    exit 1
  fi
  NEED_BUMP=1
fi

echo "============================================================"
echo " Family Recipes 发布"
echo " 当前：${CUR_VERSION} (versionCode ${CUR_CODE})"
echo " 目标：${TARGET_VERSION} (versionCode ${TARGET_CODE})"
echo " 分支：$(git branch --show-current 2>/dev/null || echo unknown)  提交：$(git rev-parse --short HEAD 2>/dev/null || echo unknown)"
echo " 模式：${MODE}   测试：$( [[ "$RUN_TESTS" -eq 1 ]] && echo 开 || echo 关 )"
echo "============================================================"

DIRTY_COUNT=$(git status --porcelain --untracked-files=normal -- android backend scripts | wc -l | tr -d ' ')
if [[ "$DIRTY_COUNT" != "0" && "$MODE" != "existing" ]]; then
  echo "注意：构建目录有 ${DIRTY_COUNT} 个未提交改动，本次发布会包含工作区当前代码。"
  git status --short -- android backend scripts | sed 's/^/  /'
  echo
fi

if [[ "$NEED_BUMP" -eq 1 ]]; then
  echo "将把 android/app/build.gradle 改为 versionCode ${TARGET_CODE} / versionName \"${TARGET_VERSION}\""
fi

if [[ "$MODE" == "existing" ]]; then
  [[ -f "$APK" && -f "${BUNDLE}/SHA256SUMS" && -f "${BUNDLE}/VERSION" ]] || {
    echo "找不到完整的 ${TARGET_VERSION} 发布包：${BUNDLE}" >&2
    echo "请先执行：bash deploy.command --build-only" >&2
    exit 1
  }
fi

if [[ "$DRY_RUN" -eq 1 ]]; then
  echo
  echo "DRY RUN：未修改文件、未测试、未构建、未部署。"
  if [[ "$MODE" == "existing" ]]; then
    echo "将校验并部署已有包：${APK}"
  else
    echo "将执行：版本号$( [[ "$NEED_BUMP" -eq 1 ]] && echo 更新 )→后端测试$( [[ "$RUN_TESTS" -eq 1 ]] && echo 执行 || echo 跳过 )→打包 ${TARGET_VERSION}→部署。"
    [[ -d "$BUNDLE" ]] && echo "已存在同版本发布包，会先归档到 familyrecipes-release/archive/。"
  fi
  echo "发布包路径：${BUNDLE}"
  exit 0
fi

# 预检：签名与构建工具
[[ -f android/keystore.properties ]] || { echo "缺少 android/keystore.properties，无法打 release 包。" >&2; exit 1; }
[[ -f backend/pom.xml ]] || { echo "缺少 backend/pom.xml。" >&2; exit 1; }

# 版号更新
if [[ "$NEED_BUMP" -eq 1 ]]; then
  python3 - "$TARGET_VERSION" "$TARGET_CODE" <<'PY'
import re, sys
from pathlib import Path
version, code = sys.argv[1], sys.argv[2]
p = Path('android/app/build.gradle')
s = p.read_text()
s, n1 = re.subn(r'(versionCode\s+)\d+', rf'\g<1>{code}', s, count=1)
s, n2 = re.subn(r'(versionName\s+)"[^"]+"', rf'\g<1>"{version}"', s, count=1)
assert n1 == 1 and n2 == 1, 'versionCode/versionName 替换失败'
p.write_text(s)
print(f'已更新：versionCode {code} / versionName "{version}"')
PY
fi

# 后端测试
if [[ "$MODE" != "existing" && "$RUN_TESTS" -eq 1 ]]; then
  FR_MVN=""
  for candidate in "${MAVEN_BIN:-}" "$(command -v mvn || true)" \
      "/Applications/IntelliJ IDEA.app/Contents/plugins/maven-plugin/lib/maven3/bin/mvn" \
      "/tmp/apache-maven-3.9.9/bin/mvn" "/tmp/apache-maven-3.9.16/bin/mvn"; do
    if [[ -n "$candidate" && -x "$candidate" ]]; then FR_MVN="$candidate"; break; fi
  done
  if [[ -n "$FR_MVN" ]]; then
    echo "==> 后端测试：$FR_MVN -q test"
    (cd backend && "$FR_MVN" -q test)
    echo "==> 后端测试通过"
  else
    echo "警告：未找到 Maven，跳过测试（打包时若 Docker 可用会用容器里的 Maven）。" >&2
  fi
  echo "==> Seed 脚本测试"
  (cd backend/scripts/seed && python3 -m unittest test_import_catalog.py test_normalize_catalog.py test_recipe_text.py -q)
  echo "==> Seed 测试通过"
fi

if [[ "$MODE" == "build-deploy" || "$MODE" == "build-only" ]]; then
  if [[ -d "$BUNDLE" ]]; then
    if [[ "$ASSUME_YES" -eq 0 ]]; then
      echo
      read -r -p "将归档旧 ${TARGET_VERSION} 包并重打，确认请输入 BUILD： " ANSWER
      [[ "$ANSWER" == "BUILD" ]] || { echo "已取消。"; exit 1; }
    fi
    ARCHIVE_DIR="familyrecipes-release/archive"
    mkdir -p "$ARCHIVE_DIR"
    ARCHIVE="${ARCHIVE_DIR}/${TARGET_VERSION}-$(date +%Y%m%d-%H%M%S)"
    mv "$BUNDLE" "$ARCHIVE"
    echo "旧包已归档：${ARCHIVE}"
    trap 'status=$?; if [[ $status -ne 0 && -d "$ARCHIVE" && ! -e "$BUNDLE" ]]; then mv "$ARCHIVE" "$BUNDLE"; echo "构建失败，已恢复旧发布包。" >&2; fi; exit $status' EXIT
  fi

  echo
  echo "==> 打包后端 JAR + release APK（可能需要几分钟）"
  bash scripts/prepare-release.sh "$TARGET_VERSION"

  [[ -f "$APK" ]] || { echo "构建结束但找不到 ${APK}" >&2; exit 1; }
fi

if [[ "$MODE" == "build-only" ]]; then
  echo
  echo "已打包，未部署：${BUNDLE}"
  echo "APK SHA256：$(shasum -a 256 "$APK" | awk '{print $1}')"
  exit 0
fi

# 部署
echo
echo "立即部署 ${TARGET_VERSION} 到 familyrecipes.live。"
echo "服务器会先备份数据库、旧 JAR、APK 和 Nginx 配置，失败自动回滚。"
echo "SSH 提示 password 时，输入服务器 root 密码。"
if [[ "$ASSUME_YES" -eq 0 ]]; then
  read -r -p "确认部署请输入 DEPLOY： " ANSWER
  [[ "$ANSWER" == "DEPLOY" ]] || { echo "已取消部署；本地发布包保留在 ${BUNDLE}。"; exit 1; }
fi

bash scripts/publish-release.sh "$TARGET_VERSION"

# 线上验收
echo
echo "==> 线上验收"
fr_fail=0
code=$(curl -s -o /dev/null -w "%{http_code}" --max-time 20 https://api.familyrecipes.live/api/config/catalog-summary || true)
[[ "$code" == "200" ]] && echo "  API 健康检查：200 OK" || { echo "  API 健康检查异常：${code}" >&2; fr_fail=1; }

code=$(curl -s -o /dev/null -w "%{http_code}" --max-time 20 https://familyrecipes.live/ || true)
[[ "$code" == "200" ]] && echo "  官网首页：200 OK" || { echo "  官网首页异常：${code}" >&2; fr_fail=1; }

online_version=$(curl -fsS --max-time 20 https://familyrecipes.live/apk/release.json | python3 -c 'import json,sys; print(json.load(sys.stdin).get("version",""))' 2>/dev/null || true)
if [[ "$online_version" == "$TARGET_VERSION" ]]; then
  echo "  下载页版本：${online_version}"
else
  echo "  下载页版本不符：期望 ${TARGET_VERSION}，实际 ${online_version:-未知}" >&2
  fr_fail=1
fi

if [[ "$fr_fail" -ne 0 ]]; then
  echo
  echo "警告：部分验收项未通过，请手动检查 https://familyrecipes.live 与 App。" >&2
  exit 1
fi

echo
echo "部署完成：${TARGET_VERSION}。已安装用户会在下次启动时收到升级提示。"
