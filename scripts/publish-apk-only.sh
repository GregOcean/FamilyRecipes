#!/usr/bin/env bash
# 只更新 Android 安装包与 release.json，不碰后端、不跑数据库迁移。
set -Eeuo pipefail
cd "$(dirname "$0")"
[[ $(id -u) == 0 ]] || { echo "请使用 root 运行"; exit 1; }
fr_version="${1:?用法: publish-apk-only.sh 1.1.4}"
[[ "$fr_version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo '版本格式错误'; exit 1; }
fr_apk="FamilyRecipes-${fr_version}.apk"
[[ -f "$fr_apk" ]] || { echo "找不到 $fr_apk"; exit 1; }
fr_dir=/var/www/familyrecipes-apk
[[ -d "$fr_dir" ]] || { echo "找不到 $fr_dir"; exit 1; }
install -m 0644 "$fr_apk" "$fr_dir/FamilyRecipes-${fr_version}.apk.next"
mv "$fr_dir/FamilyRecipes-${fr_version}.apk.next" "$fr_dir/FamilyRecipes-${fr_version}.apk"
install -m 0644 "$fr_apk" "$fr_dir/FamilyRecipes-latest.apk.next"
mv "$fr_dir/FamilyRecipes-latest.apk.next" "$fr_dir/FamilyRecipes-latest.apk"
python3 - "$fr_version" <<'PYMETA'
import datetime, json, os, sys
from pathlib import Path
version = sys.argv[1]
root = Path('/var/www/familyrecipes-apk')
apk = root / f'FamilyRecipes-{version}.apk'
data = dict(version=version, url=f'/apk/FamilyRecipes-{version}.apk',
            bytes=apk.stat().st_size,
            publishedAt=datetime.datetime.now(datetime.timezone.utc).isoformat())
tmp = root / 'release.json.next'
tmp.write_text(json.dumps(data))
os.chmod(tmp, 0o644)
tmp.replace(root / 'release.json')
PYMETA
curl -fsS --max-time 60 --resolve familyrecipes.live:443:127.0.0.1 \
  "https://familyrecipes.live/apk/FamilyRecipes-${fr_version}.apk" -o /tmp/verify.apk
cmp "$fr_apk" /tmp/verify.apk
rm -f /tmp/verify.apk
echo "安装包已更新：${fr_version}（后端未重启，数据库未改动）"
