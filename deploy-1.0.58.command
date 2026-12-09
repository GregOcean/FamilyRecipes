#!/bin/bash
# Family Recipes 1.0.58 部署脚本
# 双击运行，或在终端执行：bash deploy-1.0.58.command
# 运行后会上传并部署已打包好的 1.0.58，不会重新构建。
# 出现 password 提示时，输入服务器 root 密码。
set -euo pipefail

cd "$(dirname "$0")"

VERSION="1.0.58"
BUNDLE="familyrecipes-release/${VERSION}"
APK="${BUNDLE}/FamilyRecipes-${VERSION}.apk"

if [[ ! -f "$APK" || ! -f "${BUNDLE}/SHA256SUMS" || ! -f "${BUNDLE}/VERSION" ]]; then
  echo "找不到完整的 1.0.58 发布包：${BUNDLE}"
  echo "请先执行：bash deploy-current.command --build-only"
  exit 1
fi

if [[ "$(cat "${BUNDLE}/VERSION")" != "$VERSION" ]]; then
  echo "发布包版本不一致：${BUNDLE}/VERSION"
  exit 1
fi

echo "即将部署 Family Recipes ${VERSION} 到 familyrecipes.live"
echo "APK：${APK}"
echo "SHA256：$(shasum -a 256 "$APK" | awk '{print $1}')"
echo "部署前会校验 SHA256SUMS；服务器会先备份数据库、旧 JAR、APK 和 Nginx 配置。"
echo

bash scripts/publish-release.sh "${VERSION}"
