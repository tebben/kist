# Shared settings for the Kist scripts. Source this file; don't run it.
# Every value can be overridden from the environment.

set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/.."

export JAVA_HOME="${KIST_JAVA_HOME:-/usr/lib/jvm/java-21-openjdk}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"

KEYSTORE="${KIST_KEYSTORE:-$HOME/keys/kist-release.jks}"
KEY_ALIAS="${KIST_KEY_ALIAS:-kist}"
DEBUG_KEYSTORE="$HOME/.android/debug.keystore"

# Release ("Kist", daily use) and debug ("Kist Dev", development) are separate apps with separate data, so both
# can be installed at once. The debug package comes from applicationIdSuffix in app/build.gradle.kts.
RELEASE_PACKAGE="io.github.tebben.kist"
DEBUG_PACKAGE="$RELEASE_PACKAGE.debug"
DEBUG_APK="app/build/outputs/apk/debug/app-debug.apk"
RELEASE_DIR="app/build/outputs/apk/release"
RELEASE_APK="$RELEASE_DIR/kist-release.apk"

die() { echo "$*" >&2; exit 1; }

# Newest installed build-tools (zipalign, apksigner).
build_tools() {
    local version
    version=$(ls -1 "$ANDROID_HOME/build-tools" 2>/dev/null | sort -V | tail -1)
    [[ -n "$version" ]] || die "No Android build-tools found in $ANDROID_HOME/build-tools."
    echo "$ANDROID_HOME/build-tools/$version"
}

# apksigner prints harmless JDK "restricted method" warnings on newer JDKs; hide them.
apksigner() {
    "$(build_tools)/apksigner" "$@" \
        2> >(grep -v -E "^WARNING: (A restricted method|java.lang.System::|Use --enable-native-access|Restricted methods)|^WARNING: *$" >&2)
}

# package_for debug|release → the app's package name.
package_for() {
    case "${1:-debug}" in
        debug)   echo "$DEBUG_PACKAGE" ;;
        release) echo "$RELEASE_PACKAGE" ;;
        *)       die "Unknown build '$1' — use 'debug' or 'release'." ;;
    esac
}

# app_label debug|release → the name shown on the phone.
app_label() { [[ "${1:-debug}" == release ]] && echo "Kist" || echo "Kist Dev"; }

require_device() {
    adb get-state >/dev/null 2>&1 || die "No phone connected — plug it in and allow USB debugging."
}
