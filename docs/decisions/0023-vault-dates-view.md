# ADR 0023 — Vault DATES View (Events Overview)

- **Date:** 2026-12-19
- **Status:** Accepted
- **Refines:** [ADR 0017](0017-map-view-maplibre-openfreemap.md), [ADR 0021](0021-data-block-memory-slots.md)

## Context

Kist already found dates in memories (`derived.eventDates`) and showed a ticket's date on its slot, but there was no
place to see what is coming up or what happened when, without scrolling Stream or Vault. Every date counted the same:
a receipt's purchase date was as much an "upcoming" date as a concert.

## Decision

1. **Events are not every date.** `EventResolver` (core/engine, pure JVM) picks at most one event per memory at read
   time: a ticket's date; in notes, photos and screenshots a date with a time or next to an event word; in receipts and
   documents only a due date (tile reads `DUE`) or a date next to an event word, never the purchase or invoice date;
   ranges (`15 t/m 17 januari`) as one multi-day event; year-less dates (`vr 18 dec`) as the next such day after saving;
   and, in notes typed in Kist only, relative days (`zaterdag`, `morgen`, `volgende week dinsdag`) read against the save
   day. A venue is shown only when the text names it (`Locatie: …`), never the place the memory was saved. No schema
   change and no pipeline bump: it reads text and `eventDates` that are already stored.
2. **A third Vault view, not a fourth key.** The Vault view key becomes `LIST · MAP · DATES ▾` and folds its options out
   like the ▾ filters. Space/type filters and search apply. The UPCOMING type filter is removed.
3. **One reel around today.** `EventAgenda` groups past months above a TODAY bar (always shown, it marks now), then
   TOMORROW, THIS WEEK, NEXT WEEK and months with their year. All-day items come first within a day. Slots are the
   normal 80 dp slot with the event date as the lead tile and a countdown (`IN 3D`) in the header row. Memories of the
   same event (same day and time, shared words) fold into one row with `×2`. While searching, the empty TODAY bar gives
   way to a thin `NOW` line.
4. **Ways in.** Tapping the Stream ticker's `NEXT …` line, or a slot's calendar tile (that day), opens DATES; tapping the
   Vault key again in DATES returns to today. The display's look does not change. No swipe actions.

## Consequences

- Corrections (not an event, wrong date, missed date) are one EVENT row in the inspector. They are stored in the
  `memory_user_events` overlay (schema v14, ADR 0002/0008 style), so they survive re-index and restore with the
  backup. The row reuses the ADR 0022 picker with future days allowed, a TIME field and ALL DAY; suggestions are
  the dates found in the text (ambiguous day/month offered both ways) plus the detected date. NOT AN EVENT, its
  UNDO, a set date's RESET and the REMIND switch sit on the first line of the open EVENT picker (the EVENT cell
  pairs with DATE since the 2026-12-19 inspector tidy-up). `EventResolver.resolve` applies the fix, `detect` gives the unfixed reading.
- Ask reads corrected dates: the grounded prompt and the extractive fallback list the user's date first.
- Relative-day reading can misfire on a note that merely mentions a weekday; the correction row is the fix.
- Amended 2026-12-22: the user's own words decide what a day without a year means (`EventTense`). "Afgelopen zaterdag"
  and "elke dinsdag" are no event, "het concert was op 3 december" is the last 3 December, and "over 3 dagen" is a day
  while "in 3 dagen" is a duration. A price (`12.50 euro`) is never read as a time. The Calendar shows every event,
  whatever Find is narrowed to, and Save's *Next* line looks at the whole archive.
