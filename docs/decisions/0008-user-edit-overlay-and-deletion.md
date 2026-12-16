# ADR 0008 — User Edit Overlay & User-Initiated Deletion

- **Date:** 2026-12-16
- **Status:** Accepted
- **Refines:** [ADR 0002](0002-immutable-raw-vs-derived-storage.md)

## Context

Roadmap 3.1 lets users fix typos in a memory, delete memories, and edit or delete Spaces. ADR 0002 makes `raw_memories` immutable so model output can never corrupt ground truth. Two questions follow: where does a user's corrected text live, and when may a raw row be removed?

## Decision

1. **Edits are an overlay, not a rewrite.** A new user-owned table `memory_user_edits (memory_id, edited_text, edited_at_iso)` (schema v3) holds the current user text. `raw_memories.raw_text` keeps the original capture. `RawMemory.text` (`editedText ?: rawText`) is what the UI, FTS, embeddings, LLM enrichment and grounded prompts read.
2. **The overlay is user-only.** Enrichment and **Re-index vault** read `memory_user_edits` but never write it, so it is neither raw nor derived and survives every rebuild. Saving the original text again deletes the overlay row (revert).
3. **After an edit**, the memory's derived rows are rebuilt from the new text (stored OCR is reused; the LLM pass runs again if a model is installed).
4. **Deletion is the only raw removal, and only on explicit user action** behind a confirmation. It cascades through all derived tables, removes the FTS row and the vault media copy.
5. **Space deletion never deletes memories.** Affected memories move to Inbox, are unlocked for future routing, and keep their non-Space tags. The Inbox cannot be deleted. Space `code` is immutable so `#tags` and routing stay stable across renames.

## Consequences

- The Inspector can show "original capture" vs. "user edit" side by side, and an edit is always reversible.
- Export/backup (4.2) must include `memory_user_edits` alongside `raw_memories`.
- If no LLM model is installed, an edit rebuilds only the deterministic derived layer (same behavior as **Re-index vault**), so a previous AI caption/summary is replaced by the deterministic summary.
