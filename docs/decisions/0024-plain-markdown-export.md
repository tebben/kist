# ADR 0024 — Plain Markdown + Media Export

- **Date:** 2026-12-19
- **Status:** Accepted
- **Refines:** [ADR 0014](0014-encrypted-vault-backup.md)

## Context

The encrypted `.kistbackup` (ADR 0014) is the only way data leaves Kist, and only Kist can open it. A personal
archive needs an exit that does not depend on Kist: readable today in any notes app or text editor, and in ten years
without any software of ours.

## Decision

1. **Local Engine → 10 Backup & Export gets a PLAIN EXPORT card** under the encrypted backup. One key,
   `↓ export to folder`, opens the system folder picker (`ACTION_OPEN_DOCUMENT_TREE`); Kist makes one new folder
   inside it (`Kist export YYYY-MM-DD HHmm`, `Kist Dev export …` for the debug app). The folder grant is not kept.
2. **Layout:** `index.md` at the top (every memory newest first, grouped by month, relative links), then
   `YYYY/MM/YYYY-MM-DD-HHmm-<slug>.md` per memory with its photo or file next to it under the same base name
   (`….jpg`, `….pdf`). Lowercase ASCII slugs from the first line of the user's text, so names are safe on every file
   system; collisions get `-2`, `-3`.
3. **Each note:** YAML front matter, then the user's own text as the body (Kist text is already Markdown, ADR 0015)
   and a link or image embed of the file. Front matter keys appear only when set: `kist` (memory code), `date`,
   `time` (the day the user moved it to wins, ADR 0022), `saved` (original save day when moved), `kind`, `type`,
   `type_set_by_you`, `space`, `place`, `latitude`/`longitude`, `event` (+ `event_end`, `event_due`,
   `event_venue`, `event_set_by_you`; `event: none` when the user marked it not an event, ADR 0023), `tags`,
   `edited` + `original_text`, `file_name` (original name), `file` (or `file_missing: true`), and the derived
   `ai_summary` and `receipt` facts. Linked memories (ADR 0028) add `linked` and a `## Linked` list. OCR text is left out: the original file travels with the note.
4. **Not a backup.** It is not encrypted and Kist cannot import it. Models, settings, known places and vectors are not
   in it. The card says so.

## Consequences

- Pure formatting lives in `core/engine/export/MarkdownExport` (JVM tests); `core/data/MarkdownVaultExporter`
  writes through an `ExportFolder` (SAF on the phone, plain files in tests) and removes a half-written export on
  failure. It only reads the vault.
- SAF creates one document per file, so a vault with thousands of photos takes a while; progress shows per memory in
  the backup working dialog.
- A Markdown/Obsidian *import* (backlog) could read this same layout back later.
