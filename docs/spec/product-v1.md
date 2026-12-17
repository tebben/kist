# Product Spec — Kist v1

## Goal

Give one primary user (Pixel 8 Pro) a zero-friction, 100% local pocket archive for **quick facts, dining/travel memories, receipts, and photos** that answers natural-language recall questions with verifiable links back to raw evidence.

---

## Core v1 Capabilities

1. **Instant Capture (`Stream`):**
   - Quick composer bar pinned at thumb reach: text note + Camera capture + Gallery image picker + small-file picker (PDF, `.txt`, `.md`) + Send. The Share Sheet takes the same. The user never labels an attachment; Kist detects photo, screenshot, receipt, or document (ADR 0009), so an emailed PDF invoice lands as a receipt.
   - Android Share Sheet target (`ACTION_SEND` for `text/plain` and `image/*`) pre-fills or captures content straight into Kist; highlighted text in any app offers **Save to Kist** in the selection toolbar (`ACTION_PROCESS_TEXT`).
   - Saving writes to `raw_memories` + `filesDir/media/` in `< 100 ms` and schedules `WorkManager` enrichment (`EnrichmentWorker`) asynchronously.
2. **Enrichment & Indexing (`WorkManager` + `:core:engine`):**
   - Extracts EXIF capture timestamp (`YYYY-MM-DD HH:mm`) and optional GPS context on photos.
   - Runs `OcrEngine` on every image to capture verbatim text (model numbers, totals, store names, chat and web text) and to detect the image type.
   - Generates concise summaries, tags, space routing (`Travel & Food`, `Home & Gear`, `Family`, `Ideas`), and `768`-dim text + photo embeddings (`EmbeddingEngine`).
3. **Archive & Hybrid Search (`Vault`):**
   - Instant `FTS + VEC` search box + Space filter chips (`ALL`, `TRAVEL`, `HOME`, `FAMILY`, `IDEAS`).
   - Tapping any memory opens the **Raw vs. Derived Inspector Sheet**.
4. **Grounded Recall (`Ask`):**
   - Optional Space scope selector (`ALL SPACES` or single space).
   - Runs `HybridRecallPipeline` (FTS4 + Vector RRF + deterministic `DateMath`), outputs concise Spotlight Answer Cards with `[MEM·XXX]` stamps and tappable Evidence Cards (`↗`).
5. **Local Engine Sheet (`● LOCAL · GEMMA 4` top-bar pill):**
   - Shows model catalog & load state (`Gemma 4 E2B`, `Gemma 4 E4B`, `EmbeddingGemma 2`, `PaddleOCR Mobile`), vault storage metrics, and **Re-index vault**.

---

## Explicit v1 Exclusions (Out of Scope)

- Hold-to-talk / voice notes / microphone UI.
- Cloud backup or 2-way sync. (An encrypted local backup file the user saves anywhere, e.g. Proton Drive, shipped post-v1 as roadmap 4.2 / ADR 0014.)
- Multi-user accounts or cloud fallback inference.
- Large multi-hundred-page PDF ingestion workflows.
