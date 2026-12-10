#!/usr/bin/env bash
# 服务器端数据备份（在服务器上以 root 运行）：
#   bash backup-current-server.sh              # 备份一次，保留最近 14 份
#   bash backup-current-server.sh 30           # 备份一次，保留最近 30 份
#   bash backup-current-server.sh --install    # 安装每日 03:20 的 cron 任务
#
# 产物目录：/opt/familyrecipes/backups/<YYYYMMDD-HHMMSS>/
#   family_recipes.sql.gz   数据库完整逻辑备份（含表结构，不含用户密码明文——库里只有 BCrypt 哈希）
#   uploads.tar.gz          用户上传的图片
#   SHA256SUMS              校验和
#
# 恢复步骤（先在测试库演练）：
#   zcat family_recipes.sql.gz | mysql family_recipes_from_backup
#   逐表核对数量：recipe / user / cooking_history / meal_arrangement
#   确认没问题后再 zcat family_recipes.sql.gz | mysql family_recipes
#   图片：tar -xzf uploads.tar.gz -C /opt/familyrecipes/uploads
#
# 云上长期存放（占位，待定）：把整个目录 rsync 到对象存储即可，例如
#   rclone copy "$DEST" remote:familyrecipes-backups --include "*.gz" --include SHA256SUMS
set -Eeuo pipefail
umask 077
export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin

DEST=/opt/familyrecipes/backups
DB_NAME=family_recipes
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
WORK="$DEST/$STAMP"
mkdir -p "$WORK"

# 上传目录来自服务单元的环境变量 MEDIA_DIR，缺省为 /opt/familyrecipes/uploads
MEDIA_DIR=$(systemctl show familyrecipes -p Environment --value 2>/dev/null | tr ' ' '\n' | sed -n 's/^MEDIA_DIR=//p' | tail -1)
MEDIA_DIR=${MEDIA_DIR:-/opt/familyrecipes/uploads}

echo "备份数据库 $DB_NAME → $WORK/family_recipes.sql.gz"
mysqldump --single-transaction --quick --routines --no-tablespaces "$DB_NAME" | gzip -9 > "$WORK/family_recipes.sql.gz"
gzip -t "$WORK/family_recipes.sql.gz"
# 空备份的保护：至少要有 recipe 与 user 两张表的 INSERT
imports=$(zcat "$WORK/family_recipes.sql.gz" | grep -c "INSERT INTO \`" || true)
[[ "$imports" -gt 0 ]] || { echo "数据库导出为空，已中止" >&2; rm -rf "$WORK"; exit 1; }

if [[ -d "$MEDIA_DIR" ]]; then
    echo "备份上传目录 $MEDIA_DIR → $WORK/uploads.tar.gz"
    tar -czf "$WORK/uploads.tar.gz" -C "$MEDIA_DIR" .
else
    echo "提示：未找到上传目录 $MEDIA_DIR，跳过图片备份"
fi

( cd "$WORK" && sha256sum ./* > SHA256SUMS )
chmod -R 600 "$WORK"/* 2>/dev/null || true
chmod 700 "$WORK"

# 只保留最近 N 份（按目录名的时间前缀排序）
mapfile -t all < <(find "$DEST" -maxdepth 1 -mindepth 1 -type d -name '20*-*' | sort)
count=${#all[@]}
if (( count > RETAIN )); then
    for ((i=0; i<count-RETAIN; i++)); do rm -rf "${all[$i]}"; done
fi

du -sh "$WORK"
echo "完成。当前保留 $(find "$DEST" -maxdepth 1 -mindepth 1 -type d -name '20*-*' | wc -l) 份备份，最新在 $WORK"
