# Product Spec — Kist v1

## Goal

Give one primary user (Pixel 7 Pro) a zero-friction, 100% local pocket archive for **quick facts, dining/travel memories, tickets, recipes, receipts, and photos** that answers natural-language recall questions with verifiable links back to raw evidence.

---

## Core v1 Capabilities

1. **Instant Capture (`Stream`):**
   - Capture deck pinned at thumb reach: text note + Camera capture (`cam`) + Gallery image picker (`img`) + small-file picker (PDF, `.txt`, `.md` via `file`) + `save`, plus a home-screen quick-capture widget (`QuickCaptureWidgetProvider`).
   - Android Share Sheet quick-save overlay (`ShareReceiverActivity` handling `ACTION_SEND` and `ACTION_SEND_MULTIPLE` for text, images, PDF, and Markdown/text files), plus **Save to Kist** in Android's text selection toolbar (`ACTION_PROCESS_TEXT`).
   - Users never label an attachment; Kist detects `PHOTO`, `SCREENSHOT`, `RECEIPT`, `TICKET`, `RECIPE`, or `DOCUMENT` automatically (ADR 0009).
   - Saving writes to `raw_memories` + `filesDir/media/` in `< 100 ms` and schedules `WorkManager` enrichment (`EnrichmentWorker`) asynchronously.
2. **Enrichment & Indexing (`WorkManager` + `:core:engine`):**
   - Extracts EXIF capture timestamp (`YYYY-MM-DD HH:mm`) and optional GPS coordinates, enriched locally with bundled offline GeoNames towns and user-named Known Places (ADR 0013).
   - Runs `PaddleOCR Mobile` on every image and reads text from PDF / `.txt` / `.md` files (`MediaTextReader`), extracts deterministic receipt facts (`ReceiptFactExtractor`), and runs Gemma 4 captions, summaries, and tags in the configured **Summary language**.
   - Generates `768`-dim text vectors and `768`-dim photo pixel vectors via `EmbeddingGemma 2` (`4 096`-token window, ADR 0016).
   - Configurable **Enrichment Queue** (`IMMEDIATE` or `CHARGING + IDLE` via `HeavyEnrichmentWorker`).
3. **Archive & Hybrid Search (`Vault`):**
   - Ships with `Inbox` only (`INBOX`); users create, edit, and delete custom Spaces (`+ SPACE` / `EDIT`).
   - Instant search bar with `MIX` / `FTS` / `VEC` mode key, a `LIST` / `MAP` switch, and two filter keys (`ALL SPACES ▾`, `ALL TYPES ▾`) that fold out the Space chips and the type and date filter chips (`NOTES`, `PHOTOS`, `SCREENSHOTS`, `RECEIPTS`, `TICKETS`, `RECIPES`, `DOCUMENTS`, `UPCOMING`), and `@PLACE` chips.
   - Tapping any memory opens the K.01 **Inspector Sheet** showing immutable raw capture vs. derived index, user edit and type overlays (ADR 0008, 0010), display-time Markdown with clickable links/dates (ADR 0015), full-screen media viewer (`FullScreenMediaViewer`), and calendar hand-off.
4. **Grounded Recall (`Ask`):**
   - Optional Space scope selector (`ALL SPACES` or single space).
   - Runs `HybridRecallPipeline` (3-way FTS4 + text vector + photo pixel vector RRF, deterministic `DateMath`, and exact receipt spending via `SpendingAnalyzer`) across multi-turn conversations persisted in `ask_session.json`.
   - Renders the K.01 **Ask Instrument Transcript** (ADR 0011): query slips, reply panels with plain-text answers and a one-line footer (cited `MEM` codes that open as K.01 memory slots, model and time), `+ NEW` to reset the active conversation, and `+ SAVE` to save an answer as a memory.
5. **K.01 Display Header & Local Engine Sheet (ADR 0012):**
   - Top **Display Header** (configurable `STRIP` or `PANEL`) shows a live activity ticker/level meter and engine LED; tapping opens the full-height **Local Engine** sheet.
   - **Local Engine** manages the model catalog (`Gemma 4 E2B`, `Gemma 4 E4B`, `EmbeddingGemma 2`, `PaddleOCR Mobile`), vault storage stats, **Update search vectors**, **Re-index vault**, **Enrichment Queue**, **Summary language**, **Places**, **App lock**, and local encrypted **Backup** (`.kistbackup` export/restore, ADR 0014) plus a plain **Markdown + media export** to a picked folder (ADR 0024).

---

## Explicit v1 Exclusions (Out of Scope)

- Hold-to-talk / voice notes / microphone UI.
- Cloud backup or 2-way sync (the user-saved local encrypted `.kistbackup` export of ADR 0014 is offline/manual).
- Multi-user accounts or cloud fallback inference.
- Large multi-hundred-page PDF ingestion workflows.
