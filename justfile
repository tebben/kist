# Kist task runner — run `just` to list recipes.
# The work happens in scripts/; settings and overrides live in scripts/lib.sh.

# List all recipes
default:
    @just --list --unsorted

# ── Develop ─────────────────────────────────────────────

# Run the JVM unit tests and RAG recall eval
[group('develop')]
test:
    scripts/gradle.sh :core:model:test :core:engine:test

# Run Android lint for the app and data modules
[group('develop')]
lint:
    scripts/gradle.sh :core:data:lintDebug :app:lintDebug

# Remove all build outputs
[group('develop')]
clean:
    scripts/gradle.sh clean

# ── Debug build ─────────────────────────────────────────

# Build the debug APK
[group('debug')]
build:
    scripts/gradle.sh :app:assembleDebug

# Build the debug APK, install it on the phone and launch it
[group('debug')]
deploy: build
    scripts/install.sh debug

# ── Release build ───────────────────────────────────────

# Create your release signing key (once — back it up!)
[group('release')]
keystore:
    scripts/keystore.sh

# Build a signed release APK (key: own | debug — debug keeps data from a debug install)
[group('release')]
release key="own":
    scripts/release.sh {{ key }}

# Install the last signed release APK on the phone and launch it
[group('release')]
install-release:
    scripts/install.sh release

# Build, sign and install the release in one go (key: own | debug)
[group('release')]
deploy-release key="own": (release key) install-release

# Print the signing certificate of the release APK
[group('release')]
verify:
    scripts/release.sh verify

# ── Phone ───────────────────────────────────────────────

# List connected devices
[group('phone')]
devices:
    @scripts/phone.sh devices

# Launch Kist on the phone
[group('phone')]
launch:
    @scripts/phone.sh launch

# Follow Kist's log output (starts the app if it isn't running)
[group('phone')]
logs:
    @scripts/phone.sh logs

# Show the installed version (DEBUGGABLE flag = debug build)
[group('phone')]
info:
    @scripts/phone.sh info

# Uninstall Kist — asks first, DELETES the vault and downloaded models
[group('phone')]
uninstall:
    @scripts/phone.sh uninstall
