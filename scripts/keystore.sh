#!/usr/bin/env bash
# Create the release signing key (once). Never overwrites an existing keystore.
source "$(dirname "$0")/lib.sh"

[[ -f "$KEYSTORE" ]] && die "Keystore already exists: $KEYSTORE — refusing to overwrite."

mkdir -p "$(dirname "$KEYSTORE")"
"$JAVA_HOME/bin/keytool" -genkeypair -v \
    -keystore "$KEYSTORE" -alias "$KEY_ALIAS" \
    -keyalg RSA -keysize 4096 -validity 10000

echo
echo "Created $KEYSTORE."
echo "Back it up: every future update must be signed with this key."
