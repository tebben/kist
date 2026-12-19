# Kist Feature Backlog & Ideas

Unscheduled feature ideas and UX improvements live here until prioritized.
Any item promoted to active implementation must preserve Kist's FOSS/offline invariants ([docs/rules/foss-and-offline-invariants.md](../rules/foss-and-offline-invariants.md)) and record an ADR in `docs/decisions/` before adding external dependencies.

---

## Ideas

### Harrier-OSS-v1-0.6B for text search
- Microsoft's MIT-licensed multilingual embedder (about 100 languages, 626 MB `.tflite`) scores about 13% above EmbeddingGemma on multilingual retrieval. Text only, 512 tokens, needs a query instruction prefix and the plain LiteRT interpreter instead of LiteRT-LM. Does not find photos (ADR 0016 adopted EmbeddingGemma 2 for unified text + photo search).

### Warranty Reminders
- Combine the receipt purchase date with the extracted warranty term into an end date, list **Expiring soon** in Vault, and optionally post an on-device reminder a month before (WorkManager + local notification, no cloud).

### On-Device Calendar Sync & Previous-Day Entry Generator
- Optional read-only integration with the phone's local `CalendarContract` content provider (`READ_CALENDAR` runtime permission, 100% local/offline across any calendar synced on the device).
- Generate a structured daily recap memory for the previous day (`YYYY-MM-DD`, 24-hour `HH:mm` schedule, event titles, and locations) — triggered manually or scheduled via `WorkManager`.
- Store generated daily entries cleanly without mutating user-written `raw_memories` or adding cloud calendar APIs.

### First-Run Placeholders & Onboarding Cards
- Show lightweight Field Index placeholder cards when Kist opens for the first time (empty vault) illustrating Fact, Photo, and Receipt silhouettes, quick-capture tips, and sample **Ask** prompts.
- Dismiss automatically once the user dismisses them or captures their first real memory (never polluting `raw_memories` or search/RAG indexes).

---

## Review 2026-12-17: top 10 changes to the current app

Candid review of `main` after PR 61, ranked. Size: S (hours), M (a day or two), L (several days). Nothing here is scheduled yet.

1. **Phone shakedown (M).** PRs 40–61 merged without real-device testing. Spend a week going screen by screen on the phone, keep a bug list, and only fix during that week.
2. **Real-model retrieval and answer eval (M–L).** `CanonicalRecallEvalTest` runs on stub engines with hand-made vectors, so EmbeddingGemma 2 thresholds and Gemma answers are never regression-tested. Build about 50 mixed Dutch/English questions over a fixture vault and run them on the phone before any model, prompt or threshold change.
3. ~~**Make enrichment failures visible (S).**~~ *(Done — schema v13: failures land in `enrichment_failures`, a first read that fails marks the memory `FAILED`, the Stream slot says READ FAILED, the Inspector shows why with a per-memory RE-INDEX key (a strip at the top since the 2026-12-19 tidy-up; DETAILS keeps the full record), and Local Engine counts failures with a retry key.)*
4. **Plain export as an exit hatch (S–M).** The only way out is the encrypted `.kistbackup`, readable only by Kist. Add a Markdown + media folder export before relying on Kist for real data. **Done (ADR 0024).**
5. **Scheduled automatic backup (M).** Write a backup on a schedule to a user-picked SAF folder, keep the last N, and show the age of the last backup on the LCD.
6. **Measure model memory and unload when idle (S).** Gemma 4 (GPU) and EmbeddingGemma 2 stay loaded on memory pressure; this is the top suspect for the freezes but has not been measured (`dumpsys meminfo`). *Done: idle unload for all models plus the Local Engine **Model memory** readout; the phone measurements are still to come.*
7. **Split `KistRepository` and `KistApp` (L).** 1 649 and 1 083 lines; UI state lives in composable `remember` calls with no state holders. Split into focused stores (memories, search, places, facts) and per-screen state holders.
8. **Local diagnostics log (S).** About 150 catch sites mostly drop the error. Keep a small on-device ring buffer log, exportable from Local Engine, so bugs can be reported from the phone without adb.
9. ~~**Smaller search vectors (S–M).**~~ *(Done — ADR 0020: symmetric int8 quantisation in flat contiguous RAM + compact SQLite BLOBs with v11 in-place migration cuts 768-dim vectors ~4× in RAM and on disk at `< 0,001` cosine error; 256-dim MRL remains an optional future step once item 2's on-device eval exists.)*
10. **Decide on PaddleOCR vs Gemma vision OCR (M).** Two text-reading stacks are maintained (DBNet + CTC, about 800 lines, next to the VLM). Benchmark both on real receipts and keep one, or keep both with a clear job each.

## Review 2026-12-17: top 10 backlog features

Ranked. All must stay offline and FOSS-only.

1. **On this day / resurfacing.** Old memories on the LCD strip and quick-capture widget, plus a weekly digest generated on device.
2. **Reminders from notes.** Phrases like "over 3 dagen bellen", ticket and appointment dates become local notifications (WorkManager, no cloud).
3. **Related memories.** Vector neighbours plus manual links, shown in the inspector.
4. **Import.** Google Keep Takeout, Markdown/Obsidian folders and plain files, to start with real data quickly.
5. **Opt-in screenshot folder watch.** New screenshots are offered for one-tap import.
6. **Locked space.** A space behind biometrics, hidden from Stream, Vault and Ask until unlocked.
7. **Saved searches.** Smart filters such as "receipts over €50 this year" as Vault keys.
8. **People index.** Names pulled from notes and captions; filter and Ask by person (builds on the name spelling guard).
9. **Receipts ledger.** Monthly totals per shop or category in segment-display style.
10. **Read-only desktop viewer.** Opens a `.kistbackup` on a laptop; cheap because `core/model` and `core/engine` are pure JVM.
