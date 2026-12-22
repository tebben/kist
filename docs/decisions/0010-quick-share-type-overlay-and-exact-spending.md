# ADR 0010 — Quick Share Save, Type Overlay, Derived Dates & Exact Spending

- **Date:** 2026-12-16
- **Status:** Accepted

## Context

With automatic media typing (ADR 0009) in place, several day-to-day flows still had friction or quietly gave wrong results:

- Sharing into Kist opened the full app and pre-filled the composer, so every share cost extra taps, and only one item could be shared at a time.
- When detection got a type wrong, the user had no way to correct it.
- The same purchase often arrives twice (a paper receipt photo and an emailed PDF) and nothing pointed that out.
- Screenshots and letters mention future dates, but nothing surfaced them.
- Ask passes only the top 5 memories to the model, so "how much did I spend at Albert Heijn in November?" summed whatever happened to be retrieved and gave a confidently wrong total.
- Older images are only typed after **Re-index vault**, and the only hint was a metric hidden in Local Engine.

Constraints: offline and FOSS only, no new dependencies, `raw_memories` immutable (ADR 0002), user-authored data kept separate from derived data (ADR 0008), and logic testable on the JVM.

## Decision

1. **Quick save from the Share Sheet (`ShareReceiverActivity`).** A translucent activity takes all `SEND` / `SEND_MULTIPLE` shares (text, images, PDF, text, Markdown; up to 100 items, and it says how many could not be saved). It saves each item at once, starts the fast pass in the app scope (with `EnrichmentWorker` queued as a safety net), and shows a small sheet with each item's detected type, duplicate hints, an optional note (single item), **DONE**, and **OPEN KIST**. `EXTRA_SUBJECT` and `EXTRA_TEXT` are combined, so a page title and URL are both kept. A note typed in the sheet is stored as a user edit (ADR 0008), so the capture itself stays exactly as shared. `MainActivity` no longer handles shares.
2. **Type overlay (`memory_user_types`).** A user-picked type lives in its own table and overrides detection everywhere (`MemoryRecord.mediaType`, enrichment, receipt facts, tags, caption prompt). **AUTO** deletes the row. Re-indexing never writes it. Files may only be `RECEIPT` or `DOCUMENT`.
3. **Derived duplicate and date data.** `derived_enrichments.media_sha256` (exact file match) and `event_dates` (dates with optional same-line times, `EventDateExtractor` reusing the multilingual receipt date parser) are rebuilt by every fast pass. Receipt duplicates use `ReceiptIdentity`: same date and total, plus store names that share a significant word or are missing on one side. Duplicates are hints in the Inspector and Share sheet only.
4. **Upcoming dates and calendar hand-off.** Vault has an **UPCOMING** filter (memories mentioning today or later, soonest first). The Inspector lists future dates; tapping one opens the calendar app with `ACTION_INSERT`. Kist needs no calendar permission and never writes events itself. Relative phrases ("zaterdag") are not resolved, because their meaning depends on when a screenshot was taken.
5. **Exact spending in Ask (`SpendingAnalyzer`).** For questions with a spending verb and a scope (period, known store, or "total"), Kist sums every matching receipt deterministically and puts the result in the hint block, under a header that tells the model to trust it over its own arithmetic. All summed receipts can be cited.
6. **Visibility.** Cards show `READING…` and `AI SUMMARY…` while work is in flight (Stream polls while anything is pending and refreshes on resume). Vault has type filter chips. Stream shows a dismissible one-time banner offering a re-index while older media is untyped.

Rejected alternatives:
- **Writing the type correction into `derived_enrichments.media_type`:** the next re-index would erase it.
- **Merging duplicates automatically:** destructive, and a false match would lose evidence.
- **Reading or writing the calendar via `CalendarContract` with permissions:** the insert intent covers the need with no permission and keeps the user in control.
- **Letting the LLM aggregate over more retrieved memories:** the 4k context cannot hold every receipt, and small models add numbers unreliably.

## Consequences

- Shares no longer pre-fill the in-app composer. To write a longer note with a share, use **OPEN KIST** or edit the memory afterwards.
- The spending trigger is keyword-based (NL / EN / DE). Questions phrased outside it fall back to normal retrieval rather than giving a wrong exact answer.
- Duplicate and date data for older memories appear only after **Re-index vault**, which the banner offers.
- Pending-card polling runs only while something is pending and the app is in the foreground.
