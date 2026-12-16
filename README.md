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

## License

MIT — see [LICENSE](LICENSE).
