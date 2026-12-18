#!/usr/bin/env bash
# Phone helpers: scripts/phone.sh devices | launch | logs | info | uninstall [debug|release]
#   debug (default) is "Kist Dev", release is the daily "Kist". They are separate apps with separate data.
source "$(dirname "$0")/lib.sh"

cmd="${1:-}"
[[ "$cmd" == devices ]] && exec adb devices -l
build="${2:-debug}"
package=$(package_for "$build")
label=$(app_label "$build")
require_device

case "$cmd" in
    launch)
        adb shell am start -n "$package/$RELEASE_PACKAGE.MainActivity" >/dev/null
        ;;
    logs)
        pid=$(adb shell pidof -s "$package" || true)
        if [[ -z "$pid" ]]; then
            "$0" launch "$build"
            sleep 1
            pid=$(adb shell pidof -s "$package") || die "$label did not start."
        fi
        exec adb logcat --pid="$pid"
        ;;
    info)
        adb shell dumpsys package "$package" \
            | grep -E "versionName|versionCode|firstInstallTime|lastUpdateTime|pkgFlags" \
            | sed 's/^ *//' || die "$label is not installed."
        ;;
    uninstall)
        read -r -p "Uninstall $label ($package)? This permanently deletes its memories, media and downloaded models. [y/N] " answer
        [[ "$answer" =~ ^[Yy]$ ]] || die "Cancelled."
        adb uninstall "$package"
        ;;
    seed-demo)
        [[ "$build" == debug ]] || die "seed-demo is strictly for Kist Dev (debug) — refusing to touch release Kist."
        adb shell am broadcast -a "$DEBUG_PACKAGE.SEED_DEMO" -n "$DEBUG_PACKAGE/$DEBUG_PACKAGE.DebugDemoReceiver" >/dev/null
        sleep 1.2
        adb shell am force-stop "$DEBUG_PACKAGE"
        "$0" launch debug
        echo "Seeded Kist Dev with the realistic demo dataset."
        ;;
    *)
        die "Usage: scripts/phone.sh devices | launch | logs | info | uninstall | seed-demo [debug|release]"
        ;;
esac
