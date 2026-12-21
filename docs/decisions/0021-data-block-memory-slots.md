# ADR 0021 — Data-Block Memory Slots

- **Date:** 2026-12-19
- **Status:** Superseded by [ADR 0027](0027-index-interface.md) (2026-12-21); was Accepted *(amends ADR 0019, section 4)*

## Context

On real data the ADR 0019 slot read as cluttered: the big recessed slot number led every row, Space codes in colour caps competed with the function colours, the meta line carried long street addresses and `· AI` tags, receipt titles carried IBANs, and only some rows had a right-hand tile, so text widths jumped from row to row.

## Decision

- Every slot is two tiles in the seam grid: a square `80 dp` **lead tile** on the left and the plate on the right.
- The lead tile says what the memory is: the photo, or a bead-blasted **data block** with the one fact that matters (receipt total, event date as a calendar readout, a checklist's item count, or a glyph + recessed label read from the content: NOTE, COOK, a link's site name, the document format).
- The plate has one **header row** (time and place left, Space as a colour square + code right) with the title directly under it. No footer except Vault tags.
- The slot number, the type word and the `· AI` tag leave the slot. AI captions render in dimmer ink than the user's own words.
- Titles are Geist Sans Regular 14 sp: the data blocks carry the row, the text stays calm.
- Day bars speak (`TODAY`, `YESTERDAY`, `THIS WEEK`, `LAST WEEK`, `NOVEMBER`, `NOVEMBER 2025`) and drop slot counts and `LIVE REEL`; the header row adds only what the bar lacks. Spaces get twelve marker colours instead of six.

## Consequences

- One row anatomy for every memory type on Stream and Vault; the inspector still shows `MEM·NNN`.
- Orange in a slot now only means capture/processing or an upcoming event.
