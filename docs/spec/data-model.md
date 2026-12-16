# Data Model & SQLite Schema (`kist.db` · v3)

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
    kind TEXT NOT NULL,             -- 'FACT' | 'PHOTO' | 'RECEIPT'
    raw_text TEXT NOT NULL,         -- untouched user note/caption
    media_rel_path TEXT,            -- relative path inside filesDir/media/
    captured_at_iso TEXT NOT NULL,  -- 'YYYY-MM-DDTHH:mm:ss'
    captured_date TEXT NOT NULL,    -- 'YYYY-MM-DD'
    captured_time TEXT NOT NULL,    -- 'HH:mm'
    exif_location TEXT              -- e.g. 'NAPOLI, IT' or '40,8498° N, 14,2633° E'
);

-- v3: user-authored text overlay; written only by explicit user edits, never by enrichment/re-index
CREATE TABLE memory_user_edits (
    memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
    edited_text TEXT NOT NULL,      -- current user text; raw_memories.raw_text keeps the original
    edited_at_iso TEXT NOT NULL
);

CREATE TABLE derived_enrichments (
    memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
    space_id INTEGER NOT NULL REFERENCES spaces(id),
    space_user_locked INTEGER NOT NULL DEFAULT 0, -- 1 when manually assigned by user
    ocr_text TEXT,
    summary TEXT,
    structured_facts TEXT,
    tags_json TEXT NOT NULL,        -- JSON array e.g. '["#receipt"]'
    pipeline_version INTEGER NOT NULL,
    model_id TEXT NOT NULL,
    status TEXT NOT NULL,           -- 'PENDING' | 'INDEXED' | 'OCR_INDEXED' | 'LLM_INDEXED' | 'FAILED'
    updated_at_iso TEXT NOT NULL
);

CREATE TABLE memory_vectors (
    memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
    dimensions INTEGER NOT NULL,    -- default 256 (Matryoshka truncated)
    model_id TEXT NOT NULL,
    vector_blob BLOB NOT NULL       -- little-endian IEEE 754 float32 array
);

CREATE VIRTUAL TABLE memory_fts USING fts4(
    memory_id,
    raw_text,
    ocr_text,
    summary,
    structured_facts,
    tags,
    exif_location,
    notindexed=memory_id,
    tokenize=unicode61
);

-- Future-ready per-chat space permissions (used when multi-chat scoping lands)
CREATE TABLE chat_space_scopes (
    chat_id TEXT NOT NULL,
    space_id INTEGER NOT NULL REFERENCES spaces(id) ON DELETE CASCADE,
    PRIMARY KEY (chat_id, space_id)
);
```

## Storage Invariants

1. `raw_memories` rows and `filesDir/media/*` files are immutable during background enrichment or re-indexing.
2. Re-indexing clears/updates `derived_enrichments`, `memory_vectors`, and `memory_fts`, then re-runs `EmbeddingEngine` / `OcrEngine` / `LlmEngine` over `raw_memories`.
3. `memory_fts` is synchronized transactionally whenever a raw memory, user edit, or derived enrichment is inserted or updated.
4. **User edits** go to `memory_user_edits`, never into `raw_memories`. Derived rows, vectors and `memory_fts.raw_text` are built from the effective text (`edited_text`, else `raw_text`). Saving the original text again (or blank text) deletes the edit row, reverting to the capture. See [ADR 0008](../decisions/0008-user-edit-overlay-and-deletion.md).
5. **Deleting a memory** is the only path that removes a `raw_memories` row: it is user-initiated, cascades to `memory_user_edits`, `derived_enrichments` and `memory_vectors`, removes the `memory_fts` row, then deletes the `filesDir/media/` copy. IDs are `AUTOINCREMENT`, so `MEM·XXX` codes are never reused.
6. **Editing a Space** changes `name`, `description` and `color_hex` only; `code` (and its `#tag`) is stable. **Deleting a Space** (never `INBOX`) moves its memories to Inbox with `space_user_locked = 0` and the Space tag removed (other tags kept), then deletes the row; `chat_space_scopes` cascade.
