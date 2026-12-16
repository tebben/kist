# Kist

**Kist** (*keepsake chest*) is a 100% local, open-source Android personal memory archive built with **Kotlin** and **Jetpack Compose** in the **Field Index** design aesthetic.

Drop in quick facts, dining notes, warranty receipts, and photos—everything stays on your phone, gets indexed for hybrid full-text + vector recall, and answers grounded questions with clickable raw evidence cards.

---

## Key Principles

- **100% Local & Pure FOSS:** No cloud LLM calls, no Google Play Services / ML Kit proprietary blobs, no telemetry. Designed for F-Droid and de-Googled Android builds.
- **Instant Capture (`< 100 ms`):** Raw notes, photos, and receipts save to SQLite + app-private storage immediately; OCR, metadata extraction, and vector embeddings run asynchronously via `WorkManager`.
- **Immutable Raw vs. Re-indexable Derived Layer:** Original text, images, timestamps, and EXIF coordinates are never overwritten. OCR text, AI summaries, tags, and vectors live in versioned derived tables so you can tap **Re-index vault** whenever better local models arrive.
- **Deterministic Hybrid Retrieval:** Combines SQLite **FTS4** exact keyword matching (`SN65ZX49CE`, `vongole`) with **cosine vector similarity** via Reciprocal Rank Fusion (RRF), plus deterministic ISO date/age calculation (`DateMath`) instead of brittle LLM tool loops.
- **Field Index Aesthetic:** Matte Stone (light) and Anodized Graphite (dark) surfaces, uniform `1.dp` hairline borders, compact `8–10.dp` card silhouettes (perforated receipt bottom edges, EXIF contact cards, ruled fact cards), 3-tab navigation (**Stream · Vault · Ask**), and a top-bar hardware status pill opening **Local Engine**.

---

## Architecture & Module Map

```text
app/            Jetpack Compose UI, Android Share Sheet target, KistContainer DI
core/data/      SQLite + FTS4 + vector BLOBs, EXIF reader, WorkManager enrichment
core/engine/    LlmEngine / EmbeddingEngine / OcrEngine interfaces, HybridRecallPipeline
core/model/     Pure domain models, DateMath, HybridRanker (RRF), European formatters
docs/           ADRs (decisions/), living specs (spec/), rules/, Field Index design spec
.agents/skills/ Cross-tool agent runbooks (shared via .claude/skills symlink)
```

---

## Target Stack & Reference Hardware

- **Reference Device:** Google Pixel 8 Pro (12 GB RAM, Tensor G3, `arm64-v8a`)
- **UI & Language:** Kotlin + Jetpack Compose (`minSdk 29`, `targetSdk 36`)
- **Local Inference Roadmap:**
  - **LLM & Vision:** Gemma 4 E2B / E4B via **LiteRT-LM** (Apache 2.0)
  - **Embeddings:** EmbeddingGemma 300M (multilingual, Matryoshka 256-dim)
  - **Receipt OCR:** PaddleOCR Mobile via ONNX Runtime / NCNN (Apache 2.0)
  - **Milestone 1 (Current Scaffold):** Deterministic local fallback engines (`StubEngines`) + complete hybrid FTS4/vector/DateMath pipeline + Field Index UI.

See [docs/spec/roadmap.md](docs/spec/roadmap.md) for Milestones 2–4 (LiteRT-LM / Gemma 4, EmbeddingGemma, PaddleOCR Mobile, and daily usability polish).

---

## Building & Testing

The common tasks are wrapped in a [`justfile`](justfile) (install [`just`](https://github.com/casey/just), e.g. `pacman -S just`). Run `just` to list every recipe:

```bash
just test              # JVM unit tests + golden recall eval
just deploy            # build debug APK, install on the phone, launch
just keystore          # once: create your release signing key
just deploy-release    # build, sign and install the release APK
just logs              # follow Kist's logcat output
```

Each recipe calls a script in [`scripts/`](scripts/), and the scripts also work without `just` (e.g. `scripts/release.sh debug`). Shared settings are in [`scripts/lib.sh`](scripts/lib.sh): JDK 21 at `/usr/lib/jvm/java-21-openjdk`, the SDK at `~/Android/Sdk` and the release key at `~/keys/kist-release.jks`. Override them with `KIST_JAVA_HOME`, `ANDROID_HOME` and `KIST_KEYSTORE`. Set `KIST_KS_PASS` to skip the keystore password prompt.

The sections below show the underlying commands.

Gradle `8.14.3` requires **JDK 21** (if your default system `java` is newer, e.g. OpenJDK 27, set `JAVA_HOME` explicitly):

```bash
# Ensure local.properties points to your Android SDK
echo "sdk.dir=$HOME/Android/Sdk" > local.properties

# Run pure JVM unit & golden recall evaluation tests
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :core:model:test :core:engine:test

# Build debug APK
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :app:assembleDebug

# Install onto Pixel 8 Pro over ADB
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

---

## Release Build & Install on Your Phone

A release build is shrunk and optimized by R8, is not debuggable, and runs noticeably faster than the debug build. Gradle produces it **unsigned** (`app-release-unsigned.apk`), and Android refuses to install unsigned APKs, so you sign it yourself with your own key. No Play Store or Google account is involved.

**Short version:** run `just keystore` once, then `just deploy-release` for every build. Steps 1–4 below explain what those recipes do.

### 1. Create a signing key (once)

Keep the keystore **outside the repository** and back it up somewhere safe. Every future update must be signed with the same key: if you lose it, the only way to install a new build is to uninstall Kist, which deletes your vault.

```bash
mkdir -p ~/keys
keytool -genkeypair -v \
  -keystore ~/keys/kist-release.jks \
  -alias kist \
  -keyalg RSA -keysize 4096 -validity 10000
# keytool asks for a keystore password and a name; the name is only stored in the certificate.
```

Use the `keytool` from JDK 21 (`/usr/lib/jvm/java-21-openjdk/bin/keytool`) if your default `java` is a different version.

### 2. Build the release APK

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :app:assembleRelease
# → app/build/outputs/apk/release/app-release-unsigned.apk
```

### 3. Align and sign

`zipalign` and `apksigner` ship with the Android SDK build-tools:

```bash
BT=~/Android/Sdk/build-tools/36.0.0
OUT=app/build/outputs/apk/release

$BT/zipalign -p -f 4 $OUT/app-release-unsigned.apk $OUT/app-release-aligned.apk

JAVA_HOME=/usr/lib/jvm/java-21-openjdk $BT/apksigner sign \
  --ks ~/keys/kist-release.jks --ks-key-alias kist \
  --out $OUT/kist-release.apk $OUT/app-release-aligned.apk
# apksigner asks for the keystore password.

# Optional: check the signature
JAVA_HOME=/usr/lib/jvm/java-21-openjdk $BT/apksigner verify --print-certs $OUT/kist-release.apk
```

`apksigner` may print `WARNING: A restricted method in java.lang.System has been called`. That is a JDK notice and can be ignored.

### 4. Install over ADB

Enable **Developer options → USB debugging** on the phone, connect it, and confirm the prompt on the phone:

```bash
adb devices                      # the phone should be listed as "device"
adb install -r app/build/outputs/apk/release/kist-release.apk
```

To update later, repeat steps 2–4 with the same key; `-r` keeps your vault and downloaded models. Installing an older version over a newer one needs `adb install -r -d`, and may fail if the database schema went back.

### Switching from a debug install

Debug builds are signed with the SDK's debug key, release builds with yours. Android will not update one with the other: `adb install` fails with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`. You have two options:

- **Start fresh:** `adb uninstall io.github.tebben.kist`, then install the release APK. **This permanently deletes the vault (memories, images, files) and downloaded models.** There is no export yet (roadmap 4.2).
- **Keep your data:** sign the release APK with the debug key instead of your own (`just deploy-release debug`), so it updates the existing debug install in place:

  ```bash
  JAVA_HOME=/usr/lib/jvm/java-21-openjdk $BT/apksigner sign \
    --ks ~/.android/debug.keystore --ks-key-alias androiddebugkey --ks-pass pass:android \
    --out $OUT/kist-release.apk $OUT/app-release-aligned.apk
  ```

  The debug key is the same well-known key on every developer machine, so it doesn't prove who built the APK. That's fine for sideloading your own builds, but don't distribute APKs signed this way. Stick with one key from then on: switching keys later means uninstalling again.

---

## License

MIT — see [LICENSE](LICENSE).
