-- Kist database schema at DATABASE_VERSION 4, copied verbatim from KistDatabaseHelper.onCreate at
-- commit 7bb1985 (the last v4 release). Used to check that old backups still restore and upgrade.
-- Statements are separated by lines holding only ';'.
CREATE TABLE spaces (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    code TEXT NOT NULL UNIQUE,
    name TEXT NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    color_hex INTEGER NOT NULL,
    created_at_iso TEXT NOT NULL
)
;
CREATE TABLE raw_memories (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    kind TEXT NOT NULL,
    raw_text TEXT NOT NULL,
    media_rel_path TEXT,
    captured_at_iso TEXT NOT NULL,
    captured_date TEXT NOT NULL,
    captured_time TEXT NOT NULL,
    exif_location TEXT,
    media_name TEXT
)
;
CREATE TABLE IF NOT EXISTS memory_user_edits (
    memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
    edited_text TEXT NOT NULL,
    edited_at_iso TEXT NOT NULL
)
;
CREATE TABLE IF NOT EXISTS memory_user_types (
    memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
    media_type TEXT NOT NULL,
    set_at_iso TEXT NOT NULL
)
;
CREATE TABLE derived_enrichments (
    memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
    space_id INTEGER NOT NULL REFERENCES spaces(id),
    space_user_locked INTEGER NOT NULL DEFAULT 0,
    ocr_text TEXT,
    summary TEXT,
    structured_facts TEXT,
    tags_json TEXT NOT NULL,
    pipeline_version INTEGER NOT NULL,
    model_id TEXT NOT NULL,
    status TEXT NOT NULL,
    updated_at_iso TEXT NOT NULL,
    media_type TEXT,
    media_sha256 TEXT,
    event_dates TEXT
)
;
CREATE TABLE memory_vectors (
    memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
    dimensions INTEGER NOT NULL,
    model_id TEXT NOT NULL,
    vector_blob BLOB NOT NULL
)
;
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
)
;
CREATE TABLE chat_space_scopes (
    chat_id TEXT NOT NULL,
    space_id INTEGER NOT NULL REFERENCES spaces(id) ON DELETE CASCADE,
    PRIMARY KEY (chat_id, space_id)
)
;
