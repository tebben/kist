# Kist Implementation Roadmap

**Reference Hardware:** Google Pixel 8 Pro (12 GB RAM, Tensor G3, `arm64-v8a`)  
**How to use this file in a new session:** Point the agent to `docs/spec/roadmap.md`, pick the next unchecked item, and check off tasks here as milestones ship. Always record an ADR in `docs/decisions/` before adding new external dependencies. Unscheduled feature ideas live in [docs/spec/backlog.md](backlog.md).

---

## Milestone 1 — Foundation *(Complete)*

- [x] Multi-module Gradle project (`:core:model`, `:core:engine`, `:core:data`, `:app`) on `AGP 8.13.2`, `Kotlin 2.3.0`, `Compose BOM 2026.03.01`
- [x] Cross-tool agent documentation (`AGENTS.md`, `CLAUDE.md`, `docs/{rules,decisions,spec,design}/`, `.agents/skills/`)
- [x] Pure JVM core: domain models, `DateMath`, `EuropeanFormat`, `HybridRanker` (cosine + RRF), `QueryTokenizer`, `SpaceClassifier`, `CitationParser`, `GroundedPromptBuilder`, `HybridRecallPipeline`
- [x] SQLite v2 (`KistDatabaseHelper`): immutable `raw_memories`, rebuildable `derived_enrichments`, `memory_vectors`, built-in `FTS4` (`memory_fts`), `spaces` + `chat_space_scopes`, `ExifContextReader`, `MediaStoreManager`, `EnrichmentWorker`
- [x] **Field Index** Jetpack Compose UI: Matte Stone & Anodized Graphite + Signal Orange, uniform `1.dp` hairline borders, 3-tab nav (`Stream`, `Vault`, `Ask`), top-bar hardware pill opening **Local Engine**, Spotlight Answer Cards, Memory Inspector sheet, `+ SPACE` creation & manual Space assignment, `ACTION_SEND` Share Sheet intake, IME keyboard fix
- [x] JVM test suites passing (`DateMathTest`, `HybridRankerTest`, `CitationParserTest`, `CanonicalRecallEvalTest`, `SpaceClassifierTest`) & debug APK verified

### Currently Stubbed (Milestone 1 Fallbacks in `core/engine/.../StubEngines.kt`)

- `LocalHeuristicEmbeddingEngine` (256-dim deterministic hash/ngram fallback)
- `StubLlmEngine` (extractive grounded prompt responder; still the fallback when no Gemma 4 bundle is installed)
- `StubOcrEngine` (no-op OCR fallback when PaddleOCR Mobile weights are not installed)

---

## Milestone 2 — Real On-Device FOSS Inference (Pixel 8 Pro)

- [x] **2.1 Model Storage & Lifecycle Manager (`Local Engine`)**
  - Implement `ModelLifecycleManager` with explicit `unload()` on idle timeout and Android `onTrimMemory` so heavy VLMs and OCR weights do not trigger LMK kills.
  - Add SAF file import/sideloading (`.litertlm`, `.onnx`) in **Local Engine** plus explicit user-triggered download from Hugging Face with SHA-256 verification and `INTERNET` permission added only when download UI lands.
- [x] **2.2 Real Embeddings (`EmbeddingGemma 300M`)**
  - Implement `EmbeddingEngine` backed by `EmbeddingGemma 300M` (256-dim Matryoshka truncation, task prompt prefixes for document vs. query).
  - Verify **Re-index vault** upgrades `memory_vectors` seamlessly with `model_id` tracking.
- [x] **2.3 Real Receipt OCR (`PaddleOCR Mobile`)**
  - Implement `OcrEngine` using `onnxruntime-android` (`PaddleOCR v5 Mobile`, Apache 2.0) after recording ADR 0006.
  - Extract verbatim store names, model/serial numbers, ISO dates, and totals into `derived_enrichments.ocr_text` + `structured_facts`.
- [x] **2.4 Real Local VLM & Grounded Synthesis (`LiteRT-LM` + `Gemma 4 E2B / E4B`)**
  - Implement `LlmEngine` using `com.google.ai.edge.litertlm:litertlm-android` (Apache 2.0, GPU/CPU backend) after recording ADR 0007 (with Play/GMS transitive exclusions).
  - Wire grounded single-pass **Ask** synthesis (`GroundedPromptBuilder`), photo visual captioning (`describeImage`), structured tag/summary extraction, and optional LLM-backed `SpaceClassifier`.

---

## Milestone 3 — Daily Usability & Polish

- [x] **3.1 Memory & Space Editing:** Edit/delete memories (preserving raw/derived separation), edit Space name/description/color, and delete Spaces (safely moving affected items back to `Inbox`).
  - Text edits live in the `memory_user_edits` overlay (schema v3, ADR 0008); the Inspector shows original vs. edit with **Revert**. Deleting a memory removes its media copy. Space editing via the `EDIT <CODE>` chip in Vault.
- [x] **3.2 Full-Screen Media Viewer:** Pinch-to-zoom full-resolution viewer when tapping photo or receipt thumbnails in cards and `MemoryInspectorSheet`. *(`FullScreenMediaViewer`: EXIF-upright decode capped at 4096 px, pinch/pan/double-tap via pure `ImageViewportMath`. Opens from photo-card thumbnails and the Inspector image; receipt cards carry no thumbnail, so receipt scans open from the Inspector.)*
- [x] **3.3 Home Screen Quick-Capture Widget:** Lightweight `AppWidgetProvider` / `Glance` widget launching directly into Stream composer or camera capture. *(Platform `RemoteViews` 4x1 strip — no Glance dependency — with `NOTE` / `CAMERA` / `IMAGE` deep links; the original `PHOTO` / `RECEIPT` actions still open the camera.)*
- [x] **3.4 Enrichment Queue Controls:** Toggle in **Local Engine** to restrict heavy VLM enrichment to charging/idle constraints in `WorkManager`, plus a manual **Enrich pending** trigger. *(`EnrichmentQueue` + `HeavyEnrichmentWorker`; decisions in pure `EnrichmentQueuePolicy`.)*
- [x] **3.5 Automatic Media Typing & Small Files:** One image capture path (composer, Share Sheet, widget) with no Photo/Receipt choice. OCR runs on every image; pure `MediaTypeDetector` classifies `PHOTO` / `SCREENSHOT` / `RECEIPT` / `DOCUMENT` into `derived_enrichments.media_type` (schema v4, ADR 0009), and Gemma captions each type with its own prompt. Small PDF / `.txt` / `.md` files are `FILE` memories: platform `PdfRenderer` text layer or page OCR, emailed PDF invoices detected as receipts, opened in a viewer app. **Re-index vault** re-detects older photos.
- [x] **3.6 Capture & Recall Flow Polish (ADR 0010):** Share Sheet quick save without opening Kist (`ShareReceiverActivity`, multi-item, subject + text), live `READING…` / `AI SUMMARY…` card progress, Inspector type correction (`memory_user_types` overlay), duplicate hints (same file / same receipt), **UPCOMING** filter with calendar hand-off, Vault type filter chips, exact receipt spending sums in Ask (`SpendingAnalyzer`), and a one-time re-index banner.
- [x] **3.7 Text-Selection Intake:** `ACTION_PROCESS_TEXT` filter on `ShareReceiverActivity`, so highlighting text in any app offers **Save to Kist** in the floating selection toolbar and quick-saves it as a note through the same sheet. Read-only (the selection is never replaced); pure `SharedText` trims, normalises line breaks, and caps very long selections.
- [x] **3.8 App Lock:** Fingerprint, face or screen-lock unlock on launch and return, through the platform `android.hardware.biometrics.BiometricPrompt` (no new dependency) with the device PIN/pattern/password as fallback. On by default in the release "Kist", off in the debug "Kist Dev"; **Local Engine → Security** toggles it and sets the timeout (now / 1 / 5 / 15 min). In-app hand-offs (camera, pickers, viewers) get a 5 min grace; phones without a screen lock are never locked out; Recents thumbnails are hidden while it is on. Share Sheet quick save stays unlocked (write-only). Rules in pure `AppLockPolicy`.
- [x] **3.9 Summary Language:** **Local Engine → Enrichment Queue → Summary language** picks the language of AI captions, summaries and tags: `english` (default, small models write it best), `auto` (the model follows the note's language, else the text in the image or document, else English; works for any language, no detector or ML Kit), or any language from the `▾` list (`SummaryLanguages.ALL`, 23 languages Gemma writes well). Notes, OCR and file text are never translated. `SemanticEchoGuard` drops a summary that only restates the note in another language (EmbeddingGemma cosine ≥ `0.88`, skipped on the hash fallback or when the summary adds a number). No pipeline bump: **Re-index vault** rewrites older summaries in the chosen language.

---

## Milestone 4 — Post-v1 Scope

- [ ] **4.1 Scoped Chats:** Multi-conversation Ask threads wired to `chat_space_scopes` so each thread can restrict retrieval to selected Spaces.
- [x] **4.2 Encrypted Backup Export & Restore (ADR 0014):** Export `kist.db` + `media/` into a single encrypted archive via Android SAF for one-way backup (e.g., Proton Drive). *(Local Engine → **Backup**: one `.kistbackup` file, AES-256-GCM in 1 MiB chunks, PBKDF2-HMAC-SHA256 600k passphrase key. Models, App lock and the HF token stay out; location and photo GPS are kept. Restore decrypts and checks the whole file in a staging folder first, shows what it will replace, swaps with rollback, and restarts Kist. Works between Kist and Kist Dev.)*
