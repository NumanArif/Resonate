#!/bin/bash
set -euo pipefail

KEYSTORE="${RESONATE_KEYSTORE:-$HOME/.resonate/resonate-release.jks}"
[ -f "$KEYSTORE" ] || KEYSTORE="$HOME/Desktop/resonate-release.jks"
ALIAS="${RESONATE_KEY_ALIAS:-resonate}"

if [ ! -f "$KEYSTORE" ]; then
    echo "Keystore not found at $KEYSTORE" >&2
    echo "Set RESONATE_KEYSTORE to its path and run again." >&2
    exit 1
fi

echo "Keystore: $KEYSTORE"
echo "Alias:    $ALIAS"
echo
echo "Storing the keystore password in the macOS Keychain (service: resonate-keystore-password)."
echo "You will be asked to type it once. It is never written to disk or to this repository."
security add-generic-password -U -a "$USER" -s resonate-keystore-password -w

echo
read -r -p "Is the key password different from the keystore password? [y/N] " different
if [ "$different" = "y" ] || [ "$different" = "Y" ]; then
    security add-generic-password -U -a "$USER" -s resonate-key-password -w
fi

echo
echo "Verifying the keystore opens with the stored password..."
STORE_PASS=$(security find-generic-password -a "$USER" -s resonate-keystore-password -w)
if keytool -list -keystore "$KEYSTORE" -alias "$ALIAS" -storepass "$STORE_PASS" >/dev/null 2>&1; then
    echo "OK: keystore and alias '$ALIAS' are readable."
else
    echo "Could not open the keystore with that password or alias. Run this script again." >&2
    exit 1
fi
