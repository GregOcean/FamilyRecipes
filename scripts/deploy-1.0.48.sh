#!/usr/bin/env bash
# Build (if needed), verify, upload and deploy Family Recipes 1.0.48 to production.
set -euo pipefail
fr_root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$fr_root"
fr_version=1.0.48
fr_bundle="$fr_root/familyrecipes-release/$fr_version"

if [[ ! -f "$fr_bundle/SHA256SUMS" || ! -f "$fr_bundle/VERSION" ]]; then
  echo "==> 本地没有完整发布包，先打包 $fr_version"
  bash scripts/prepare-release.sh "$fr_version"
fi

if [[ "$(cat "$fr_bundle/VERSION")" != "$fr_version" ]]; then
  echo "发布包版本不一致：$fr_bundle/VERSION" >&2
  exit 1
fi
(cd "$fr_bundle" && shasum -a 256 -c SHA256SUMS)

echo "==> 上传并部署到 familyrecipes.live"
echo "    SSH 会提示输入服务器密码；请不要把密码写进脚本。"
bash scripts/publish-release.sh "$fr_version"
