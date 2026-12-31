#!/bin/sh
set -eu

cd "$(dirname "$0")/.."

: "${RESONATE_KEYSTORE:?Set RESONATE_KEYSTORE to your keystore path}"
: "${RESONATE_KEYSTORE_PASSWORD:?Set RESONATE_KEYSTORE_PASSWORD}"
: "${RESONATE_KEY_ALIAS:?Set RESONATE_KEY_ALIAS}"
: "${RESONATE_KEY_PASSWORD:?Set RESONATE_KEY_PASSWORD}"

./gradlew :app:assembleRelease

OUT="app/build/outputs/apk/release"
APK_SRC=$(ls "$OUT"/*.apk | head -n 1)
CONFIG="buildSrc/src/main/kotlin/ProjectConfig.kt"
CODE=$(grep -E 'RESONATE_VERSION_CODE =' "$CONFIG" | grep -o '[0-9]*')
VERSION=$(grep -E 'RESONATE_VERSION_NAME =' "$CONFIG" | sed 's/.*"\(.*\)".*/\1/')

mkdir -p release
cp "$APK_SRC" release/Resonate.apk
SHA=$(shasum -a 256 release/Resonate.apk | cut -d' ' -f1)

printf '{"versionCode": %s, "versionName": "%s", "apk": "Resonate.apk", "sha256": "%s"}\n' \
    "$CODE" "$VERSION" "$SHA" > release/update.json

gh release create "v$VERSION" release/Resonate.apk release/update.json \
    --repo NumanArif/Resonate --title "Resonate $VERSION" --notes "Resonate $VERSION"

echo "Released $VERSION (versionCode $CODE, sha256 $SHA)"
