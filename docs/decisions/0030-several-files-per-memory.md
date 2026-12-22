# ADR 0030: Several Photos and Files in One Memory

- **Date:** 2026-12-22
- **Status:** Accepted
- **Refines:** [ADR 0002](0002-immutable-raw-vs-derived-storage.md), [ADR 0016](0016-embeddinggemma-2-experimental-photo-search.md), [ADR 0024](0024-plain-markdown-export.md), [ADR 0025](0025-single-pass-vlm-and-batched-ocr.md)

## Context

A memory held one photo or file. Five photos of one evening, or the front and back of a warranty card, became separate
memories. `raw_memories` has one `media_rel_path`, and OCR text, caption, type, hash and image vector all belonged to
the memory instead of to the file.

## Decision

1. **`memory_files` (schema v17) has one row per photo or file, the first one included.** It holds the vault path,
   name, file date, the photo's own EXIF time and coordinates. It is capture data, and the only place that says which
   files a memory has. The media columns in `raw_memories` stay as captured and are no longer read for memories with
   files. The upgrade copies each existing file into a row.
2. **`memory_file_readings` is derived, per file:** OCR text, the AI's description, detected type, hash, and whether the
   file was really read. The merged text still goes to `derived_enrichments.ocr_text`, the full-text index and the
   text vector, so search, dates and Ask keep working on the memory as a whole.
3. **`memory_vectors` gets `file_id`.** Every photo has its own `IMAGE` vector. A memory scores with its best photo and
   appears once. Text vectors use `file_id = 0`.
4. **At most 20 files per memory.** Their merged text is capped at 80.000 characters, shared equally, so a row always
   fits in one query window.
5. **The first file decides the kind and type.** The user can still pick another type. The day is the earliest EXIF time
   in the group, otherwise now. The place is the first one a photo knows, and each photo keeps its own coordinates.
6. **Reading is resumable.** Each file's reading is stored when it is done. A first read that was interrupted skips the
   finished files; **Read again** and **Re-index vault** read all of them. One unreadable file is reported and does not
   cost the others their text.
7. **The AI describes photos one at a time, then writes one summary.** The vision engine takes one image per request.
   Each description is stored when it is done. An edit of the note therefore needs only the text pass. A memory with one
   photo keeps the single pass of ADR 0025.
8. **Receipts in one memory add up.** Every file read as a receipt counts, and a second copy of the same purchase does
   not. Duplicates between memories compare every file.
9. **Backup, export, share and delete handle every file.** In the Markdown export the files are numbered (`_1`, `_2`)
   and all shown in the note.
10. **Sharing 2 to 20 files saves one memory at once.** The share sheet then offers **One memory** and **N separate**, and
    carries the choice out right away; it can be changed until the sheet closes. More than 20 files are saved
    separately. Text shared along with the files goes with each separate memory.
11. **A memory can be split afterwards.** The first file stays with the memory, its words, corrections and links. Every
    other file becomes a new memory in the same Space, with its own EXIF time and coordinates; without them it gets
    the day of the memory and no place. Readings and image vectors move along, so nothing is read or embedded twice.
    Putting memories together exists only as the undo in the share sheet, and never when it would lose words.
12. **Search and Ask name the photo (`MatchedFile`).** It is the file whose own text, description or name holds the most
    words of the query; words in the user's note do not count. Without such words it is the photo whose vector scored.
    A tie names none. This never changes the ranking. Ask attaches that photo instead of the first, and adds its
    description to the prompt. For memories with one file the prompt stays exactly as it was.

## Consequences

- Twenty photos take about five minutes of AI time on the reference phone, at the 15,5 s per photo measured for
  ADR 0025. They are searchable by text and image before that.
- A receipt behind a first file of another type is not counted as spending until the user sets the type to receipt.
- A backup made by v17 cannot be restored by an older Kist, as with every schema change. Older backups upgrade on restore.
- Files can be added, removed and reordered later. A note that gets a photo then counts as a photo, and a photo memory
  whose last file is removed becomes a note, provided it has words. `raw_memories` keeps what was captured. A type the
  user picked is kept, except that only a picture can count as a photo or screenshot, and only a note as a plain note.
- Removing a file deletes its vault copy, its reading and its vectors at once.
- Splitting from the memory page cannot be undone. The page asks first and says what stays where.
