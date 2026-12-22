# Product Spec — Kist v1

## Goal

Give one primary user (Pixel 7 Pro) a zero-friction, 100% local pocket archive for **quick facts, dining/travel memories, tickets, recipes, receipts, and photos** that answers natural-language recall questions with verifiable links back to raw evidence.

---

## Core v1 Capabilities

1. **Instant Capture (`Save`):**
   - The bar's writing line at thumb reach: text note, Camera, Photos picker and small-file picker (PDF, `.txt`, `.md`), with an orange Save key once there is something to save, plus a home-screen quick-capture widget (`QuickCaptureWidgetProvider`).
   - Android Share Sheet quick-save overlay (`ShareReceiverActivity` handling `ACTION_SEND` and `ACTION_SEND_MULTIPLE` for text, images, PDF, and Markdown/text files; 2 to 20 files become one memory, or one each when the user says so on the sheet), plus **Save to Kist** in Android's text selection toolbar (`ACTION_PROCESS_TEXT`).
   - Users never label an attachment; Kist detects `PHOTO`, `SCREENSHOT`, `RECEIPT`, `TICKET`, `RECIPE`, or `DOCUMENT` automatically (ADR 0009).
   - Saving writes to `raw_memories` + `filesDir/media/` in `< 100 ms` and schedules `WorkManager` enrichment (`EnrichmentWorker`) asynchronously.
2. **Enrichment & Indexing (`WorkManager` + `:core:engine`):**
   - Extracts EXIF capture timestamp (`YYYY-MM-DD HH:mm`) and optional GPS coordinates, enriched locally with bundled offline GeoNames towns and user-named Known Places (ADR 0013).
   - Runs `PaddleOCR Mobile` on every image and reads text from PDF / `.txt` / `.md` files (`MediaTextReader`), extracts deterministic receipt facts (`ReceiptFactExtractor`), and runs Gemma 4 captions, summaries, and tags in the configured **Summary language**.
   - Generates `768`-dim text vectors and `768`-dim photo pixel vectors via `EmbeddingGemma 2` (`4 096`-token window, ADR 0016).
   - Configurable **Enrichment Queue** (`IMMEDIATE` or `CHARGING + IDLE` via `HeavyEnrichmentWorker`).
3. **Archive & Hybrid Search (`Find`):**
   - Ships with `Inbox` only (`INBOX`); users create, rename, recolour and delete custom Spaces from the Find page.
   - Search as you type on the bar's line in Find. Spaces and types are listed on the Find page with their counts; picking one browses it inside Find and the line then searches within it. **Calendar** and **Map** are pages in the same bar.
   - Tapping any memory opens its page (ADR 0027): photo, event day or receipt total, a fact table, tags and a small map, with one edit page for title, note, Space, type, saved-on day and event (user edit and type overlays, ADR 0008, 0010), display-time Markdown with clickable links/dates (ADR 0015), full-screen media viewer (`FullScreenMediaViewer`), and calendar hand-off.
4. **Grounded Recall (asking in `Find`):**
   - A question typed on the Find line is answered from the vault; the arrow key or a question mark asks instead of searching.
   - Runs `HybridRecallPipeline` (3-way FTS4 + text vector + photo pixel vector RRF, deterministic `DateMath`, and exact receipt spending via `SpendingAnalyzer`) across multi-turn conversations persisted in `ask_session.json`.
   - Renders the conversation as pages of type (ADR 0027): the question as a heading, the answer as reading text with a visible working state, sources numbered `01`, `02`, **New question** to reset the conversation, and **Save as note** to keep an answer as a memory.
5. **Settings (ADR 0027):**
   - **Settings** opens from the foot of the Find page and is grouped: Look, On-device AI, Places, Reminders, Privacy, Backup and export. The bar shows a short status word while Kist works.
   - **On-device AI** manages the model catalog (`Gemma 4 E2B`, `Gemma 4 E4B`, `EmbeddingGemma 2`, `PaddleOCR Mobile`), vault storage stats, **Update search vectors**, **Re-index vault**, **Enrichment Queue**, **Summary language**, **Places**, **App lock**, and local encrypted **Backup** (`.kistbackup` export/restore, ADR 0014), the opt-in encrypted **Google Drive** backup (daily and by hand, ADR 0031) plus a plain **Markdown + media export** to a picked folder (ADR 0024).

---

## Explicit v1 Exclusions (Out of Scope)

- Hold-to-talk / voice notes / microphone UI.
- 2-way sync, or a backup anyone but the user can read (the opt-in Google Drive backup of ADR 0031 is encrypted on the phone).
- Multi-user accounts or cloud fallback inference.
- Large multi-hundred-page PDF ingestion workflows.
