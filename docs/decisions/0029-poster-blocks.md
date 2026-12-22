# ADR 0029 — Poster Blocks in Index

- **Date:** 2026-12-22
- **Status:** Accepted *(amends ADR 0027)*

## Context

Index (ADR 0027) is calm and reads well, but its pages look alike: a memory opens as a tidy page that does not say at a glance what it is, and a Space's colour is only ever an 8 dp square. The wish was to bring in the character of Bauhaus typographic posters without making the app bright.

A separate colour scheme was tried first and rejected: it changed the colours, not the character, and would have been a second look to maintain. Several mixes inside the current look were then rendered on real screens and compared.

## Decision

**Blocks.** Solid heading blocks stand where you arrive: a month in the list, the heading of Find, a question in Ask, and a memory. A block is a dimmed off-white (`#A9A79D`) in dark, so it is not the brightest thing in a dark room, and black in light. A word turned a quarter up a band on the left says where you are.

**Colour means a Space.** The band is grey, except when the page is about one Space. Spaces are solid tiles on Find, as wide as their share of the row. Solid areas use a toned version of the stored colour (`spaceTone`); the stored colour does not change, and the palette stays distinct after toning (tested).

**Orange stays rare.** The Next strip is neutral and turns orange when the event is today or tomorrow. A strip that is always orange was rejected because it shouts about things weeks away; so were orange event tiles. The strip stays when no event is ahead and says `Nothing planned` in grey, so Save keeps its shape as events come and go.

**A memory opens with its heading.** The heading comes above the photo or file, so every memory starts the same way. A short note, a receipt's shop or Kist's description stands in it. Kist's summary and the text it read follow the photo or file they are about; where it was saved comes after. The Type and Space cells are gone, because the heading says both, and tapping them there opens the edit page.

**Under the heading, the same two columns** (added 2026-12-22). The note, the summary and the facts each had their own left edge and their own kind of rule, so the page fell apart below the photo. Now the band's column goes on down the page with the date and small labels, and all text starts under the title. The date stands beside the note as it does in the list, which keeps that column from being empty. The photo stays edge to edge, because the heading does too.

**Files.** A file is a strip hung from the heading. A PDF also shows the top of its first page, drawn on the device by the platform `PdfRenderer`, already used for reading PDFs, so there is no new dependency. A PDF that cannot be opened shows the strip alone. The page is not dimmed in dark, so a code on it can be scanned.

**The bar stays on a memory.** Its pages keep their place, and what you can do with the memory stands in the row above them.

## Consequences

- `docs/rules/ui-field-index.md` rule 16 says where a block may stand. Day headings, list rows, Settings, Calendar and Map stay plain; blocks everywhere would make none of them count.
- The photo of a memory starts lower, and a memory page gives one more row to its foot.
- On the off-white block orange does not have enough contrast, so the working underline is drawn in ink there.
- A long Space name is set smaller up the band and is cut short below 17 dp.
- Find with eight Spaces and every type still fits a Pixel 7 Pro without scrolling, with lower tiles.
