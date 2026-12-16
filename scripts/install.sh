#!/usr/bin/env bash
# Install the last built APK on the phone and launch it.
#   scripts/install.sh            debug APK
#   scripts/install.sh release    signed release APK
source "$(dirname "$0")/lib.sh"

build="${1:-debug}"
case "$build" in
    debug)   apk="$DEBUG_APK";   recipe="just build" ;;
    release) apk="$RELEASE_APK"; recipe="just release" ;;
    *)       die "Unknown build '$1' — use 'debug' or 'release'." ;;
esac

[[ -f "$apk" ]] || die "No APK at $apk — run '$recipe' first."
require_device

if ! out=$(adb install -r "$apk" 2>&1); then
    echo "$out" >&2
    if [[ "$build" == release ]] && grep -q INSTALL_FAILED_UPDATE_INCOMPATIBLE <<<"$out"; then
        cat >&2 <<HINT

The installed Kist ($RELEASE_PACKAGE) is signed with a different key. It is probably an old debug
build from before Kist Dev became a separate app, or a release signed with the debug key.
  • Keep your data:  just deploy-release debug   (keep using the debug key for Kist from now on)
  • Start fresh:     just uninstall release, then install again   (deletes the vault!)
HINT
    fi
    exit 1
fi
echo "$out"

"$(dirname "$0")/phone.sh" launch "$build"
