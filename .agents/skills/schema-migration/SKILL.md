---
name: schema-migration
description: >-
  Safely evolve Kist's SQLite schema in KistDatabaseHelper while keeping raw_memories immutable and derived indexes rebuildable.
---

# Safe SQLite Schema Migration

Use this runbook whenever modifying tables, columns, or FTS indexes in `core/data/.../KistDatabaseHelper.kt`.

## Steps

1. Increment `DATABASE_VERSION` in `KistDatabaseHelper`.
2. Update `docs/spec/data-model.md` to reflect the new DDL cleanly.
3. Implement incremental `ALTER TABLE` / `CREATE TABLE IF NOT EXISTS` statements inside `onUpgrade(...)` wrapped in an explicit transaction (`beginTransaction()` / `setTransactionSuccessful()` / `endTransaction()`).
4. **Never drop or overwrite `raw_memories` or user media files.**
5. If derived columns or `memory_fts` tokenization changed, bump `PIPELINE_VERSION` so users can rebuild derived enrichments cleanly via **Re-index vault**.
6. Verify with `:core:model:test :core:engine:test :app:assembleDebug` using JDK 21.
