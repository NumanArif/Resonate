#!/bin/bash
# Usage: scripts/release.sh [--bump patch|minor|major] [--publish] [--check]
#   (default)  builds a signed APK and creates a DRAFT GitHub release (phones do not see drafts)
#   --bump X   raises RESONATE_VERSION_CODE by 1 and the version name (patch, minor or major),
#              commits "chore: bump version to X" and pushes, then releases
#   --publish  creates the release as published (phones will be forced to update)
#   --check    only verifies the environment, builds nothing (with --bump: shows the next version)
set -euo pipefail

cd "$(dirname "$0")/.."

REPO="NumanArif/Resonate"
KEYSTORE="${RESONATE_KEYSTORE:-$HOME/.resonate/resonate-release.jks}"
LEGACY_KEYSTORE="$HOME/Desktop/resonate-release.jks"
ALIAS="${RESONATE_KEY_ALIAS:-resonate}"
CONFIG="buildSrc/src/main/kotlin/ProjectConfig.kt"
PUBLISH=0
CHECK_ONLY=0
BUMP=""

while [ $# -gt 0 ]; do
    case "$1" in
        --publish) PUBLISH=1 ;;
        --check) CHECK_ONLY=1 ;;
        --bump)
            shift
            BUMP="${1:-}"
            case "$BUMP" in
                patch|minor|major) ;;
                *) echo "--bump needs patch, minor or major" >&2; exit 2 ;;
            esac
            ;;
        *) echo "Unknown option: $1" >&2; exit 2 ;;
    esac
    shift
done

fail() {
    echo "ERROR: $*" >&2
    exit 1
}

keychain_password() {
    security find-generic-password -a "$USER" -s "$1" -w 2>/dev/null || true
}

if [ ! -f "$KEYSTORE" ] && [ -f "$LEGACY_KEYSTORE" ] && [ "$KEYSTORE" = "$HOME/.resonate/resonate-release.jks" ]; then
    echo "Copying keystore out of Desktop (macOS blocks the Gradle daemon from reading it) to $KEYSTORE"
    mkdir -p "$HOME/.resonate"
    chmod 700 "$HOME/.resonate"
    cp "$LEGACY_KEYSTORE" "$KEYSTORE" || fail "Could not copy the keystore. Run: mkdir -p ~/.resonate && cp $LEGACY_KEYSTORE $KEYSTORE"
    chmod 600 "$KEYSTORE"
fi
[ -f "$KEYSTORE" ] || fail "Keystore not found at $KEYSTORE (set RESONATE_KEYSTORE)"

STORE_PASS="${RESONATE_KEYSTORE_PASSWORD:-$(keychain_password resonate-keystore-password)}"
[ -n "$STORE_PASS" ] || fail "No keystore password. Run scripts/setup-signing.sh once."
KEY_PASS="${RESONATE_KEY_PASSWORD:-$(keychain_password resonate-key-password)}"
KEY_PASS="${KEY_PASS:-$STORE_PASS}"

RESONATE_KEYSTORE_PASSWORD="$STORE_PASS" keytool -list -keystore "$KEYSTORE" -alias "$ALIAS" \
    -storepass:env RESONATE_KEYSTORE_PASSWORD >/dev/null 2>&1 \
    || fail "Cannot open keystore/alias with the stored password. Run scripts/setup-signing.sh again."

command -v gh >/dev/null || fail "GitHub CLI (gh) is not installed"
gh auth status >/dev/null 2>&1 || fail "gh is not logged in (run: gh auth login)"

JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || true)}"
[ -n "$JAVA_HOME" ] || fail "JDK 21 not found (set JAVA_HOME)"
export JAVA_HOME

APKSIGNER=$(ls "$HOME"/Library/Android/sdk/build-tools/*/apksigner 2>/dev/null | sort -V | tail -n 1 || true)
[ -n "$APKSIGNER" ] || fail "apksigner not found in the Android SDK build-tools"

CODE=$(grep -E 'RESONATE_VERSION_CODE =' "$CONFIG" | grep -o '[0-9]*')
VERSION=$(grep -E 'RESONATE_VERSION_NAME =' "$CONFIG" | sed 's/.*"\(.*\)".*/\1/')
TAG="v$VERSION"

python3 -I scripts/rebrand.py >/dev/null
[ -z "$(git status --porcelain)" ] || fail "Working tree is not clean (commit or stash first; rebrand.py may have changed files)"

git fetch origin --quiet
BRANCH=$(git branch --show-current)
[ "$(git rev-parse HEAD)" = "$(git rev-parse "origin/$BRANCH" 2>/dev/null || echo none)" ] \
    || fail "HEAD is not pushed to origin/$BRANCH (run: git push)"

if [ -n "$BUMP" ]; then
    IFS=. read -r MAJOR MINOR PATCH <<EOF
$VERSION
EOF
    case "$BUMP" in
        major) MAJOR=$((MAJOR + 1)); MINOR=0; PATCH=0 ;;
        minor) MINOR=$((MINOR + 1)); PATCH=0 ;;
        patch) PATCH=$((PATCH + 1)) ;;
    esac
    NEW_VERSION="$MAJOR.$MINOR.$PATCH"
    NEW_CODE=$((CODE + 1))
    echo "Bump:      $VERSION (code $CODE) -> $NEW_VERSION (code $NEW_CODE)"
    CODE=$NEW_CODE
    VERSION=$NEW_VERSION
    TAG="v$VERSION"
fi

EXISTING_TAGS=$(gh release list --repo "$REPO" --limit 200 --json tagName --jq '.[].tagName' 2>/dev/null || true)
if printf '%s\n' "$EXISTING_TAGS" | grep -qx "$TAG" || git ls-remote --exit-code --tags origin "refs/tags/$TAG" >/dev/null 2>&1; then
    fail "Release or tag $TAG already exists on GitHub (possibly an unpublished draft). Delete the draft or run ./release again to bump."
fi

PREVIOUS_CODE=$(gh release download --repo "$REPO" --pattern update.json --output - 2>/dev/null \
    | python3 -I -c 'import json,sys; print(json.load(sys.stdin)["versionCode"])' 2>/dev/null || echo 0)
[ "$CODE" -gt "$PREVIOUS_CODE" ] || fail "versionCode $CODE must be greater than the latest release ($PREVIOUS_CODE). Use --bump patch."

echo "Version:   $VERSION (code $CODE), previous code $PREVIOUS_CODE"
echo "Keystore:  $KEYSTORE (alias $ALIAS)"
echo "Branch:    $BRANCH @ $(git rev-parse --short HEAD)"
echo "Release:   $([ $PUBLISH -eq 1 ] && echo PUBLISHED || echo DRAFT)"

if [ $CHECK_ONLY -eq 1 ]; then
    echo "Check passed. Nothing was built."
    exit 0
fi

BUMP_PENDING=0
revert_bump() {
    if [ $BUMP_PENDING -eq 1 ]; then
        git checkout -- "$CONFIG" 2>/dev/null || true
        echo "Build did not finish: version bump reverted." >&2
    fi
}
trap revert_bump EXIT

if [ -n "$BUMP" ]; then
    sed -i '' -e "s/^const val RESONATE_VERSION_CODE = .*/const val RESONATE_VERSION_CODE = $CODE/" \
        -e "s/^const val RESONATE_VERSION_NAME = .*/const val RESONATE_VERSION_NAME = \"$VERSION\"/" "$CONFIG"
    BUMP_PENDING=1
fi

OUT="app/build/outputs/apk/release"
rm -f "$OUT"/*.apk

RESONATE_KEYSTORE="$KEYSTORE" \
RESONATE_KEYSTORE_PASSWORD="$STORE_PASS" \
RESONATE_KEY_ALIAS="$ALIAS" \
RESONATE_KEY_PASSWORD="$KEY_PASS" \
    ./gradlew :app:assembleRelease --console=plain

APK_SRC=$(ls "$OUT"/*.apk 2>/dev/null | head -n 1 || true)
[ -n "$APK_SRC" ] || fail "No release APK produced in $OUT"
case "$APK_SRC" in *unsigned*) fail "Release APK is unsigned: $APK_SRC" ;; esac

mkdir -p dist
APK_NAME="Resonate_${CODE}_${VERSION}.apk"
rm -f dist/*.apk dist/update.json
cp "$APK_SRC" "dist/$APK_NAME"

"$APKSIGNER" verify --print-certs "dist/$APK_NAME" > dist/signing-report.txt \
    || fail "APK signature verification failed"
CERT_SHA=$(grep 'certificate SHA-256 digest' dist/signing-report.txt | head -n 1 | awk '{print $NF}')
echo "Signer certificate SHA-256: $CERT_SHA"
echo "Make sure this is identical for every release."

SHA=$(shasum -a 256 "dist/$APK_NAME" | cut -d' ' -f1)
printf '{"versionCode": %s, "versionName": "%s", "apk": "%s", "sha256": "%s"}\n' \
    "$CODE" "$VERSION" "$APK_NAME" "$SHA" > dist/update.json

if [ $BUMP_PENDING -eq 1 ]; then
    git add "$CONFIG"
    git commit -q -m "chore: bump version to $VERSION"
    BUMP_PENDING=0
    git push -q origin "$BRANCH"
fi

DRAFT_FLAG="--draft"
[ $PUBLISH -eq 1 ] && DRAFT_FLAG=""

# shellcheck disable=SC2086
gh release create "$TAG" "dist/$APK_NAME" dist/update.json \
    --repo "$REPO" --target "$(git rev-parse HEAD)" \
    --title "Resonate $VERSION" --notes "Resonate $VERSION" $DRAFT_FLAG

echo
echo "Done: $TAG (versionCode $CODE, sha256 $SHA)"
[ $PUBLISH -eq 1 ] || echo "Draft created. Review it on GitHub and click Publish when ready."
