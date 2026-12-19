# ADR 0022 — User Date Overlay & Suggested Dates

- **Date:** 2026-12-19
- **Status:** Accepted
- **Refines:** [ADR 0002](0002-immutable-raw-vs-derived-storage.md), [ADR 0008](0008-user-edit-overlay-and-deletion.md)

## Context

Backfilling old paperwork (a receipt for bathroom tiles from over a year ago, shared as a PDF today) puts the memory on
the day it was saved. The user needs to move it to the day it belongs to, and the text usually names that day already.
Numeric dates are ambiguous: on a Dutch invoice `02-01-2026` is 2 January, on a US one 1 February.

## Decision

1. **Overlay, not a rewrite.** A user-only table `memory_user_dates (memory_id, captured_date, captured_time, set_at_iso)`
   (schema v12) holds the picked day. `raw_memories.captured_date` keeps the day it was saved. When reading a record the
   picked day becomes `RawMemory.capturedDate` (so Stream, Vault, Ask, the header and backups all follow it) and the saved
   day moves to `RawMemory.originalDate`. Picking the saved day again, or RESET, deletes the row. Re-index never writes it.
2. **Time of day is kept.** Only the day moves; the saved `captured_time` is copied.
3. **Order.** Stream / Vault sort by `COALESCE(ud.captured_date, r.captured_date)`, then time, then id;
   `streamPositionOf` counts with the same order. A limited Stream window first picks its ids in a narrow subquery so
   the sorter never carries OCR text.
4. **Suggestions (`DateSuggester`, pure Kotlin).** Ranked: dates on labelled lines (factuurdatum, datum, besteldatum,
   invoice date, ...), a date in the file name, other dates in the note/OCR/PDF text, "pay before" style dates
   (vervaldatum, due date, geldig tot), the PDF's own `CreationDate` (`PdfDates`, read from the vault copy), and the
   file's last-modified date reported by the sharing app (new capture-time column `raw_memories.media_modified_iso`,
   written once like `media_name`). Only past days are offered.
5. **Day-first by default, consistent per document.** Numeric dates are read day-first. If a document holds a date that
   can only be month-first (`01/25/2026`) and none that can only be day-first, its unclear dates are read month-first.
   A date that reads both ways is shown with the month spelled out (`02 JAN 2026`) and its swapped reading as a second
   key, so the user sees and picks the reading.
6. **Receipts.** Receipt facts that fell back to the saved day are rebuilt for the new day; an AI caption is kept.

## Consequences

- No model is involved; the picker works offline and instantly.
- Memories saved before v12 have no file date; their PDFs still give a creation date.
- PDF metadata inside compressed object streams is not found; text dates cover those files.
