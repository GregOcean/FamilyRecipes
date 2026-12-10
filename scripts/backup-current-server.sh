#!/usr/bin/env bash
# 服务器端数据备份（在服务器上以 root 运行）：
#   bash backup-current-server.sh              # 备份一次，保留最近 14 份
#   bash backup-current-server.sh 30           # 备份一次，保留最近 30 份
#   bash backup-current-server.sh --install    # 安装每日 03:20 的 cron 任务（本轮默认不装）
#
# 产物：/opt/familyrecipes/backups/familyrecipes-backup-<YYYYMMDD-HHMMSS>.tar.gz
#   包内：family_recipes.sql.gz（完整逻辑备份，密码是 BCrypt 哈希，无明文）
#         uploads.tar.gz（用户上传图片，若上传目录存在）
#         SHA256SUMS
#   同目录还有 .sha256 校验文件。单文件产物方便在后台一键下载。
#
# 恢复步骤（先在测试库演练）：
#   tar -xzf familyrecipes-backup-xxx.tar.gz
#   zcat family_recipes.sql.gz | mysql family_recipes_from_backup
#   核对 recipe / user / cooking_history / meal_arrangement 行数无误后，再导入正式库
#   tar -xzf uploads.tar.gz -C /opt/familyrecipes/uploads
set -Eeuo pipefail
umask 077
export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin

DEST=${BACKUP_DIR:-/opt/familyrecipes/backups}
DB_NAME=${DB_NAME:-family_recipes}
RETAIN=14
INSTALL_CRON=false
for arg in "$@"; do
    case "$arg" in
        --install) INSTALL_CRON=true ;;
        ''|*[!0-9]*) echo "用法: backup-current-server.sh [保留份数] | --install" >&2; exit 1 ;;
        *) RETAIN="$arg" ;;
    esac
done
[[ "$RETAIN" =~ ^[0-9]+$ && "$RETAIN" -ge 3 ]] || { echo "保留份数至少为 3" >&2; exit 1; }

if [[ "$INSTALL_CRON" == true ]]; then
    cron_line='20 3 * * * /usr/bin/env bash /opt/familyrecipes/scripts/backup-current-server.sh 14 >> /var/log/familyrecipes-backup.log 2>&1'
    mkdir -p /opt/familyrecipes/scripts
    cp -p "$(readlink -f "$0")" /opt/familyrecipes/scripts/backup-current-server.sh
    chmod 700 /opt/familyrecipes/scripts/backup-current-server.sh
    ( crontab -l 2>/dev/null | grep -v 'backup-current-server.sh' ; echo "$cron_line" ) | crontab -
    echo "已安装每日 03:20 备份任务：$cron_line"
    exit 0
fi

command -v mysqldump >/dev/null || { echo "缺少 mysqldump" >&2; exit 1; }
mkdir -p "$DEST"
STAMP=$(date +%Y%m%d-%H%M%S)
NAME="familyrecipes-backup-$STAMP"
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

# 数据库连接取自服务单元的环境变量，缺省沿用 mysql 客户端本地配置
unit_env=$(systemctl show familyrecipes -p Environment --value 2>/dev/null || true)
DB_USER=$(sed -n 's/.*DB_USERNAME=//p' <<<"$unit_env" | tail -1)
DB_PASS=$(sed -n 's/.*DB_PASSWORD=//p' <<<"$unit_env" | tail -1)
MYSQL_ARGS=()
if [[ -n "$DB_USER" ]]; then MYSQL_ARGS+=("-u$DB_USER"); fi
if [[ -n "$DB_PASS" ]]; then export MYSQL_PWD="$DB_PASS"; fi

echo "备份数据库 $DB_NAME → $WORK/family_recipes.sql.gz"
mysqldump --single-transaction --quick --routines --no-tablespaces "${MYSQL_ARGS[@]}" "$DB_NAME" | gzip -9 > "$WORK/family_recipes.sql.gz"
gzip -t "$WORK/family_recipes.sql.gz"
imports=$(zcat "$WORK/family_recipes.sql.gz" | grep -c "INSERT INTO \`" || true)
[[ "$imports" -gt 0 ]] || { echo "数据库导出为空，已中止" >&2; exit 1; }

# 上传目录来自服务单元的环境变量 MEDIA_DIR，缺省为 /opt/familyrecipes/uploads
MEDIA_DIR=$(sed -n 's/.*MEDIA_DIR=//p' <<<"$unit_env" | tail -1)
MEDIA_DIR=${MEDIA_DIR:-/opt/familyrecipes/uploads}
if [[ -d "$MEDIA_DIR" ]]; then
    echo "备份上传目录 $MEDIA_DIR → $WORK/uploads.tar.gz"
    tar -czf "$WORK/uploads.tar.gz" -C "$MEDIA_DIR" . 2>/dev/null || true
else
    echo "提示：未找到上传目录 $MEDIA_DIR，跳过图片备份"
fi

( cd "$WORK" && sha256sum ./* > SHA256SUMS )
chmod 600 "$WORK"/* 2>/dev/null || true
tar -czf "$DEST/$NAME.tar.gz" -C "$WORK" .
chmod 600 "$DEST/$NAME.tar.gz"
( cd "$DEST" && sha256sum "$NAME.tar.gz" > "$NAME.sha256" )
chmod 600 "$DEST/$NAME.sha256"

# 只保留最近 N 份
mapfile -t all < <(find "$DEST" -maxdepth 1 -type f -name 'familyrecipes-backup-*.tar.gz' | sort)
count=${#all[@]}
if (( count > RETAIN )); then
    for ((i=0; i<count-RETAIN; i++)); do
        old=$(basename "${all[$i]}" .tar.gz)
        rm -f "${all[$i]}" "$DEST/$old.sha256"
    done
fi

du -h "$DEST/$NAME.tar.gz"
echo "完成：$DEST/$NAME.tar.gz"
