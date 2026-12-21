# Kist Feature Backlog & Ideas

Unscheduled feature ideas, optimizations, and UX improvements live here until prioritized.
Every item promoted to active implementation must preserve Kist's FOSS/offline invariants ([docs/rules/foss-and-offline-invariants.md](../rules/foss-and-offline-invariants.md)) and record an ADR in `docs/decisions/` before adding external dependencies.

**Size legend:** `S` (hours) · `M` (a day or two) · `L` (several days)

> **Pick-up priorities:** If picking just two tracks next:
> 1. **Ask upgrade (#1)** — multimodal query-time vision, passage chunking, and temporal/agenda retrieval unlock the biggest leap using models already loaded in RAM.
> 2. **Speed & scaling (#2 + #17)** — single-pass VLM, batched OCR, and fixing the 300 ms full-scan refresh loop give immediate battery, latency, and smoothness gains on every capture.

---

## 1. Ask, Retrieval & On-Device AI

### 1. Multimodal Ask, Passage Chunking & Temporal Retrieval (`L`)
Ask currently leaves significant hardware capability and recall accuracy on the table across four connected gaps:
- **Query-time vision:** Gemma 4 E2B/E4B is a native VLM already sitting in GPU RAM, yet `LiteRtLmEngine.generateInteractive` (`core/data/.../models/LiteRtLmEngine.kt`) only sends text. On visual or detail questions hitting an image memory (e.g. a Wi-Fi router sticker, breaker box, or whiteboard whose 25-word caption skipped the answer), pass the top 1–2 matched images directly to Gemma.
- **Passage chunking & snippet windows:** There is a silent truncation mismatch across the pipeline:
  - `MediaTextReader` (`core/data/.../MediaTextReader.kt`) caps PDFs at `MAX_PDF_PAGES = 5` and `MAX_TEXT_CHARS = 20 000`.
  - `LiteRtEmbeddingGemma2Engine` embeds up to `MAX_DOCUMENT_CHARS = 13 000` (`4 096` tokens).
  - `GroundedPromptBuilder.MAX_OCR_CHARS_PER_RECORD` (`core/engine/.../GroundedPromptBuilder.kt`) chops OCR/file text down to `1 200` chars (~200 words).
  A clause or itinerary detail on page 2 gets retrieved accurately and then dropped before Gemma reads it. Add passage chunking (or query-centered snippet windows around matched terms) and lift or expand the 5-page PDF cap.
- **Temporal & agenda retrieval:** `SpendingAnalyzer` handles date ranges deterministically for receipts, but nothing else does. Extend deterministic date-range routing so questions like *"what did I save last week?"* or *"what's coming up this weekend?"* query `captured_date` ranges and `EventResolver` instead of relying purely on stopword-stripped FTS + vector similarity.
- **Refusal citation fix & cancel key:**
  - `HybridRecallPipeline.ensureCitationPresent` (`core/engine/.../HybridRecallPipeline.kt`) unconditionally appends `[MEM·XXX]` to the answer even when Gemma faithfully replies *"I don't know"*, creating bogus citations.
  - `AskScreen` / `AskState` (`app/.../ui/ask/`) have no **Stop / Cancel** key while Gemma is decoding. Add cancellation that interrupts `generateInteractive` cleanly.

### 2. Receipt Facts & Receipt Summary Quality (`S`)
PaddleOCR is the only OCR stack and Gemma never reads text for the index (ADR 0026). The OCR bench (`just ocr-bench`)
found these follow-ups; re-run it before and after each fix.
- **Total on the line above:** when the amount is printed just above `TOTAAL` (Coolblue, Shell in the set),
  `ReceiptFactExtractor` finds no total with either engine. Pair a bare total label with the amount on the line
  before it as well as after.
- **Receipt summaries:** the text pass names the capture date instead of the receipt date (3 of 10), summarised a
  Dutch receipt in Portuguese under **Auto** language, and turns OCR misreads and dates into tags (`#köin`,
  `#2026-12-20`). Label the capture date in the prompt, check the language against the OCR, and drop date and
  misspelled tags.
- **Real receipts:** run the bench on a few real (uncommitted) receipt photos before revisiting a Gemma re-read for
  low-confidence reads.

### 3. Model RAM Profiling & 256-Dim MRL Evaluation (`S`)
Follow-up measurements for shipped idle unload / Model memory readout (`#81`) and symmetric int8 vector quantization (ADR 0020, `#70`):
- **On-device RAM profiling:** Measure actual PSS/RSS via `dumpsys meminfo` across EmbeddingGemma 2 + Gemma 4 E2B/E4B load, active decode, idle, and eviction cycles on the Pixel 7 Pro to confirm memory headroom and rule out OOM/freeze pressure.
- **PaddleOCR working set:** the OCR bench saw +619 MB app memory during a PaddleOCR run on the Pixel 7 Pro (ADR 0026); split it into ONNX Runtime arenas and decoded bitmaps.
- **256-dim Matryoshka truncation eval:** Benchmark 256-dim MRL truncation vs 768-dim using `just eval` to see whether a further 3× vector shrink holds Dutch/English recall quality.

---

## 2. Vault Search, Intelligence & Connections

### 4. Filter-First Vault Search, Match Snippets, Date Ranges & Saved Searches (`M`)
- **Filter-first retrieval:** In `KistRepository.searchVault` (`core/data/.../KistRepository.kt`), `VaultFilter` (`RECEIPTS`, `RECIPES`, …) and `knownPlaceId` (`@HOME`) are applied *after* fetching global top-30 FTS + top-30 vector hits. Searching inside a filtered view silently drops valid matches ranked #31+ globally. Push type and known-place predicates into SQL FTS and vector scoring directly.
- **Match snippets & term highlighting:** Deep OCR or PDF matches still render only the top 2 lines of the note/caption on Vault result slots, hiding *why* a hit matched. Show a 1-line highlighted match excerpt on Vault search hits and highlight matched query terms when opening `MemoryInspectorSheet`.
- **Date-range filter:** Add Vault date filtering (`2026`, `THIS MONTH`, custom start/end range).
- **Saved searches:** Allow pinning reusable smart-filter combinations (e.g. *"receipts over € 50 this year"*) as one-tap Vault keys.

### 5. Receipts Spend Ledger & Warranty Expiry Tracking (`M`)
Builds directly on `ReceiptFactExtractor` and `SpendingAnalyzer`:
- **Receipts spend ledger:** When filtering Vault to `RECEIPTS` (or as a sub-view), surface a deterministic summary strip/ledger with monthly totals, receipt count, and breakdown by store or category in segment-display style.
- **Warranty reminders:** Combine a receipt's purchase date with any extracted warranty term into a calculated end date, expose an **Expiring soon** filter in Vault, and feed expiry dates into the existing local reminders scheduler (`#76`) for a 30-day heads-up (100% local, no cloud).

### 6. Related Memories & Clickable `MEM·XXX` Cross-Links (`S–M`)
`VectorStore` (`core/data/.../VectorStore.kt`) already keeps every memory's 768-dim EmbeddingGemma 2 vector hot in flat contiguous int8 RAM (`FlatInt8VectorSet`, ~1 ms scan, zero LLM cost):
- **RELATED strip in Inspector:** Show a quiet 3-row **RELATED** section inside `MemoryInspectorSheet` blending semantic cosine neighbors with same-day and same-place proximity (plus optional manual links later).
- **Clickable `MEM·XXX` links:** Parse `MEM·XXX` references as tappable links in `MemoryText` (`app/.../ui/components/MemoryText.kt`) so manual notes and saved Ask answers (`Sources: MEM·011…`) jump straight to the referenced memory.

### 7. People Index (`M`)
- Extract recurring person names from notes and captions (building on `NameSpellingGuard`) into a rebuildable derived index.
- Support filtering Vault and scoping Ask queries by person.

---

## 3. Capture, Living Memories & Triage

### 8. Multi-Attachment Memories (`L`)
`raw_memories` (`core/data/.../KistDatabaseHelper.kt`) currently stores a single `media_rel_path`, `PickPhotoWithLocation` (`app/.../location/PickPhotoWithLocation.kt`) is single-select, and `ACTION_SEND_MULTIPLE` in `ShareReceiverActivity` explodes batch shares into disconnected memories.
- Add an immutable `memory_attachments` child table (preserving `raw_memories` invariants and migration safety via `schema-migration`) so one memory can hold multiple photos or PDFs (front + back of a warranty/ID card, multi-page paper letters, photo bursts).
- Upgrade `PickPhotoWithLocation` to multi-select and offer *"Group as one memory / Save separately"* on `ACTION_SEND_MULTIPLE` in `ShareReceiverActivity`.
- Unify OCR, full-screen gallery swiping (`FullScreenMediaViewer`), and Ask prompt context across all attachments of a memory.

### 9. Interactive Living Memories: Tappable Checklists, Share-Out & Manual Location Pin (`M`)
Three everyday friction points in the Inspector:
- **Tappable checklists:** `MemoryText` already renders `- [ ]` / `- [x]` Markdown tasks and `FieldIndexCards` shows a `3/7 ITEMS` tile, yet checkboxes are read-only. Make them tappable directly inside `MemoryInspectorSheet`, writing straight to `memory_user_edits` without triggering a heavy LLM pass.
- **Share out of Kist:** `InspectorActionBar` (`app/.../ui/components/InspectorActionBar.kt`) has `edit`, `open ↗`, `+ cal`, `copy`, and `del` — no **`share`** key. Add one to share the memory's note, image, or PDF out via `FileProvider` (`ACTION_SEND`).
- **Manual location pinning:** Space, Type, Date, and Event can all be overridden in `InspectorSpecBlock`, but `InspectorPlace` (`app/.../ui/components/InspectorPlace.kt`) is read-only. Add an overlay table (keeping capture-time `memory_locations` immutable) so users can drop a pin on notes written from home or WhatsApp-stripped photos, or clear a wrong location.

### 10. Batch Operations, Inbox Triage & Share Sheet Finish (`M`)
- **Multi-select batch actions:** Long-press multi-select in `StreamScreen` and `VaultScreen` with `Move Space`, `Delete`, and `Re-index` actions (currently moving 15 memories requires 60+ taps through the Inspector).
- **Inbox Triage flow:** Fast one-card-at-a-time queue for filing `INBOX` captures without repeatedly opening and closing the Inspector.
- **Share Sheet finish (`ShareReceiverActivity`):**
  - Add a 1-tap Space picker row inside `QuickSaveSheet` while context is fresh.
  - When `SavedSlot` flags a duplicate (`SAME FILE` / `SAME RECEIPT`), show a **`DISCARD`** key right there so the user doesn't have to open Kist to delete what they just shared.

### 11. Offline Web-Article Snapshots & FOSS QR/Barcode Decoding (`M`)
- **Local reader snapshot on URL share:** Opt-in, one-shot HTML-to-Markdown fetch when sharing a URL from a browser so recipes, restaurant pages, and articles persist clean title + readable text offline inside the vault (100% FOSS, zero cloud services).
- **FOSS QR/barcode decoding (ZXing):** Run on-device QR/barcode decoding during the fast pass for images and PDFs to deterministically extract boarding passes (IATA BCBP), ticket/booking codes, URLs, Wi-Fi credentials, and EAN/ISBN codes instead of relying solely on OCR of tiny warped text.

### 12. Relative-Date Reminders in User Notes (`S`)
Explicit event, ticket, and due-date local notifications are already shipped (`#76`, `#78`, `ReminderPlanner`).
- Remaining piece: extend `EventDateExtractor` (`core/engine/.../EventDateExtractor.kt`) for **user-typed notes only** (never screenshots, where relative dates are stale) to resolve phrases like *"over 3 dagen bellen"* or *"next Tuesday"* anchored to `captured_date`.

### 13. Bulk Import, Opt-In Screenshot Watch & On-Device Calendar Recap (`M–L`)
- **Bulk import:** Google Keep Takeout, Markdown/Obsidian folders, and plain files, so new users can seed real history quickly.
- **Opt-in screenshot folder watch:** Detect new screenshots and offer one-tap import into Kist.
- **On-device calendar recap:** Optional read-only `CalendarContract` (`READ_CALENDAR` runtime permission, strictly offline across device-synced calendars) to generate a structured previous-day schedule memory (`YYYY-MM-DD`, 24-hour `HH:mm`, titles, locations), manually or via `WorkManager`, without mutating user-written `raw_memories` or adding cloud calendar APIs.

---

## 4. UI, Ergonomics & Visual Consistency

### 14. OP-1 Instrument Ergonomics, Legibility & Settings Restructure (`M–L`)
> **Closed by ADR 0027.** The Index interface replaced K·01: Settings is grouped, labels are larger, rows grow with their text, and the list has a drag handle. The points below are kept as the record of what led there.

Keep the K·01 / OP-1 identity, but remove places where chrome fights usability:
- **Interactive side rail (or reclaim width):** `Op1UnibodySideRail` (`app/.../ui/components/Op1Deck.kt`) plus chassis margins consume ~`32 dp` of horizontal width on every screen for 25 non-interactive ticks. Turn it into a tactile **drag-to-scrub timeline** with haptic detents across months/years, or reclaim that width for content.
- **Split the `ENG` settings drawer:** `LocalEngineSheet` (`app/.../ui/engine/LocalEngineSheet.kt`) has grown into a 13-section single-accordion drawer hiding Theme, App Lock, Places, Reminders, and Backup under the tiny circular `ENG` key. Separate App Settings from Local Engine — or organize into 3 clear top-level tabs (`APP`, `MODELS`, `VAULT`).
- **Typography floor & dynamic slot height:** Raise microscopic labels (`7,8 sp` on `ENG`, `8 sp` on `DataLabel`, `8,5 sp` status/clock/track text across `Op1Deck.kt` and `FieldIndexCards.kt`) and replace fixed `UNIFORM_SLOT_HEIGHT = 80.dp` with `heightIn(min = 80.dp)` so larger Android system font sizes don't clip.
- **Visual consistency & Vault dock:**
  - Unify leftover pre-OP-1 rounded-card components (`ShareReceiverActivity`, `ReindexBanner` in `StreamScreen.kt`, `ConversationBar` in `AskScreen.kt`) with the unibody `1,5 dp` seam grid.
  - Replace the buried `VIEW ▾` dropdown in `VaultScreen.kt` with a direct `LIST | MAP | DATES` switch and trim the triple-stacked bottom dock.

### 15. On This Day Resurfacing & First-Run Empty-Vault Onboarding (`S–M`)
- **On this day / resurfacing:** Surface memories from 1+ years ago on the strip at the top of the Save list and on the quick-capture widget, plus an optional on-device weekly digest.
- **First-run placeholder slots:** When the vault is empty, render lightweight dismissible placeholder rows illustrating Note, Photo, and Receipt silhouettes, quick-capture tips, and sample Ask prompts. Auto-dismiss on first real capture or manual dismiss (never written to `raw_memories` or indexed).

---

## 5. Reliability, Privacy, Performance & Portability

### 16. Scheduled Automatic Local Backups (`M`)
`VaultBackupManager` (`core/data/.../VaultBackupManager.kt`) supports consistent `VACUUM INTO` snapshots and atomic authenticated restore, but both encrypted `.kistbackup` and plain Markdown exports (ADR 0024) are manual only.
- Let the user pick a persistent SAF folder once (usable with Syncthing, Nextcloud, or an SD card — keeping zero cloud SDKs in Kist).
- Run a periodic charging + idle `WorkManager` job keeping the last `N` rolling encrypted backups (plus an optional incremental Markdown mirror).
- Display the age of the last backup in Settings (the Backup and export row already shows the last backup day).

### 17. Fix Refresh-Loop Scaling & `NEXT` Ticker Blind Spot (`S–M`)
Two concrete scaling bugs visible today:
- **`NEXT` ticker blind spot:** `streamTicker` (`app/.../ui/KistApp.kt`) only scans `state.streamMemories` (the first `60` loaded rows, `StreamPaging.PAGE_SIZE = 60`), so a concert ticket saved 70 memories ago for tomorrow silently vanishes from the header ticker. Query the next upcoming event directly from SQLite.
- **Expensive 300 ms refresh bursts:** During enrichment bursts (`CHANGE_REFRESH_GAP_MS = 300L`), `KistAppState.refresh()` (`app/.../ui/KistAppState.kt`) invokes `KistRepository.getVaultStats()` (6 SQL queries including full-table `NOT EXISTS` vector checks and `LIKE '%paddleocr%'`) and `VaultState.loadDates()` (`limit = null`, loading every memory in the vault).
  - Compute heavy stats lazily when Local Engine opens (or on a slower cadence / cached invalidation).
  - Add a small indexed `memory_events` projection table maintained on write/re-index so `DATES` and `NEXT` stay fast at `20 000` memories.

### 18. Locked Space (`M`)
- Optional per-Space biometric lock hiding sensitive memories from Stream, Vault, Map, Dates, and Ask until unlocked.

### 19. Local Diagnostics Log & On-Device Phone Shakedown (`S–M`)
- **Local diagnostics log:** Roughly 150 catch sites drop exception details silently. Keep a small on-device ring-buffer log exportable from Local Engine so bugs can be diagnosed from the phone without ADB.
- **Phone shakedown pass:** Systematic screen-by-screen pass on the Pixel 7 Pro (capture, Share Sheet, OCR/VLM queue, Vault filters/map/dates, Ask, reminders, backup/restore) to log and fix real-device bugs and ergonomics paper cuts.

### 20. Read-Only Desktop `.kistbackup` Viewer & Future Experiments (`L` / Research)
- **Read-only desktop viewer:** Open `.kistbackup` archives on Linux/macOS/Windows; low effort because `core/model` and `core/engine` are pure JVM with zero Android SDK imports.
- **Embedding model watch — `Harrier-OSS-v1-0.6B`:** Microsoft's MIT-licensed multilingual text embedder (~100 languages, `626 MB` `.tflite`, ~`512` tokens, needs a query instruction prefix and the plain LiteRT interpreter). Scores roughly 13% higher than EmbeddingGemma on text retrieval, but is text-only — it cannot match photos (ADR 0016 adopted EmbeddingGemma 2 for unified text + photo search). Revisit only if future requirements justify dual embedders or dropping photo search.
