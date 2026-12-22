# AGENTS.md — Kist Project Constitution

**Project:** `Kist` (`io.github.tebben.kist`) — 100% local, FOSS Android personal memory archive  
**Primary Reference Hardware:** Google Pixel 7 Pro (12 GB RAM, Tensor G2, `arm64-v8a`)  
**Tooling Compatibility:** Canonical project instructions for Antigravity, GitHub Copilot, and Claude Code (imported via `CLAUDE.md`).

---

## Build, Test & Verify Commands

Gradle `8.14.3` / AGP `8.13.2` requires **JDK 21** (do not use system OpenJDK 27). Convenience recipes live in [`justfile`](justfile) (`just test`, `just lint`, `just screenshots`, `just build`, `just deploy`, `just deploy-demo`, `just seed-demo`, `just deploy-release`):

```bash
# Pure JVM unit & golden RAG recall eval tests (fast)
just test
# or: JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :core:model:test :core:engine:test

# Full unit, Robolectric/Compose screenshot tests & Android lint (matches CI)
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :core:model:test :core:engine:test :core:data:testDebugUnitTest :app:testDebugUnitTest :core:data:lintDebug :app:lintDebug

# JVM screenshots of the main screens (no device/emulator needed) → app/build/outputs/roborazzi/*.png
just screenshots
# or: JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :app:recordRoborazziDebug

# CI (.github/workflows/ci.yml) runs the tests above, lint, and :app:assembleDebug on every PR and push to main.
# .github/workflows/pr-title.yml validates Conventional Commit PR titles; .github/workflows/screenshots.yml runs
# Roborazzi screenshot comparisons on demand (workflow_dispatch). Screenshot tests pin the wall clock via
# KistClock in ScreenshotKistApplication; read time through KistClock, never LocalDate.now(), so renders stay repeatable.

# Ask eval with the REAL on-device models (EmbeddingGemma 2 + selected Gemma) on the phone: 73 NL/EN questions over a
# fixed eval vault in its own kist_eval.db (Kist Dev's vault untouched). Report → eval-results/<run>/report.md, compared
# with the previous run. Run before and after any retrieval, prompt or model change. See docs/spec/ask-eval.md.
just eval <label>                 # e.g. just eval before-nearby; `just eval x place,ticket` for a subset
just eval-compare eval-results/<a> eval-results/<b>

# OCR bench on the phone: PaddleOCR vs the selected Gemma as OCR on 13 synthetic receipts/documents
# (scripts/ocr-bench/set), scored against the printed text, plus production enrichment timing. Run before and after
# any OCR, image prep or receipt extraction change. See docs/spec/ocr-bench.md.
just ocr-bench <label>

# Full debug APK build & install on Pixel 7 Pro (or `just deploy-demo` to also seed 50 realistic demo memories)
just deploy
just seed-demo
# or: JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :app:assembleDebug && adb install -r app/build/outputs/apk/debug/app-debug.apk
```

---

## Module Map

- `core/model` — Pure Kotlin/JVM domain models, `DateMath`, `HybridRanker` (RRF + cosine), `VectorQuantizer` / `FlatInt8VectorSet` (ADR 0020), `EuropeanFormat`. **Zero Android SDK imports.**
- `core/engine` — Pure Kotlin/JVM inference contracts (`LlmEngine`, `EmbeddingEngine`, `OcrEngine`, `ModelLifecycleManager`), `GroundedPromptBuilder`, `CitationParser`, `HybridRecallPipeline`, the Ask eval set + scorer (`eval/`), and deterministic test/fallback stubs. **Zero Android SDK imports.**
- `core/data` — Android SQLite (`KistDatabaseHelper` + FTS4 + compact int8 BLOB vectors, ADR 0020), `ExifContextReader`, `MediaStoreManager`, `KistRepository` (public API, capture and enrichment) over `MemoryRecordReader` (record SQL), `FtsIndex` (every FTS write, `docid = memory_id`), `VectorStore` (vectors + search caches), `EnrichmentFailureStore` and `MemoryLinkStore` (ADR 0028), `MemoryFileStore` / `MemoryFileReader` (several files per memory, ADR 0030), `VaultBackupManager` (one-file backup and restore, ADR 0014), `FolderBackupManager` + `FolderBackupWorker` over `drive/` (encrypted Google Drive backup without Google libraries, ADR 0031), `EnrichmentWorker` / `HeavyEnrichmentWorker` + `EnrichmentQueue`, `MediaBitmapDecoder`.
- `app` — Jetpack Compose **Index** UI in `ui/index/` (ADR 0027; `IndexApp` reads its state from plain `@Stable` holders: `KistAppState` with `VaultState`, `AskState`, `InspectorState`; no ViewModels), `KistContainer` manual DI, `MainActivity` (quick-capture widget deep links), `share/ShareReceiverActivity` (Share Sheet quick save, `ACTION_SEND` / `ACTION_SEND_MULTIPLE` / `ACTION_PROCESS_TEXT`), `widget/QuickCaptureWidgetProvider`.
- `baselineprofile` — test-only Macrobenchmark module that records the release baseline profile on the phone (`just baseline-profile`); ships nothing.

---

## Non-Negotiable Invariants

1. **Pure FOSS & Offline Only:** Never add `com.google.android.gms.*`, Google ML Kit, Firebase, closed-source SDK blobs, or cloud LLM calls. The Google Drive backup (ADR 0031) uses plain HTTPS and only ever sends encrypted files.
2. **Immutable Raw vs. Re-indexable Derived:** Never overwrite `raw_memories` or user edits during OCR/AI enrichment; derived tables (`derived_enrichments`, `memory_vectors`) carry `pipeline_version` and `model_id` and must stay safely rebuildable.
3. **Minimal Dependencies:** Do not add Hilt/Dagger, Room/KSP, `material-icons-extended`, AppCompat, or XML Material unless backed by a new ADR in `docs/decisions/`.
4. **Index Interface & v1 Scope (ADR 0027, ADR 0029):** Swiss typographic, brutalist: rules not boxes (`1,5 dp` rules and tiles, `1 dp` keys), one bottom bar (an unframed writing line set as the next entry of the list, and under it **Save** / **Find** / **Calendar** / **Map** in one heavy size with equal white between them, the active one in ink and the others in grey; the bar stays on Calendar and Map without the writing line), controls at the bottom and large page titles at the top, Save is the unfiltered stream and Find holds search, ask, Spaces, types and Settings, orange only for the action and what is upcoming, any other colour is a Space, poster heading blocks only for months, Find, Ask and a memory (ADR 0029), one title rule (first line of the note when at most 64 characters, else its first short sentence, else no title; text Kist wrote is labelled), motion by cuts and single-axis slides, **no voice/microphone buttons**, **no sync and no cloud but one** (the opt-in, end-to-end encrypted backup to the user's own Google Drive of ADR 0031; the encrypted file export of ADR 0014 and the plain Markdown export of ADR 0024 are local files), interface dates as day month year with the month as a word (`Tue 22 Dec`, `22 Dec 2026`; storage and exports stay ISO `YYYY-MM-DD`), 24-hour `HH:mm`, decimal comma.
5. **Git Commit, PR Title & Branch Prefixes:** Use Conventional Commits (`type(scope?): subject` with `feat`, `fix`, `docs`, `refactor`, `test`, `chore`, `build`, `ci`, `perf`, `revert`) and matching lowercase kebab-case branch prefixes (`feat/`, `fix/`, `docs/`, `refactor/`, `test/`, `chore/`). PR titles must also follow Conventional Commits (enforced in CI, squash-merged into `main`, read by `release-please`). See [docs/rules/git-conventions.md](docs/rules/git-conventions.md).

---

## Documentation & Skills Index

- **Rules (Mandatory):**
  - [docs/rules/architecture-and-code-quality.md](docs/rules/architecture-and-code-quality.md)
  - [docs/rules/foss-and-offline-invariants.md](docs/rules/foss-and-offline-invariants.md)
  - [docs/rules/git-conventions.md](docs/rules/git-conventions.md)
  - [docs/rules/ui-field-index.md](docs/rules/ui-field-index.md)
- **Architecture Decisions (ADRs):**
  - [docs/decisions/0001-pure-foss-kotlin-stack.md](docs/decisions/0001-pure-foss-kotlin-stack.md)
  - [docs/decisions/0002-immutable-raw-vs-derived-storage.md](docs/decisions/0002-immutable-raw-vs-derived-storage.md)
  - [docs/decisions/0003-field-index-ux-and-hybrid-rag.md](docs/decisions/0003-field-index-ux-and-hybrid-rag.md)
  - [docs/decisions/0004-model-storage-lifecycle-and-download.md](docs/decisions/0004-model-storage-lifecycle-and-download.md)
  - [docs/decisions/0005-onnx-runtime-and-embeddinggemma.md](docs/decisions/0005-onnx-runtime-and-embeddinggemma.md)
  - [docs/decisions/0006-paddleocr-mobile-onnx-and-receipt-extraction.md](docs/decisions/0006-paddleocr-mobile-onnx-and-receipt-extraction.md)
  - [docs/decisions/0007-litert-lm-gemma4-local-vlm.md](docs/decisions/0007-litert-lm-gemma4-local-vlm.md)
  - [docs/decisions/0008-user-edit-overlay-and-deletion.md](docs/decisions/0008-user-edit-overlay-and-deletion.md)
  - [docs/decisions/0009-automatic-media-type-detection.md](docs/decisions/0009-automatic-media-type-detection.md)
  - [docs/decisions/0010-quick-share-type-overlay-and-exact-spending.md](docs/decisions/0010-quick-share-type-overlay-and-exact-spending.md)
  - [docs/decisions/0011-ask-instrument-transcript.md](docs/decisions/0011-ask-instrument-transcript.md)
  - [docs/decisions/0012-k01-instrument-redesign.md](docs/decisions/0012-k01-instrument-redesign.md)
  - [docs/decisions/0013-location-and-known-places.md](docs/decisions/0013-location-and-known-places.md)
  - [docs/decisions/0014-encrypted-vault-backup.md](docs/decisions/0014-encrypted-vault-backup.md)
  - [docs/decisions/0015-memory-text-formatting.md](docs/decisions/0015-memory-text-formatting.md)
  - [docs/decisions/0016-embeddinggemma-2-experimental-photo-search.md](docs/decisions/0016-embeddinggemma-2-experimental-photo-search.md)
  - [docs/decisions/0017-map-view-maplibre-openfreemap.md](docs/decisions/0017-map-view-maplibre-openfreemap.md)
  - [docs/decisions/0018-segment-lcd-header.md](docs/decisions/0018-segment-lcd-header.md)
  - [docs/decisions/0019-unibody-op1-instrument-deck.md](docs/decisions/0019-unibody-op1-instrument-deck.md)
  - [docs/decisions/0020-int8-vector-quantization-and-flat-index.md](docs/decisions/0020-int8-vector-quantization-and-flat-index.md)
  - [docs/decisions/0021-data-block-memory-slots.md](docs/decisions/0021-data-block-memory-slots.md)
  - [docs/decisions/0022-user-date-overlay-and-date-suggestions.md](docs/decisions/0022-user-date-overlay-and-date-suggestions.md)
  - [docs/decisions/0023-vault-dates-view.md](docs/decisions/0023-vault-dates-view.md)
  - [docs/decisions/0024-plain-markdown-export.md](docs/decisions/0024-plain-markdown-export.md)
  - [docs/decisions/0025-single-pass-vlm-and-batched-ocr.md](docs/decisions/0025-single-pass-vlm-and-batched-ocr.md)
  - [docs/decisions/0026-paddleocr-reads-gemma-understands.md](docs/decisions/0026-paddleocr-reads-gemma-understands.md)
  - [docs/decisions/0027-index-interface.md](docs/decisions/0027-index-interface.md)
  - [docs/decisions/0028-linked-memories.md](docs/decisions/0028-linked-memories.md)
  - [docs/decisions/0029-poster-blocks.md](docs/decisions/0029-poster-blocks.md)
  - [docs/decisions/0030-several-files-per-memory.md](docs/decisions/0030-several-files-per-memory.md)
  - [docs/decisions/0031-google-drive-backup.md](docs/decisions/0031-google-drive-backup.md)
- **Specs & Design:**
  - [docs/spec/backlog.md](docs/spec/backlog.md) *(Unscheduled Feature Ideas & Backlog)*
  - [docs/spec/product-v1.md](docs/spec/product-v1.md)
  - [docs/spec/data-model.md](docs/spec/data-model.md)
  - [docs/spec/hybrid-rag-pipeline.md](docs/spec/hybrid-rag-pipeline.md)
  - [docs/spec/ask-eval.md](docs/spec/ask-eval.md) *(Real-model Ask eval on the phone: vault, questions, scores)*
  - [docs/spec/ocr-bench.md](docs/spec/ocr-bench.md) *(PaddleOCR vs Gemma OCR bench on the phone: set, metrics)*
  - [docs/design/field-index.md](docs/design/field-index.md) *(retired pre-K·01 look, kept as history)*
  - [docs/design/k01-concept.md](docs/design/k01-concept.md) *(retired K·01 instrument look, superseded by ADR 0027)*
- **Agent Skills (`.agents/skills/`):**
  - `build-and-verify`, `rag-eval`, `record-adr`, `schema-migration`
