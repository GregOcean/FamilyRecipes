#!/bin/bash
# Family Recipes 1.0.54 部署脚本
# 双击运行，或在终端执行：bash deploy-1.0.54.command
# 运行后会提示输入服务器 root 密码；脚本只上传并部署已打包好的 1.0.54，不会重新构建。
set -euo pipefail

cd "$(dirname "$0")"

VERSION="1.0.54"
BUNDLE="familyrecipes-release/${VERSION}"

if [[ ! -f "${BUNDLE}/FamilyRecipes-${VERSION}.apk" ]]; then
  echo "找不到发布包：${BUNDLE}/FamilyRecipes-${VERSION}.apk"
  echo "请先执行：GRADLE_USER_HOME=\"$HOME/.gradle\" bash scripts/prepare-release.sh ${VERSION}"
  exit 1
fi

echo "即将部署 Family Recipes ${VERSION} 到 familyrecipes.live"
echo "出现 password 提示时，输入服务器 root 密码。"
echo

bash scripts/publish-release.sh "${VERSION}"
