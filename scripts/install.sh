#!/usr/bin/env bash
# Install the last built APK on the phone and launch it.
#   scripts/install.sh            debug APK
#   scripts/install.sh release    signed release APK
source "$(dirname "$0")/lib.sh"

case "${1:-debug}" in
    debug)   apk="$DEBUG_APK";   build="just build" ;;
    release) apk="$RELEASE_APK"; build="just release" ;;
    *)       die "Unknown build '$1' — use 'debug' or 'release'." ;;
esac

[[ -f "$apk" ]] || die "No APK at $apk — run '$build' first."
require_device

if ! out=$(adb install -r "$apk" 2>&1); then
    echo "$out" >&2
    if grep -q INSTALL_FAILED_UPDATE_INCOMPATIBLE <<<"$out"; then
        cat >&2 <<HINT

The installed Kist is signed with a different key (debug vs. release).
  • Keep your data:  just deploy-release debug
  • Start fresh:     just uninstall, then install again   (deletes the vault!)
HINT
    fi
    exit 1
fi
echo "$out"

"$(dirname "$0")/phone.sh" launch
