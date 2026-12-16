# K.01 — Kist redesign concept (not for merge)

A full-redesign concept that keeps the Teenage Engineering voice but treats the phone as **one instrument**:
a display on top, a work surface in the middle, a keybed at the bottom.

## 1. Layout system
- **Display** (`InstrumentDisplay`): one near-black LCD window heads every screen. 5×7 dot-matrix mode word
  (`STREAM` / `VAULT` / `ASK`) lit in the tab's function colour, a dot-matrix clock, mono readouts
  (`01/03 · MEM 005 · 1 SP`), the Local Engine LED + label (tap → Local Engine sheet), and an activity meter.
- **Work surface**: memory *slots* instead of index cards. Big Geist Mono slot number (`005`) and type on the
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
Geist Mono everywhere structural (labels, numbers, keys, readouts; 400–700 via the variable axis); sans only
for memory text and answers. Slot numbers at 20.sp, labels 10,5.sp with wider tracking.

## 4. Motion
- Activity meter: 40 bars, travelling waveform in orange whenever anything runs (reading, AI pass,
  recall, re-index, download) with a label (`READING`, `AI PASS`, `RECALL`…); flat dim baseline when idle.
- Slots in flight get an orange number + orange hairline and the existing 5-segment scanner.
- Keys cross-fade their fill on arm; the working LED blinks.

## 5. Invariants this bends
- The top-bar hardware pill moves into the display (still one tap to the Local Engine sheet).
- Query slips become filled blue labels (still square-cornered, not rounded bubbles).

Not yet redesigned: Memory Inspector, Local Engine sheet and Save to Kist sheet (they only inherit the palette and type).
