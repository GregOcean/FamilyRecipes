#!/usr/bin/env bash
# 生产目录清理：无图公开菜谱软删除 + 中英混排食材归并。
# 默认只预览，不写生产；必须显式 --apply 才会执行。
set -Eeuo pipefail

API_BASE="${FR_API_BASE:-https://api.familyrecipes.live}"
API_BASE="${API_BASE%/}"
APPLY=0
ASSUME_YES=0
RUN_ID="$(date +%Y%m%d-%H%M%S)"
OUT_DIR="${FR_CLEANUP_DIR:-/tmp/familyrecipes-catalog-cleanup-${RUN_ID}}"
PREVIEW_FILE="${OUT_DIR}/preview.json"
APPLY_FILE="${OUT_DIR}/apply.json"
AFTER_FILE="${OUT_DIR}/after.json"

usage() {
  cat <<'EOF'
用法：
  FR_ADMIN_ACCOUNT='管理员邮箱或用户名' bash scripts/production-catalog-cleanup.sh
  FR_ADMIN_ACCOUNT='管理员邮箱或用户名' bash scripts/production-catalog-cleanup.sh --apply

默认只调用 GET 预览，不修改数据。--apply 才会软删除无图公开菜谱并归并食材。
密码默认交互输入，也可临时用 FR_ADMIN_PASSWORD 传入；不要把密码写进命令历史。
已有管理员 JWT 时可传 FR_TOKEN，跳过登录。
可选：FR_API_BASE（默认 https://api.familyrecipes.live）、FR_CLEANUP_DIR。
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --apply) APPLY=1 ;;
    --yes) ASSUME_YES=1 ;;
    -h|--help) usage; exit 0 ;;
    *) echo "未知参数：$1" >&2; usage >&2; exit 2 ;;
  esac
  shift
done

command -v curl >/dev/null || { echo "缺少 curl" >&2; exit 1; }
command -v python3 >/dev/null || { echo "缺少 python3" >&2; exit 1; }
mkdir -p "$OUT_DIR"
chmod 700 "$OUT_DIR"

json_summary() {
  local file="$1" label="$2"
  python3 - "$file" "$label" <<'PY'
import json, sys
path, label = sys.argv[1], sys.argv[2]
try:
    payload = json.load(open(path, encoding='utf-8'))
except Exception as exc:
    print(f"{label} 返回不是合法 JSON：{exc}", file=sys.stderr)
    sys.exit(3)
data = payload.get('data', payload)
if not isinstance(data, dict):
    print(f"{label} 返回格式异常", file=sys.stderr)
    sys.exit(3)

def show_list(key, limit=10):
    value = data.get(key) or []
    print(f"{key}: {len(value)}")
    for item in value[:limit]:
        print(f"  - {item}")
    if len(value) > limit:
        print(f"  ... 另有 {len(value)-limit} 条，详见 {path}")

print(f"无图公开菜谱: {data.get('publicRecipesWithoutImage', 'n/a')}")
ids = data.get('publicRecipesWithoutImageIds') or []
if ids:
    print(f"菜谱 ID: {', '.join(str(x) for x in ids[:50])}" + (" ..." if len(ids) > 50 else ""))
show_list('bilingualIngredients')
show_list('englishOnlyIngredients', 20)
print(f"中英混排公开菜谱: {len(data.get('mixedLanguagePublicRecipes') or [])}")
if 'deletedPublicRecipes' in data:
    print(f"本次软删除: {data.get('deletedPublicRecipes')} 条")
    deleted_ids = data.get('deletedPublicRecipeIds') or []
    if deleted_ids:
        print(f"已删除 ID: {', '.join(str(x) for x in deleted_ids)}")
show_list('renamedIngredients')
show_list('mergedIngredients')
print(f"图片保留规则: {data.get('imageRule', 'n/a')}")
print(f"说明: {data.get('note', 'n/a')}")
PY
}

request() {
  local method="$1" url="$2" out="$3" data="${4:-}"
  local -a args=(-sS --max-time 180 -o "$out" -w '%{http_code}' -X "$method" -H "Authorization: Bearer ${TOKEN}")
  if [[ -n "$data" ]]; then
    args+=(-H 'Content-Type: application/json' --data "$data")
  fi
  curl "${args[@]}" "$url"
}

TOKEN="${FR_TOKEN:-}"
if [[ -z "$TOKEN" ]]; then
  if [[ -z "${FR_ADMIN_ACCOUNT:-}" ]]; then
    read -r -p "生产管理员邮箱或用户名: " FR_ADMIN_ACCOUNT
  fi
  [[ -n "$FR_ADMIN_ACCOUNT" ]] || { echo "管理员账号不能为空" >&2; exit 1; }
  export FR_ADMIN_ACCOUNT
  if [[ -z "${FR_ADMIN_PASSWORD:-}" ]]; then
    read -rsp "生产管理员密码: " FR_ADMIN_PASSWORD
    echo
    export FR_ADMIN_PASSWORD
  fi
  LOGIN_BODY="$(python3 - <<'PY'
import json, os
print(json.dumps({
    "account": os.environ["FR_ADMIN_ACCOUNT"],
    "password": os.environ["FR_ADMIN_PASSWORD"],
}, ensure_ascii=False))
PY
)"
  LOGIN_FILE="${OUT_DIR}/login.json"
  LOGIN_HTTP="$(curl -sS --max-time 30 -o "$LOGIN_FILE" -w '%{http_code}' \
    -H 'Content-Type: application/json' --data "$LOGIN_BODY" \
    "${API_BASE}/api/auth/login" || true)"
  if [[ "$LOGIN_HTTP" != "200" ]]; then
    echo "登录失败：HTTP ${LOGIN_HTTP}" >&2
    python3 - "$LOGIN_FILE" <<'PY' >&2 || true
import json,sys
try:
    d=json.load(open(sys.argv[1],encoding='utf-8'))
    print(d.get('message') or d.get('error') or '无错误信息')
except Exception:
    print(open(sys.argv[1],encoding='utf-8',errors='replace').read()[:500])
PY
    exit 1
  fi
  TOKEN="$(python3 - "$LOGIN_FILE" <<'PY'
import json,sys
d=json.load(open(sys.argv[1],encoding='utf-8')).get('data') or {}
print(d.get('token',''))
PY
)"
  [[ -n "$TOKEN" ]] || { echo "登录成功但响应中没有 token" >&2; exit 1; }
fi

echo "==> 预览目标环境目录（只读）"
HTTP="$(request GET "${API_BASE}/api/admin/catalog-cleanup" "$PREVIEW_FILE" || true)"
if [[ "$HTTP" != "200" ]]; then
  echo "预览失败：HTTP ${HTTP}" >&2
  cat "$PREVIEW_FILE" >&2 || true
  echo >&2
  echo "如果是 401/403，请确认账号是生产管理员，且 userId 等于服务器 CATALOG_ADMIN_USER_ID。" >&2
  exit 1
fi
json_summary "$PREVIEW_FILE" "预览"

if [[ "$APPLY" -eq 0 ]]; then
  echo
  echo "当前为预览模式，未修改生产。结果：$PREVIEW_FILE"
  echo "确认数据无误后，加 --apply 执行。"
  exit 0
fi

if [[ "$ASSUME_YES" -eq 0 ]]; then
  echo
  read -r -p "将软删除上述无图公开菜谱并归并食材；确认请输入 DELETE： " ANSWER
  [[ "$ANSWER" == "DELETE" ]] || { echo "已取消，未修改生产。"; exit 1; }
fi

echo "==> 执行清理"
HTTP="$(request POST "${API_BASE}/api/admin/catalog-cleanup" "$APPLY_FILE" || true)"
if [[ "$HTTP" != "200" ]]; then
  echo "清理失败：HTTP ${HTTP}" >&2
  cat "$APPLY_FILE" >&2 || true
  exit 1
fi
json_summary "$APPLY_FILE" "执行结果"

echo
echo "==> 清理后复核"
HTTP="$(request GET "${API_BASE}/api/admin/catalog-cleanup" "$AFTER_FILE" || true)"
if [[ "$HTTP" != "200" ]]; then
  echo "复核请求失败：HTTP ${HTTP}；请手动重跑预览。" >&2
  exit 2
fi
json_summary "$AFTER_FILE" "复核"
REMAINING="$(python3 - "$AFTER_FILE" <<'PY'
import json,sys
d=json.load(open(sys.argv[1],encoding='utf-8')).get('data') or {}
print(d.get('publicRecipesWithoutImage', -1))
PY
)"
echo
echo "结果文件：$OUT_DIR"
if [[ "$REMAINING" != "0" ]]; then
  echo "警告：复核仍有 ${REMAINING} 条无图公开菜谱，请检查后再处理。" >&2
  exit 2
fi
echo "复核通过：无图公开菜谱为 0。未解决的纯英文食材仍列在 englishOnlyIngredients，需人工补词典或后续翻译。"
