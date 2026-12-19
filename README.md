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
- **K·01 unibody instrument UI:** anodized micro-grain shell with `1,5 dp` modular seams, icon-only 3-key matte neumorphic keybed (**Stream · Vault · Ask**), inlaid `5×7` dot-matrix OLED header (`3×3` Memory Matrix + circular `ENG` key → **Local Engine** with Light/Dark/System finish override), uniform `80 dp` machined-plate memory slots, colour = function, and European/metric formats (`YYYY-MM-DD`, `HH:mm`, decimal comma).
- **Offline places & encrypted backup:** bundled GeoNames town index and user-named Known Places, plus local encrypted `.kistbackup` export and restore.

## On-device models

- **LLM & vision:** Gemma 4 E2B / E4B via LiteRT-LM (Apache 2.0)
- **Embeddings (text & photos):** EmbeddingGemma 2 (`768`-dim, `4 096`-token window) via LiteRT-LM (Apache 2.0)
- **OCR:** PaddleOCR v5 Mobile via ONNX Runtime (Apache 2.0 / MIT)

Weights are never bundled in the APK and are downloaded explicitly in **Local Engine** or sideloaded via the system file picker.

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
- [Specs](docs/spec/product-v1.md) (`docs/spec/`) · [Rules](docs/rules/foss-and-offline-invariants.md) (`docs/rules/`) · [K.01 Design](docs/design/k01-concept.md) (`docs/design/`)
- Agent instructions: [AGENTS.md](AGENTS.md)

MIT — see [LICENSE](LICENSE).
