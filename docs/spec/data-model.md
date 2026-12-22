# Data Model & SQLite Schema (`kist.db` · v17)

Implemented in `core/data/.../KistDatabaseHelper.kt`.

## Tables

```sql
CREATE TABLE spaces (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    code TEXT NOT NULL UNIQUE,      -- e.g. 'INBOX' or user-created space code
    name TEXT NOT NULL,             -- e.g. 'Home & Gear'
    description TEXT NOT NULL DEFAULT '', -- optional routing description for local models
    color_hex INTEGER NOT NULL,     -- e.g. 0xFFE84C1E
    created_at_iso TEXT NOT NULL
);

CREATE TABLE raw_memories (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    kind TEXT NOT NULL,             -- 'FACT' | 'IMAGE' | 'FILE'; legacy explicit captures: 'PHOTO' | 'RECEIPT'
    raw_text TEXT NOT NULL,         -- untouched user note/caption
    media_rel_path TEXT,            -- first file as captured; since v17 memory_files says which files there are
    captured_at_iso TEXT NOT NULL,  -- 'YYYY-MM-DDTHH:mm:ss'
    captured_date TEXT NOT NULL,    -- 'YYYY-MM-DD'
    captured_time TEXT NOT NULL,    -- 'HH:mm'
    exif_location TEXT,             -- e.g. 'NAPOLI, IT' or '40,8498° N, 14,2633° E'
    media_name TEXT,                -- v4: original attachment file name, e.g. 'factuur-2026-1234.pdf'
    media_modified_iso TEXT         -- v12: last-modified time the sharing app reported for the file, if any
);

-- v17 (ADR 0030): every photo and file of a memory, the first one included; capture data
CREATE TABLE memory_files (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    memory_id INTEGER NOT NULL REFERENCES raw_memories(id) ON DELETE CASCADE,
    position INTEGER NOT NULL,      -- order the user sees; the first file decides the memory's type
    kind TEXT NOT NULL,             -- 'IMAGE' | 'FILE'
    media_rel_path TEXT NOT NULL,   -- relative path inside filesDir/media/
    media_name TEXT,
    media_modified_iso TEXT,
    taken_at_iso TEXT,              -- the photo's own EXIF time; NULL for files from before v17
    latitude REAL,                  -- the photo's own coordinates
    longitude REAL,
    added_at_iso TEXT NOT NULL
);
CREATE INDEX idx_files_memory ON memory_files(memory_id, position);

-- v17: what was read from each file; derived and rebuildable
CREATE TABLE memory_file_readings (
    file_id INTEGER PRIMARY KEY REFERENCES memory_files(id) ON DELETE CASCADE,
    ocr_text TEXT,
    caption TEXT,                   -- the local AI's description of this photo
    media_type TEXT,
    media_sha256 TEXT,
    ocr_model_id TEXT,
    is_complete INTEGER NOT NULL DEFAULT 0, -- 1 once really read, even without text; 0 is read on the next first pass
    pipeline_version INTEGER NOT NULL,
    updated_at_iso TEXT NOT NULL
);
CREATE INDEX idx_readings_sha ON memory_file_readings(media_sha256);

-- v3: user-authored text overlay; written only by explicit user edits, never by enrichment/re-index
CREATE TABLE memory_user_edits (
    memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
    edited_text TEXT NOT NULL,      -- current user text; raw_memories.raw_text keeps the original
    edited_at_iso TEXT NOT NULL
);

-- v4: user-picked media type overriding detection; written only from the Inspector, never by enrichment/re-index
CREATE TABLE memory_user_types (
    memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
    media_type TEXT NOT NULL,       -- 'PHOTO' | 'SCREENSHOT' | 'RECEIPT' | 'TICKET' | 'RECIPE' | 'DOCUMENT' (files: RECEIPT | TICKET | RECIPE | DOCUMENT; notes: RECIPE | 'NOTE' = keep plain)
    set_at_iso TEXT NOT NULL
);

-- v12 (ADR 0022): day the user moved a memory to; written only from the Inspector, never by enrichment/re-index
CREATE TABLE memory_user_dates (
    memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
    captured_date TEXT NOT NULL,    -- 'YYYY-MM-DD'; raw_memories.captured_date keeps the day it was saved
    captured_time TEXT NOT NULL,    -- copied from raw_memories.captured_time
    set_at_iso TEXT NOT NULL
);

-- v14 (ADR 0023): the user's fix of a memory's event, written only from the Inspector EVENT row, never by
-- enrichment/re-index. No row = the date is read from the text (EventResolver.detect).
CREATE TABLE memory_user_events (
    memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
    status TEXT NOT NULL,           -- 'NONE' = not an event | 'EVENT' = the user set the date
    event_token TEXT,               -- 'YYYY-MM-DD' or 'YYYY-MM-DDTHH:mm' when status = 'EVENT'
    set_at_iso TEXT NOT NULL
);

-- v16 (ADR 0028): two memories the user linked, stored once with the lower id first; never touched by
-- enrichment/re-index
CREATE TABLE memory_links (
    low_id INTEGER NOT NULL REFERENCES raw_memories(id) ON DELETE CASCADE,
    high_id INTEGER NOT NULL REFERENCES raw_memories(id) ON DELETE CASCADE,
    status TEXT NOT NULL,           -- 'LINKED' | 'DISMISSED' = the user took the pair apart
    set_at_iso TEXT NOT NULL,
    PRIMARY KEY (low_id, high_id),
    CHECK (low_id < high_id)
);
CREATE INDEX idx_links_high ON memory_links(high_id);

-- v6 (ADR 0013): coordinates recorded at capture, written once like raw_memories. EXIF GPS from the file,
-- or the phone's own location for in-app notes / camera shots (opt-in). An existing row is never replaced.
CREATE TABLE memory_locations (
    memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
    latitude REAL NOT NULL,
    longitude REAL NOT NULL,
    accuracy_m REAL,                -- device fixes only
    source TEXT NOT NULL,           -- 'EXIF' | 'DEVICE'
    recorded_at_iso TEXT NOT NULL
);

-- v6: user-named zones (Home, Work, custom) with a radius; written only from Local Engine > Places
CREATE TABLE known_places (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    latitude REAL NOT NULL,
    longitude REAL NOT NULL,
    radius_m INTEGER NOT NULL,      -- 50..2000
    created_at_iso TEXT NOT NULL
);

-- v6: derived, rebuildable place labels
CREATE TABLE memory_places (
    memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
    known_place_id INTEGER REFERENCES known_places(id) ON DELETE SET NULL,
    offline_label TEXT,             -- bundled GeoNames town, e.g. 'Gent, BE'
    geocoder_label TEXT,            -- opt-in Android Geocoder, e.g. 'Korenmarkt, Gent, BE'
    geocoded_at_iso TEXT,           -- set once asked (also when nothing was found), so it is never asked twice
    pipeline_version INTEGER NOT NULL,
    resolved_at_iso TEXT NOT NULL
);

CREATE TABLE derived_enrichments (
    memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
    space_id INTEGER NOT NULL REFERENCES spaces(id),
    space_user_locked INTEGER NOT NULL DEFAULT 0, -- 1 when manually assigned by user
    ocr_text TEXT,                  -- text read from media: image OCR, PDF text layer / page OCR, or .txt/.md content
    summary TEXT,
    structured_facts TEXT,          -- v9: receipts only (ReceiptFactExtractor: store · total · date · serials); NULL otherwise
    tags_json TEXT NOT NULL,        -- JSON array e.g. '["#screenshot"]'
    pipeline_version INTEGER NOT NULL,
    model_id TEXT NOT NULL,
    status TEXT NOT NULL,           -- 'PENDING' | 'INDEXED' | 'OCR_INDEXED' | 'LLM_INDEXED' | 'FAILED'
    updated_at_iso TEXT NOT NULL,
    media_type TEXT,                -- v4: 'PHOTO' | 'SCREENSHOT' | 'RECEIPT' | 'TICKET' | 'RECIPE' | 'DOCUMENT'; NULL for plain notes / not yet detected
    media_sha256 TEXT,              -- v4: SHA-256 of the vault media file, for exact-duplicate hints
    event_dates TEXT                -- v4: JSON array of dates found in the text, e.g. '["2027-01-09T10:30","2027-01-01"]'
);

-- v13: last failed enrichment step per memory; derived, deleted when that step succeeds
CREATE TABLE enrichment_failures (
    memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
    stage TEXT NOT NULL,            -- 'INDEX' (OCR / file text, type, facts, dates, vectors) | 'AI' (local LLM pass)
    reason TEXT NOT NULL,           -- short, e.g. 'IOException: cannot decode image' or 'AI gave no usable text'
    failed_at_iso TEXT NOT NULL
);

-- v8 (ADR 0016): one row per memory, embedding model and kind, so models never overwrite each other
CREATE TABLE memory_vectors (
    memory_id INTEGER NOT NULL REFERENCES raw_memories(id) ON DELETE CASCADE,
    model_id TEXT NOT NULL,
    kind TEXT NOT NULL DEFAULT 'TEXT', -- TEXT (the memory's words) or IMAGE (the photo's pixels)
    file_id INTEGER NOT NULL DEFAULT 0, -- v17: the photo of an IMAGE vector; 0 for TEXT
    dimensions INTEGER NOT NULL,    -- 768 for EmbeddingGemma 2, 256 for the keyword-hash fallback
    vector_blob BLOB NOT NULL,      -- v11 (ADR 0020): compact symmetric int8 ('K','Q',1 + float32 scale + d bytes; legacy float32 readable)
    PRIMARY KEY (memory_id, model_id, kind, file_id)
);
CREATE INDEX idx_vectors_model_kind ON memory_vectors(model_id, kind);

-- v7: docid = memory_id, so one memory's row is updated or deleted by docid lookup instead of a full scan
CREATE VIRTUAL TABLE memory_fts USING fts4(
    memory_id,
    raw_text,
    ocr_text,
    summary,
    structured_facts,
    tags,
    exif_location,                  -- v6: searchable place name (PlaceLabels.searchable); empty inside known places
    notindexed=memory_id,
    tokenize=unicode61
);

-- v7: Stream / Vault order and enrichment-queue lookups
CREATE INDEX idx_raw_memories_captured ON raw_memories(captured_date DESC, captured_time DESC, id DESC);
CREATE INDEX idx_derived_status ON derived_enrichments(status);
CREATE INDEX idx_derived_space ON derived_enrichments(space_id);
CREATE INDEX idx_derived_sha ON derived_enrichments(media_sha256);   -- v10: same-file duplicate check
CREATE INDEX idx_places_known ON memory_places(known_place_id);    -- v10: Vault known-place filter

-- Reserved (currently unused) per-chat space permissions table
CREATE TABLE chat_space_scopes (
    chat_id TEXT NOT NULL,
    space_id INTEGER NOT NULL REFERENCES spaces(id) ON DELETE CASCADE,
    PRIMARY KEY (chat_id, space_id)
);
```

## Storage Invariants

1. `raw_memories` rows and `filesDir/media/*` files are immutable during background enrichment or re-indexing.
2. Re-indexing clears/updates `derived_enrichments`, `memory_vectors`, and `memory_fts`, then re-runs `EmbeddingEngine` / `OcrEngine` / `LlmEngine` over `raw_memories`.
3. `memory_fts` rows are keyed `docid = memory_id` (v7). Word search scores every match with `FtsRanker` (BM25-style, from `matchinfo(memory_fts, 'pcnx')`) and keeps the best, since FTS4 has no ranking of its own. `memory_fts` is synchronized transactionally whenever a raw memory, user edit, or derived enrichment is inserted or updated.
4. **User edits** go to `memory_user_edits`, never into `raw_memories`. Derived rows, vectors and `memory_fts.raw_text` are built from the effective text (`edited_text`, else `raw_text`). Saving the original text again (or blank text) deletes the edit row, reverting to the capture. See [ADR 0008](../decisions/0008-user-edit-overlay-and-deletion.md).
5. **Deleting a memory** is the only path that removes a `raw_memories` row: it is user-initiated, cascades to `memory_user_edits`, `derived_enrichments` and `memory_vectors`, removes the `memory_fts` row, then deletes the `filesDir/media/` copy of every file. IDs are `AUTOINCREMENT`, so `MEM·XXX` codes are never reused.
6. **Media types are derived, never captured** (ADR 0009). New images are stored as `kind = 'IMAGE'` and small PDF / text / Markdown files as `kind = 'FILE'` (copied to `filesDir/media/` with their extension). Enrichment detects `media_type` from EXIF, file format, dimensions and the read text (`MediaTypeDetector`) and rewrites it on every re-index; files are `TICKET`, `RECEIPT`, `RECIPE`, or `DOCUMENT`, and notes are plain (`NULL`) or `RECIPE`. The effective type is `MediaType.effective(raw, media_type)` (the user's overlay pick, else `MediaType.resolve(kind, media_type)`): legacy `RECEIPT` rows stay receipts, legacy `PHOTO` rows are re-detected like `IMAGE`.
7. **Type corrections** live in `memory_user_types` and win over detection (`MemoryRecord.mediaType`). Choosing **AUTO** in the Inspector deletes the row. Like text edits, they survive **Re-index vault** (ADR 0010).
8. **Duplicates are hints only.** `media_sha256` (same file) and `ReceiptIdentity` (same date, total, and compatible store) feed the Inspector and the Share sheet; Kist never merges or deletes anything by itself. Sums (Ask's spending answer, the Receipts total in Find) do count a purchase once: `ReceiptIdentity.distinctPurchases` folds the same file, and receipts that match unless both print a different time.
9. **Editing a Space** changes `name`, `description` and `color_hex` only; `code` (and its `#tag`) is stable. **Deleting a Space** (never `INBOX`) moves its memories to Inbox with `space_user_locked = 0` and the Space tag removed (other tags kept), then deletes the row; `chat_space_scopes` cascade.
10. **Location** (ADR 0013): `memory_locations` is capture data and never rewritten. `memory_places` is derived and rebuilt by `KistRepository.resolvePlaces` (known place + offline town) and the opt-in `GeocodeWorker` (street names; only coordinates are sent). Inside a known place the place text is left out of the FTS row, the vector and model prompts. Migration to v6 parses the legacy `exif_location` text into `memory_locations`. Backups include all three tables like any other memory data.
11. `memory_fts.memory_id` holds an integer in a column without type affinity, so deletes must bind it as a number (`deleteFtsRows`); a text-bound delete never matched.
12. **Vectors per model** (ADR 0016, v8): search only reads the selected model's vectors; another model's rows stay until the memory is deleted. **Update search vectors** (`KistRepository.updateSearchVectors`) embeds what the selected model is missing from stored text and media without OCR or the LLM. A model that reads images (EmbeddingGemma 2) adds an `IMAGE` row per photo, fused into search as its own ranked list.
13. **Facts are receipt-only** (v9): `structured_facts` holds what `ReceiptFactExtractor` parsed from a receipt's OCR (store, total, date, serials). Other memories leave it `NULL` (the v9 upgrade cleared the old note/OCR excerpts there and in `memory_fts`); Ask names those sources by their own text, summary or OCR.
14. **Compact int8 search vectors** (v11, ADR 0020): `memory_vectors.vector_blob` stores a 7-byte header (`'K'`, `'Q'`, `0x01`, little-endian float32 per-vector `scale`) plus `dimensions` signed int8 bytes (`775 B` for 768 dims, `~4×` smaller on disk and in `.kistbackup`). Upgrade from v10 compacts legacy float32 rows (`dimensions * 4` bytes) in-place in 256-row batches without re-embedding or touching `raw_memories`, and `VectorCodec` continues to read legacy float32 BLOBs transparently. In RAM, `KistRepository` caches each `(model_id, kind, dimensions)` slice in a flat contiguous `FlatInt8VectorSet` (`~780 B` per 768-dim vector).
15. **Moved dates** (ADR 0022, v12) live in `memory_user_dates`. Records read the picked day as `captured_date` (original in `RawMemory.originalDate`); Stream / Vault order and `streamPositionOf` use `COALESCE(ud.captured_date, r.captured_date)`. RESET, or picking the saved day, deletes the row.
16. **Failures are recorded, not swallowed** (v13). An exception during a memory's read, or an AI pass that fails or returns nothing usable, writes one `enrichment_failures` row (an `INDEX` failure outranks a later `AI` one) and the batch moves on to the next memory. A memory whose very first read fails goes from `PENDING` to `FAILED`, so it no longer shows READING… or keeps the worker retrying; an already indexed memory keeps what it had. The row is deleted when that step next succeeds: the Inspector's **RE-INDEX** key (`KistRepository.reindexMemory`, one memory, AI pass inline), Local Engine's **retry failed** (`retryFailedMemories`) or **Re-index vault**. Automatic passes do not retry `FAILED` reads; the AI backlog still retries `AI` failures as before.
17. **Event fixes** (ADR 0023, v14) live in `memory_user_events`. `EventResolver.resolve` applies them (NONE hides the memory from DATES, the reminder and the calendar tile; EVENT wins over the detected date and is marked `isSetByUser`); Ask's prompt lists the set date first. RESET / UNDO deletes the row.
18. **Placeholders are not searchable** (v15). A photo or file without a note stores `raw_text` such as `Captured image`; `memory_fts.raw_text` and the text vector leave that out and keep the file name. The v15 upgrade rewrites those full-text rows only; existing vectors follow when a memory is next re-indexed.
19. **Links** (ADR 0028, v16) live in `memory_links`, one row per pair. `KistRepository.linkedMemories` reads them from either side; unlinking sets the row to `DISMISSED` instead of deleting it, and so does turning down a suggested link. Suggestions themselves (`LinkSuggester`) are never stored.
20. **A failed read never replaces a good one.** An OCR engine that is loaded but fails throws `OcrFailedException`; the stored `ocr_text` stays and an `INDEX` failure is recorded. Every vector is stored under the model that made it (`TaggedVector`), so a fallback vector is never taken for one of EmbeddingGemma, and rows of the wrong width count as stale.
21. **Several files per memory** (ADR 0030, v17). `memory_files` is the only list of a memory's files; records take `mediaRelPath` and `mediaName` from the first. Code that inserts a `raw_memories` row with media itself must insert its `memory_files` row too. Each file's reading is stored as soon as it is done, so an interrupted first read or AI pass goes on where it was. The user edits the list with `KistRepository.editMemoryFiles`: it sets the memory back to `PENDING`, so only new files are read. `splitMemory` and `joinMemories` move files between memories with their readings and image vectors; both leave the memories `PENDING`. `raw_memories.kind` stays as captured; what a memory *is* follows its first file (`MemoryFile.kindOf`), so SQL that narrows by kind must look at `memory_files` too. `derived_enrichments.ocr_text` is the merged text of all files; photo descriptions are indexed in `memory_fts.summary` and the text vector.
