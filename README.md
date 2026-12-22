<img src="docs/assets/kist-icon.svg" width="56" height="56" alt="Kist icon" align="left">

# Kist

100% local, open-source Android personal memory archive built with Kotlin and Jetpack Compose.

<br clear="left">

[![CI](https://github.com/tebben/kist/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/tebben/kist/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-18191C)](LICENSE)
[![Android 10+](https://img.shields.io/badge/Android-10%2B%20(API%2029)-18191C)](app/build.gradle.kts)

Drop in quick facts, dining notes, tickets, recipes, receipts, and photos. Everything stays on your phone, gets indexed for hybrid full-text and vector search, and answers grounded questions with tappable source cards.

## Key Principles

- **100% local & pure FOSS:** no cloud calls, no Google Play Services, ML Kit, or Firebase, and no telemetry.
- **Instant capture (`< 100 ms`):** notes, photos, screenshots, receipts, tickets, recipes, and small PDF/Markdown/text files save immediately via Stream, the Android Share Sheet, text selection (`Save to Kist`), or the quick-capture widget; enrichment runs asynchronously in `WorkManager` with automatic media typing.
- **Immutable raw vs. rebuildable derived layer:** original text, media, timestamps, coordinates, and user edits are never overwritten; OCR, summaries, tags, and vectors live in versioned derived tables that rebuild cleanly via **Re-index vault**.
- **Hybrid recall:** combines SQLite FTS4 (BM25), EmbeddingGemma 2 text and photo pixel vectors (3-way RRF), deterministic `DateMath` and exact receipt spending, and grounded multi-turn Gemma 4 answers with tappable source slots.
- **Index interface:** a Swiss typographic, brutalist layout: one bar at the bottom (a writing line, and under it **Save**, **Find**, **Calendar** and **Map**), large page titles, rules instead of boxes, orange only for the action and what is coming up, dates as `Tue 22 Dec`, 24-hour times and a decimal comma (ADR 0027).
- **Offline places & encrypted backup:** bundled GeoNames town index and user-named Known Places, plus encrypted backup: one `.kistbackup` file, or daily to your own Google Drive.

## On-device models

- **LLM & vision:** Gemma 4 E2B / E4B via LiteRT-LM (Apache 2.0)
- **Embeddings (text & photos):** EmbeddingGemma 2 (`768`-dim, `4 096`-token window) via LiteRT-LM (Apache 2.0)
- **OCR:** PaddleOCR v5 Mobile via ONNX Runtime (Apache 2.0 / MIT)

Weights are never bundled in the APK and are downloaded explicitly in **Settings → On-device AI** or sideloaded via the system file picker.

## Architecture

```text
app/              Jetpack Compose K.01 UI, Share Sheet target, widget, KistContainer DI
core/data/        SQLite + FTS4 + vector BLOBs, EXIF/place resolver, WorkManager, backup
core/engine/      LlmEngine / EmbeddingEngine / OcrEngine contracts, HybridRecallPipeline
core/model/       Pure JVM domain models, DateMath, HybridRanker, European formatters
baselineprofile/  Macrobenchmark profile generator for release builds (ships nothing)
docs/             ADRs (decisions/), specs (spec/), rules/, design/
```

## Building & installing

Prerequisites: **JDK 21**, Android SDK (`local.properties` or `ANDROID_HOME`), and [`just`](https://github.com/casey/just) (all recipes call [`scripts/`](scripts/) directly; overrides live in [`scripts/lib.sh`](scripts/lib.sh)). Run `just` to list every recipe.

**Google Drive backup (optional, ADR 0031):** signing in needs a Google client id of your own. In the [Google Cloud console](https://console.cloud.google.com/), create a project, enable the Google Drive API, publish the app under Google Auth Platform (left on "Testing", the sign-in ends after 7 days), and create a client of the type *TVs and Limited Input devices*. Put its values in `local.properties` as `kist.google.clientId` and `kist.google.clientSecret`. Without them everything else works.

```bash
just test              # JVM unit tests & golden RAG recall eval
just screenshots       # Render Roborazzi Compose screenshots locally
just deploy            # Build "Kist Dev" (debug), install over ADB, launch
just deploy-demo       # Build & install Kist Dev and seed 50 realistic demo memories
just eval              # Ask eval: ~50 NL/EN questions on the phone with the real models (docs/spec/ask-eval.md)
just keystore          # Once: generate release signing key (~/keys/kist-release.jks)
just deploy-release    # Build, sign, and install daily "Kist" (release)
just logs              # Follow Kist Dev logcat (use `just logs release` for Kist)
```

Debug (**Kist Dev**, `io.github.tebben.kist.debug`, orange icon) and Release (**Kist**, `io.github.tebben.kist`, dark icon) install side by side with separate vaults and model directories. Back up `~/keys/kist-release.jks` and its password so release updates keep your vault intact, and run `just baseline-profile` with a phone connected after large UI changes to refresh the release AOT baseline profile.

## Documentation & License

- [Architecture Decisions](docs/decisions/0001-pure-foss-kotlin-stack.md) (`docs/decisions/`)
- [Specs](docs/spec/product-v1.md) (`docs/spec/`) · [Rules](docs/rules/foss-and-offline-invariants.md) (`docs/rules/`) · [Index interface](docs/decisions/0027-index-interface.md) (ADR 0027)
- Agent instructions: [AGENTS.md](AGENTS.md)

MIT — see [LICENSE](LICENSE).
