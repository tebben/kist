# ADR 0027 — Index Interface

- **Date:** 2026-12-21
- **Status:** Accepted *(supersedes the UI of ADR 0011, ADR 0012, ADR 0018, ADR 0019 and ADR 0021; headings, Space colours and the order of the memory page amended by [ADR 0029](0029-poster-blocks.md))*

## Context

The K·01 instrument look (ADR 0012, ADR 0019) gave Kist an identity, but the hardware metaphor got in the way of the two things the app is for: writing something down and finding it again. Labels were small, settings sat in one long drawer, options lived at the top of the screen where a thumb does not reach, and a memory could only be corrected through a separate sheet. Titles followed no rule a user could predict, and ISO dates read like log lines.

Index was first built as a second interface next to K·01, over the same state holders, and tested on the Pixel 7 Pro. It is now the only interface. K·01 and the switch between the two are removed.

## Decision

Index is a Swiss typographic, brutalist interface: type and rules carry the page, not boxes, textures or imitation hardware.

**Layout**

- One bar at the bottom, on the columns of the list: an unframed writing line set as the next entry (the time, or in Find the number of hits, in the time column), and under one thin rule the pages **Save**, **Find**, **Calendar** and **Map** in one heavy size with equal white between them, the page you are in set in ink and the others in grey. While there is something to save, the tools and the Save key take the place of the pages (amended 2026-12-21; first built with Save and Find heavy above the line and Calendar and Map lighter beside them, which made Find look switched off and the bar grow while typing).
- Controls sit at the bottom, in the bar or in a page foot. The top of a page holds its title, set large.
- **Save** is the stream, newest first. It is never filtered.
- **Find** holds search, ask, Spaces and types. Browsing a Space or a type stays in Find, and the writing line then searches inside it. Settings sits at the foot of Find.
- Calendar and Map are pages beside Save and Find: the bar stays under them, without the writing line, and there is no Back key. A second tap on Calendar goes back to today (amended 2026-12-21).

**Type, line and colour**

- Rules, not boxes. Rules and tiles (date, total, photo, list count) are `1,5 dp`; keys and chips are `1 dp`.
- Orange means the action or something upcoming. Nothing else is orange.
- Day headings are heavy. From two weeks back the list is counted in months, and a month heading is set very large (`NOV`) with its year and entry count.
- A drag handle on the right edge of a long list runs through the whole list and shows a date label while it is held.

**Titles**

- One rule: the title is the first line of the user's note when it is at most 64 characters, otherwise its first short sentence, otherwise there is no title and the text is set as running text.
- Text Kist wrote (a caption, a summary) is labelled as such and is never presented as the user's title.

**Formats**

- Dates in the interface are day month year with the month as a word: `Tue 22 Dec`, `22 Dec 2026`. Storage, exports and ADRs keep ISO 8601.
- Times are 24-hour (`HH:mm`). Numbers use a decimal comma.

**Motion**

- Cuts and single-axis slides. No fades, no bounce. Changing page is a cut, because the pages stand side by side; a memory slides in over them.
- A press is a flat tint, not a ripple. A held key or chip inverts: ink fills it and its word takes the page colour (amended 2026-12-21).
- Every press is felt: keys and chips click on the way down, other taps tick when they land, the fast-scroll handle ticks per day or month, and Save writes with a confirm click (amended 2026-12-21).
- While Kist works, an orange segment travels along a rule and a square blinks. An answer is written out with that square as its cursor.
- While Gemma answers, that rule is painted by the CPU on a small surface of its own, because app frames wait for the GPU behind the model. Running times count whole seconds (amended 2026-12-21).

**Memory page and editing**

- A memory opens as a page: full-width photo, a large day numeral for an event or a large total for a receipt, a two-column fact table, tags, and a small map when the memory has a place.
- One edit page holds title, note, Space, type, saved-on day and event. Nothing is written until Save.

**Unchanged**

- No voice or microphone UI, no cloud backup or sync UI. The local exports of ADR 0014 and ADR 0024 stay.
- No new dependencies. Index is plain Compose over the existing `@Stable` state holders; there are no ViewModels.
- Raw memories stay immutable. A title edit is written through the existing text overlay (ADR 0008); there is no title column.

Alternatives rejected: keeping both interfaces behind a setting (two UIs to maintain and test for one user-facing product), and restyling K·01 in place (the seam grid, keybed and OLED header are the parts that cost the room).

## Consequences

- The K·01 shell, keybed, OLED header, `80 dp` slots, the Ask slip-and-panel transcript and the Local Engine drawer are gone from the code. ADR 0011, 0012, 0018, 0019 and 0021 are kept as history.
- `docs/rules/ui-field-index.md` now states the Index rules. `docs/design/field-index.md` and `docs/design/k01-concept.md` describe the retired look.
- The date rule in `AGENTS.md` changes for the interface only. Code keeps reading time through `KistClock` and storing ISO dates.
- Screenshot tests render the Index screens; the K·01 screenshot tests are removed with the screens they covered.
- Follow-ups: the known-place map editor and the backup and restore dialogs still need the Index look.
