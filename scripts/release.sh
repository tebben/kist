#!/usr/bin/env bash
# Build, align and sign the release APK.
#   scripts/release.sh          sign with your own key ($KIST_KEYSTORE)
#   scripts/release.sh debug    sign with the SDK debug key (updates a debug install in place)
#   scripts/release.sh verify   print the signing certificate of the last release APK
source "$(dirname "$0")/lib.sh"

mode="${1:-own}"

if [[ "$mode" == verify ]]; then
    [[ -f "$RELEASE_APK" ]] || die "No release APK yet — run 'just release' first."
    apksigner verify --print-certs "$RELEASE_APK"
    exit
fi

case "$mode" in
    own)
        [[ -f "$KEYSTORE" ]] || die "No keystore at $KEYSTORE — run 'just keystore' first (or set KIST_KEYSTORE)."
        sign=(--ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS")
        # Set KIST_KS_PASS to skip the password prompt.
        [[ -n "${KIST_KS_PASS:-}" ]] && sign+=(--ks-pass env:KIST_KS_PASS)
        ;;
    debug)
        [[ -f "$DEBUG_KEYSTORE" ]] || die "No debug keystore at $DEBUG_KEYSTORE — build a debug APK once to create it."
        sign=(--ks "$DEBUG_KEYSTORE" --ks-key-alias androiddebugkey --ks-pass pass:android)
        ;;
    *)
        die "Unknown mode '$mode' — use 'own', 'debug' or 'verify'."
        ;;
esac

./gradlew :app:assembleRelease

"$(build_tools)/zipalign" -p -f 4 \
    "$RELEASE_DIR/app-release-unsigned.apk" "$RELEASE_DIR/app-release-aligned.apk"
apksigner sign "${sign[@]}" --out "$RELEASE_APK" "$RELEASE_DIR/app-release-aligned.apk"
apksigner verify "$RELEASE_APK"

echo "Signed ($mode key): $RELEASE_APK ($(du -h "$RELEASE_APK" | cut -f1))"
