# ADR 0002 — Immutable Raw Storage vs. Re-indexable Derived Layer

- **Date:** 2026-12-16
- **Status:** Accepted (refined by [ADR 0008](0008-user-edit-overlay-and-deletion.md), [ADR 0013](0013-location-and-known-places.md), and [ADR 0016](0016-embeddinggemma-2-experimental-photo-search.md))

## Context

Small on-device models (2B–4B) improve rapidly every few months. If OCR text, AI summaries, tags, or space classifications are merged directly into the user's original notes, model errors corrupt ground truth and upgrading models becomes painful. Additionally, Kist must support future multi-space routing and clean one-way backup export (such as Proton Drive) without complex migrations.

## Decision

Split persistence cleanly inside a single SQLite database (`kist.db`) plus an app-private `filesDir/media/` folder:

1. **Immutable Raw Layer (`raw_memories` + `media/`):** Stores exact user text, relative media path, capture ISO timestamp (`YYYY-MM-DD HH:mm`), and EXIF location. Automated enrichment never mutates `raw_memories`.
2. **Re-indexable Derived Layer (`derived_enrichments`, `memory_vectors`, `memory_fts`):** Stores OCR verbatim output, concise AI summary, extracted structured facts, JSON tags, Space assignment, `pipeline_version`, `model_id`, and `256`-dim little-endian float vector BLOBs.
3. **Day-1 Spaces Schema:** Include `spaces` and `chat_space_scopes` in schema v1 even while manual/simple Space tagging is used, avoiding painful future migrations.
4. **No Heavy Vector DB or Bundled Native SQLite Dependency:** For a personal archive (`< 50 000` short memories), exact SIMD/loop cosine similarity in Kotlin over `256`-dim BLOBs runs in a few milliseconds alongside Android's built-in SQLite **FTS4** (`USING fts4(..., tokenize=unicode61)`). AOSP omits `FTS5` from standard `SQLiteOpenHelper` even on Android 14–16 (Pixel 8 Pro), so built-in `FTS4` avoids adding `sqlite-bundled` or `sqlite-vec` native AAR bloat while `memory_fts` remains a derived index that can be upgraded later without touching `raw_memories`.

## Consequences

- Tapping **Re-index vault** safely wipes/recomputes derived rows and vectors using newer local models without touching raw memories or photos.
- All persistent user state lives in one SQLite file + one `media/` folder, making future one-way encrypted export trivial.
