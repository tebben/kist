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

# Render JVM Compose screenshots into app/build/outputs/roborazzi/
[group('develop')]
screenshots:
    scripts/gradle.sh :app:recordRoborazziDebug

# Remove all build outputs
[group('develop')]
clean:
    scripts/gradle.sh clean

# ── Debug build ─────────────────────────────────────────

# Build the debug APK
[group('debug')]
build:
    scripts/gradle.sh :app:assembleDebug

# Build the debug APK ("Kist Dev", its own app and data), install it on the phone and launch it
[group('debug')]
deploy: build
    scripts/install.sh debug

# Populate Kist Dev (debug only) with 48 realistic demo memories (tickets, receipts, PDFs, recipes, photos, places)
[group('debug')]
seed-demo:
    @scripts/phone.sh seed-demo debug

# Build, install Kist Dev, and seed the 48-memory demo dataset in one step
[group('debug')]
deploy-demo: deploy seed-demo

# Run the Ask eval on the phone with the real models (Kist Dev, own database; Kist Dev's vault is untouched).
# label names the run; only = comma-separated question ids, categories (place, ticket…) or a language (nl, en)
[group('debug')]
eval label="run" only="":
    scripts/eval.sh {{ label }} {{ only }}

# Run the OCR bench on the phone: PaddleOCR vs the selected Gemma as OCR on the synthetic receipts in
# scripts/ocr-bench/set, plus the production enrichment timing (no vault touched). skip = paddle,gemma,enrich
[group('debug')]
ocr-bench label="run" skip="":
    scripts/ocr-bench.sh {{ label }} {{ skip }}

# Compare two Ask eval runs from eval-results/ (folders or results.tsv files)
[group('debug')]
eval-compare before after:
    scripts/gradle.sh -q :core:engine:evalCompare -Pbefore="$(realpath {{ before }})" -Pafter="$(realpath {{ after }})"

# ── Release build ───────────────────────────────────────

# Create your release signing key (once — back it up!)
[group('release')]
keystore:
    scripts/keystore.sh

# Build a signed release APK (key: own | debug — debug only if your daily Kist was installed debug-signed)
[group('release')]
release key="own":
    scripts/release.sh {{ key }}

# Install the last signed release APK on the phone and launch it
[group('release')]
install-release:
    scripts/install.sh release

# Build, sign and install the daily Kist in one go; updates keep your data (key: own | debug)
[group('release')]
deploy-release key="own": (release key) install-release

# Print the signing certificate of the release APK
[group('release')]
verify:
    scripts/release.sh verify

# Generate the baseline profile on the connected phone (installs a separate "benchmark" Kist, then removes nothing
# else); commit the updated app/src/release/generated/baselineProfiles afterwards
[group('release')]
baseline-profile:
    scripts/gradle.sh :app:generateBaselineProfile

# ── Phone ───────────────────────────────────────────────

# List connected devices
[group('phone')]
devices:
    @scripts/phone.sh devices

# Launch the app on the phone (build: debug = Kist Dev | release = Kist)
[group('phone')]
launch build="debug":
    @scripts/phone.sh launch {{ build }}

# Follow the app's log output, starting it if needed (build: debug | release)
[group('phone')]
logs build="debug":
    @scripts/phone.sh logs {{ build }}

# Show the installed version (build: debug | release)
[group('phone')]
info build="debug":
    @scripts/phone.sh info {{ build }}

# Uninstall one app — asks first, DELETES that app's vault and downloaded models (build: debug | release)
[group('phone')]
uninstall build="debug":
    @scripts/phone.sh uninstall {{ build }}
