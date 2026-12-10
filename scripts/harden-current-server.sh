#!/usr/bin/env bash
# 在服务器上收紧 Nginx 暴露面（root 运行）：
#   bash harden-current-server.sh --dry-run   # 只打印将要插入的配置
#   bash harden-current-server.sh             # 备份 → 写入 → nginx -t → reload
#
# 做三件事：
#   1. server_tokens off：不再暴露 nginx/1.24.0 版本号
#   2. 每个 server 块补 nosniff / X-Frame-Options / Referrer-Policy（API 侧 Filter 已加，静态页由这里兜底）
#   3. HTTPS server 块补 HSTS
# 失败时自动回滚到备份配置。
set -Eeuo pipefail
umask 077
cd "$(dirname "$0")"
[[ $(id -u) == 0 ]] || { echo "请使用 root 运行"; exit 1; }
DRY_RUN=false
[[ "${1:-}" == "--dry-run" ]] && DRY_RUN=true

command -v nginx >/dev/null || { echo "找不到 nginx"; exit 1; }
fr_nginx=$(readlink -f /etc/nginx/sites-enabled/familyrecipes)
[[ -f "$fr_nginx" ]] || { echo "找不到 familyrecipes 站点配置"; exit 1; }
nginx -t

python3 - "$fr_nginx" "$DRY_RUN" <<'PY'
from pathlib import Path
import re, sys
path, dry = Path(sys.argv[1]), sys.argv[2] == "true"
source = path.read_text()
changed = False

HEADERS = [
    'add_header X-Content-Type-Options "nosniff" always;',
    'add_header X-Frame-Options "DENY" always;',
    'add_header Referrer-Policy "strict-origin-when-cross-origin" always;',
]

def inject_server(block: str) -> str:
    global changed
    additions = []
    if "server_tokens" not in block:
        additions.append("server_tokens off;")
    for line in HEADERS:
        name = line.split()[1]
        if name not in block:
            additions.append(line)
    if "ssl_certificate" in block and "Strict-Transport-Security" not in block:
        additions.append('add_header Strict-Transport-Security "max-age=15552000; includeSubDomains" always;')
    if not additions:
        return block
    changed = True
    braces = "\n".join("    " + a for a in additions)
    # 在 server { 后插入
    return re.sub(r'(server\s*\{\s*\n)', r'\1' + braces + "\n", block, count=1)

out, idx = [], 0
for match in re.finditer(r'server\s*\{', source):
    start = match.start()
    depth, i = 0, match.end() - 1
    while i < len(source):
        if source[i] == '{': depth += 1
        elif source[i] == '}':
            depth -= 1
            if depth == 0: break
        i += 1
    block = source[start:i + 1]
    out.append(source[idx:start])
    out.append(inject_server(block))
    idx = i + 1
out.append(source[idx:])
result = "".join(out)

if not changed:
    print("配置已是最新，无需修改")
    sys.exit(0)
if dry:
    print(result)
    sys.exit(0)
Path("/tmp/nginx-familyrecipes.harden").write_text(result)
PY

[[ -f /tmp/nginx-familyrecipes.harden ]] || { echo "无需变更"; exit 0; }
fr_backup="/opt/familyrecipes/backups/$(date +%Y%m%d-%H%M%S)-nginx-harden"
mkdir -p "$fr_backup"
cp -p "$fr_nginx" "$fr_backup/familyrecipes.conf"
rollback() { cat "$fr_backup/familyrecipes.conf" > "$fr_nginx"; nginx -t && systemctl reload nginx; }
trap rollback ERR
cat /tmp/nginx-familyrecipes.harden > "$fr_nginx"
rm -f /tmp/nginx-familyrecipes.harden
nginx -t
systemctl reload nginx
trap - ERR
echo "完成。备份：$fr_backup/familyrecipes.conf"
echo "验证：curl -sI https://familyrecipes.live | grep -Ei 'server|strict|x-frame|x-content|referrer'"
