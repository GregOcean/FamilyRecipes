#!/usr/bin/env bash
# Build a local, reviewable bundle only. Does not SSH, publish or import content.
set -euo pipefail
fr_root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$fr_root"
fr_version="${1:?用法: bash scripts/prepare-release.sh 1.0.6}"
[[ "$fr_version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || exit 1
python3 - "$fr_version" <<'PY'
import re,sys
from pathlib import Path
s=Path('android/app/build.gradle').read_text()
current=re.search(r'versionName\s+"([^"]+)"',s)[1]
if current!=sys.argv[1]:
    raise SystemExit(f'版本不匹配：build.gradle 当前为 {current}，请求打包 {sys.argv[1]}。请更新 versionName 并递增 versionCode 后重试。')
assert Path('android/keystore.properties').exists(), '缺少原 release 签名配置'
PY
fr_bundle="$fr_root/familyrecipes-release/$fr_version"
[[ ! -e "$fr_bundle" ]] || { echo "目录已存在，请先归档该发布包：$fr_bundle"; exit 1; }
export JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 17)}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
# 复用本机 Gradle 缓存，避免在全新临时目录里重新下载 Gradle 发行包。
# 某些网络环境下 Java 17 访问 services.gradle.org 会报 PKIX 证书链错误。
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$HOME/.gradle}"
fr_docker="${DOCKER_BIN:-$(command -v docker || true)}"
if [[ -z "$fr_docker" && -x "/Applications/Docker.app/Contents/Resources/bin/docker" ]]; then
    fr_docker="/Applications/Docker.app/Contents/Resources/bin/docker"
fi

if [[ -n "$fr_docker" ]] && "$fr_docker" info >/dev/null 2>&1; then
    "$fr_docker" run --rm -v familyrecipes-test-maven:/root/.m2 -v "$fr_root/backend:/workspace" -w /workspace \
        maven:3.9.9-eclipse-temurin-17 mvn -B -ntp -DskipTests package
else
    fr_mvn=""
    for candidate in \
        "${MAVEN_BIN:-}" \
        "$(command -v mvn || true)" \
        "/Applications/IntelliJ IDEA.app/Contents/plugins/maven-plugin/lib/maven3/bin/mvn" \
        "/tmp/apache-maven-3.9.16/bin/mvn"; do
        if [[ -n "$candidate" && -x "$candidate" ]]; then
            fr_mvn="$candidate"
            break
        fi
    done
    [[ -n "$fr_mvn" ]] || { echo "缺少 Maven：请安装 mvn、设置 MAVEN_BIN，或启动 Docker。" >&2; exit 1; }
    echo "==> Docker 不可用，使用本地 Maven：$fr_mvn"
    (cd "$fr_root/backend" && "$fr_mvn" -B -ntp -DskipTests package)
fi
bash android/gradlew -p android :app:assembleRelease --console=plain
mkdir -p "$fr_bundle"
cp backend/target/backend-1.0.0.jar "$fr_bundle/"
# Release 只发布 arm64-v8a split（见 android/app/build.gradle），必要时回落到通用包。
if [ -f android/app/build/outputs/apk/release/app-arm64-v8a-release.apk ]; then
    fr_apk=android/app/build/outputs/apk/release/app-arm64-v8a-release.apk
else
    fr_apk=android/app/build/outputs/apk/release/app-release.apk
fi
cp "$fr_apk" "$fr_bundle/FamilyRecipes-$fr_version.apk"
cp scripts/deploy-current-server.sh scripts/backup-current-server.sh scripts/publish-apk-only.sh "$fr_bundle/"
cp backend/scripts/seed/clean_imported_text.py backend/scripts/seed/recipe_text.py "$fr_bundle/"
for fr_migration in 2026-11-08-translations.sql 2026-11-08-recommendation-signals.sql 2026-11-08-receipt-import.sql 2026-11-09-recipe-classification.sql 2026-11-10-cuisine-refinement.sql 2026-11-11-discovery.sql 2026-11-15-admin-and-reset.sql 2026-11-19-inventory-resolution.sql 2026-11-21-recipe-comments.sql 2026-11-23-public-meal-share.sql 2026-11-26-ai-providers.sql 2026-11-26-public-recipe-image-guard.sql 2026-11-28-kitchen-staples.sql 2026-11-30-user-preferences.sql 2026-11-30-user-tags.sql 2026-11-30-staple-public-share.sql 2026-11-30-tag-notification.sql 2026-12-01-trash-and-preference-share.sql 2026-12-05-performance-indexes.sql 2026-12-05-recipe-likes.sql 2026-12-06-group-preferences.sql 2026-12-06-recipe-public-share.sql 2026-12-10-personal-space-recall-achievements.sql 2026-12-10-recipe-user-share.sql 2026-12-11-personal-kitchen-name.sql 2026-12-11-personal-space-integrity.sql 2026-12-11-personal-space-strict.sql 2026-12-11-username-unique.sql 2026-12-12-import-history.sql 2026-12-12-restaurant-links.sql 2026-12-13-ai-usage-and-pricing.sql 2026-12-14-fridge-board.sql 2026-12-15-collaborative-meal-stickers.sql 2026-12-16-user-feedback.sql 2026-12-17-fix-family-recipe-visibility.sql 2026-12-18-web-push.sql 2026-12-19-staple-purchase-links.sql; do
    cp "backend/src/main/resources/migrations/$fr_migration" "$fr_bundle/"
done
printf '%s\n' "$fr_version" > "$fr_bundle/VERSION"
(cd "$fr_bundle" && shasum -a 256 *.apk *.jar *.sql *.sh *.py VERSION > SHA256SUMS)
echo "仅已打包：${fr_bundle}；未部署。"
