# Index UI & Scope Rules

The interface is **Index** ([ADR 0027](../decisions/0027-index-interface.md)). It lives in `app/.../ui/index/`. Every UI change must uphold these guardrails. The K·01 instrument look is retired; its docs in `docs/design/` are history.

## Visual Rules

1. **Type and rules carry the page:** Swiss typographic, brutalist. Rules, not boxes. No textures, shadows, rounded cards, gradients or imitation hardware. No coloured left-border stripes.
2. **Line weights (`IxStroke`):** rules and tiles (date, total, photo, list count) are `1,5 dp`; keys and chips are `1 dp`, so a control never outweighs the content beside it.
3. **Colour = function:** orange is the action (the Save key, the ask arrow) and what is upcoming (an event tile). Space colours appear only as a small square. Nothing is coloured for decoration.
4. **Controls at the bottom, titles at the top:** a page sets its name large at the top (`PageHeader`) and keeps its keys in a foot (`PageFoot`) or in the bar. Do not put keys at the top of a page.
5. **One bar (`IndexBar`):** the writing line is set as the next entry of the list: the time in the time column (in Find, the number of hits), the text where every entry's text starts, unframed icons on the right. While Kist works, a short status stands under the placeholder like a meta line. Under one thin rule stand the four pages **Save**, **Find**, **Calendar** and **Map** in one heavy size from margin to margin with equal white between them; the page you are in is in ink, the others in grey, and nothing else marks it (the orange full stop belongs to the wordmark). A new page is one more word, never a smaller or lighter one. The bar stays on every page: on Calendar and Map it is the pages alone, without the writing line and without a Back key. A second tap on a page brings it back to its start (the top of the list, today in Calendar). When there is something to save, the pages make way for the tools and the orange Save key, so the bar keeps its height.
6. **Save and Find:** Save is the stream, newest first, and is never filtered. Find holds search, ask, Spaces and types; browsing a Space or type stays in Find, and Settings sits at its foot.
7. **List rows (`EntryRow`):** a hanging time column, the text, a quiet mono meta line, and one tile on the right for the one thing worth seeing. An event's time sits under its date tile. What the tile shows is not repeated in the meta line. No icons in the meta line.
8. **Headings:** heavy day headings for the last two weeks, then very large month headings (`NOV`, year and entry count). A drag handle on the right edge runs through a long list and shows a date label while held.
9. **Titles:** the title is the first line of the user's note when it is at most 64 characters, otherwise its first short sentence, otherwise there is no title and the text is running text. Text Kist wrote is labelled (`Described by Kist`, `Summary by Kist`) and is never shown as the user's title.
10. **Memory page and editing:** full-width photo, a large day numeral or total, a two-column fact table, tags, a small map when there is a place. All corrections happen on one edit page (title, note, Space, type, saved-on day, event); nothing is written until Save. The page ends with **Linked** (ADR 0028): the user's own links in list rows, then up to three quiet **Belongs with this?** rows (title, reason, **Link** and a cross), and **Link a memory**. Links and suggestions get no mark on list or search rows.
11. **Motion (`IxMotion`):** cuts and single-axis slides. No fades, no bounce, no ripple: a press on a row is a flat tint (`IxIndication`), a held page word in the bar lights up in ink without a block behind it, and a held key or chip inverts (ink fill, word in the page colour). While Kist works, an orange segment travels along a rule (`IxWorkingRule`; under a question being answered `IxSteadyWorkingRule`, which draws without the GPU because Gemma holds it), a square blinks (`IxBlink`), or, for one memory, an orange underline draws itself along the working word and is taken away again (`IxWorkingWord`). Show a working state in one place, not two. Running times count whole seconds; tenths are for finished steps.
12. **Ask:** the question is a heading, the answer is reading text, sources are numbered `01`, `02` in a hanging column. No chat bubbles, avatars or typing dots.
13. **Marks that carry data (`IndexMarks.kt`):** a month heading has a day strip (one column per day, a bar on days with entries, a hair tick on empty days, grey only); Calendar has an orange `NOW` rule with the time under Today, between what has started and what is to come; the fully loaded list ends with `End` and how many entries since when. A mark must say something the page does not; none is decoration.
14. **Haptics (`KistHaptics`):** every key and chip clicks as it goes down (`IxKey`, `IxChip`); every other tap (rows, bar words, tools, tabs) gives a light tick when it lands, through `IxIndication`, so new UI gets it for free; the fast-scroll handle ticks for each day or month it passes; Save adds a confirm click when it writes. Never `CLOCK_TICK`: on a Pixel it is too faint to feel.
15. **Large type is for names and figures:** headings, counts, totals, dates, the wordmark. Body text, the writing line and Settings rows stay quiet.

## v1 Scope & Formatting Rules

- **NO voice/microphone button** anywhere in v1.
- **NO cloud backup/sync UI** anywhere in v1. The encrypted backup file (Settings → Backup and export, ADR 0014) and the plain Markdown export (ADR 0024) are local files the user saves through the system picker; Kist never talks to a cloud service or syncs.
- **European & metric formats everywhere:**
  - Dates in the interface: day month year with the month as a word, through `IxDates` (`Tue 22 Dec`, `22 Dec 2026`). Never month-day or year-month-day on screen. Storage, exports and file names keep ISO 8601 (`YYYY-MM-DD`).
  - Times: 24-hour (`HH:mm`, e.g. `20:15`).
  - Numbers & currencies: comma decimal separator (`1,6 GB`, `48,4 MB`, `€ 649,00`).
- Read the clock through `KistClock`, never `LocalDate.now()`, so screenshot renders stay repeatable.
