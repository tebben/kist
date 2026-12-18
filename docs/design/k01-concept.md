# K.01 — Instrument layout (ADR 0012)

A full-redesign concept that keeps the Teenage Engineering voice but treats the phone as **one instrument**:
a display on top, a work surface in the middle, a keybed at the bottom.

## 1. Layout system
- **Display strip** (`InstrumentDisplay`, 40.dp, ADR 0018): a segment LCD. The memory counter in seven-segment
  digits (orange while anything is read or saved), a **ticker** drawn from the archive (`NEXT Dentist appointment · in 6 d`,
  `FIND 4 hits`, `Q01 When is the dentist? → MEM·002`, `SAVED MEM·005`) and the status words `AI OCR GPS LOCK`
  (green = ready, orange = working, white = on, ghosted = off; tap → Local Engine sheet).
  While anything processes, the ticker swaps for the level meter (`READING`, `AI PASS`, `RECALL`).
- **Work surface**: memory *slots* instead of index cards. Big Exo 2 Light slot number (`005`) and type on the
  left, a hairline, then date/time, Space and text. Media slots add an 84.dp thumbnail on the right.
- **Keybed** (`Keybed` + `KeyCap`): three keycaps replace the tab bar; capture deck keys (`cam`, `img`,
  `file`, `save`) sit right above it on Stream; scope / field / send on Ask; filters / search on Vault.
- Grid: 4.dp unit, 12.dp screen margins, 6.dp gaps. Corners: 3–5.dp on slots, 8.dp on keys, 10.dp on the display.

## 2. Colour = function
| Colour | Token | Means |
| --- | --- | --- |
| Orange `#FF5B1F` | `signal` | capture / write (Stream, save, + space) and "working" |
| Yellow `#FFC21A` | `find` | find (Vault, filters, search, rank #1) |
| Blue `#4A8CFF` | `ask` | ask / recall (Ask, query slips, citations) |
| Green `#36D07A` | `ledGreen` | local engine ready |

Armed keys fill with their colour and switch to near-black ink (`onKey`); unarmed keys keep a 5.dp LED in it.
Dark canvas goes deeper (`#0C0C0D`), with `#161618` slots and `#2C2C31` hairlines.

## 3. Type
Geist Mono for labels, keys and meta lines (400–700 via the variable axis); **Exo 2 Light** with tabular figures
for slot numbers, totals and page headings (`titleLarge`, `headlineSmall`), the thin readout look of TE hardware;
sans only for memory text and answers. Slot numbers at 20.sp, labels 10,5.sp with wider tracking. Both fonts are
bundled under SIL OFL 1.1 (`third_party/fonts/`).

## 4. Motion
- Activity meter: 40 bars, travelling waveform in orange whenever anything runs (reading, AI pass,
  recall, re-index, download) with a label (`READING`, `AI PASS`, `RECALL`…); flat dim baseline when idle.
- Slots in flight get an orange number + orange hairline and the existing 5-segment scanner.
- Keys cross-fade their fill on arm; the working LED blinks.

## 5. Header switch and slots
- Header style is a user setting (`kist_ui` prefs, `header_style` = `STRIP` | `PANEL`), chosen in Local Engine
  or by tapping the counter. The *panel* (`InstrumentPanel`) is the compact LCD display: a labelled seven-segment
  counter with ghost segments (`MEM`, `HITS` in yellow while searching, `ASKED`), the clock, the mode words
  `STREAM VAULT ASK` with the current one lit in its function colour, the status words, and a bottom line with
  the ticker or the level meter. It runs edge to edge as a black band that continues behind the status bar
  (light status icons in both themes) and ends in one hairline; the strip stays boxed inside the margin.
- Slots: `MEM` + number at one size, all-caps 9,5.sp meta line (`■ INBOX  TODAY 19:42 · RCPT`), 3 text lines max,
  relative dates up to four weeks (`TODAY 19:42`, `YESTERDAY 09:07`, `3D AGO`, `2W AGO`) then `YYYY-MM-DD`.
  Type codes: PHOTO, SCRN, RCPT, TCKT, COOK, DOC. Tickets get a notched stub, receipts the sawtooth edge. Recipes get two ring-binder holes in the left edge and other documents a folded top-right corner. A receipt reads its total off on the right (`€ 23,47`), store and date stay on the left.
- Vault search mode key cycles `MIX` / `FTS` / `VEC`.
- Vault dock: two filter keys read off the current pick (`ALL SPACES ▾`, `RECEIPTS · @HOME ▾`, yellow while a filter is set) and fold their chips out above the dock, one at a time; a `LIST` / `MAP` slide switch sits on the right of the same row.
- On/off settings (app lock, record location, street names, map tiles) use `SlideSwitch`: a recessed track with a square knob that slides to the lit side, orange when on, with `ON` / `OFF` spelled out beside it.
- A Vault search hit carries its rank inside the slot: five yellow score blocks under the `MEM` number (same place with or without a thumbnail) and lit or ghosted `FTS` / `VEC` / `PIX` words on the meta line. The list order is the rank, so there is no rank number.

## 6. Memory inspector
The sheet sits apart from the app behind it: a 72 % black scrim and a plain 32.dp recessed lid band with the drag
handle and a hairline under it. Light mode adds a 1.dp hairline outline along the rounded top edge and sides;
dark mode has none (it looked harsh there).
Spec-sheet layout: a full-width LCD readout heading under the handle that stays put while the sheet scrolls (segment slot number with ghost digits, capture time and date in segments, then type, weekday and Space on one line; black in both themes); hero image (`Fit` on recessed well for
receipts, tickets and documents; `Crop` for photos) with a FULL RES tag; the memory text at 18.sp (plus distinct AI
summary / OCR excerpt, place with MAP, and tag chips); then one hairline box of numbered spec rows that read off
their value when closed (`01 SPACE ■ Inbox ▾`, `02 TYPE ■ Receipt` with `SET BY YOU` and `RESET`, optional `DATES`,
and `03 DETAILS · SOURCE & INDEX` holding immutable source metadata and rebuildable index fields). Opening SPACE or
TYPE shows the chips to pick from, one of the two at a time. The action keys (`edit` orange, `open`, `+ cal` green,
`copy`, compact `del` red) stay pinned under the scrolling sheet.

Local Engine opens as an index: one closed row per numbered section with its live value on the right
(`02 ■ SEMANTIC SEARCH  EMBEDDINGGEMMA 2 ▾`, `08 ■ SECURITY  APP LOCK ON ▾`, `11 ■ ARCHIVE INDEX  5 MEM · V4 ▾`).
Tapping a row opens that section and closes the one that was open (`EngineSection` / `LocalEngineIndex`).
