#!/usr/bin/env bash
# Phone helpers: scripts/phone.sh devices | launch | logs | info | uninstall
source "$(dirname "$0")/lib.sh"

cmd="${1:-}"
[[ "$cmd" == devices ]] && exec adb devices -l
require_device

case "$cmd" in
    launch)
        adb shell am start -n "$PACKAGE/.MainActivity" >/dev/null
        ;;
    logs)
        pid=$(adb shell pidof -s "$PACKAGE" || true)
        if [[ -z "$pid" ]]; then
            "$0" launch
            sleep 1
            pid=$(adb shell pidof -s "$PACKAGE") || die "Kist did not start."
        fi
        exec adb logcat --pid="$pid"
        ;;
    info)
        adb shell dumpsys package "$PACKAGE" \
            | grep -E "versionName|versionCode|firstInstallTime|lastUpdateTime|pkgFlags" \
            | sed 's/^ *//' || die "Kist is not installed."
        ;;
    uninstall)
        read -r -p "Uninstall Kist? This permanently deletes all memories, media and downloaded models. [y/N] " answer
        [[ "$answer" =~ ^[Yy]$ ]] || die "Cancelled."
        adb uninstall "$PACKAGE"
        ;;
    *)
        die "Usage: scripts/phone.sh devices | launch | logs | info | uninstall"
        ;;
esac
