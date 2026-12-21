# ADR 0018 — Segment LCD Header

- **Date:** 2026-12-17
- **Status:** Superseded by [ADR 0019](0019-unibody-op1-instrument-deck.md) (2026-12-18), which is itself superseded by [ADR 0027](0027-index-interface.md) (2026-12-21) — seven-segment digits and the borderless full-bleed black band were replaced by the inlaid `5×7` dot-matrix OLED glass window, bottom-right `3×3` Memory Matrix, and circular `ENG` key inside the unibody seam grid. Status words (`AI OCR GPS LOCK`), strip/panel toggle, and ticker/meter remain.

## Context

The K.01 header (ADR 0012) used a 5×7 dot-matrix K mark in the strip and a dot-matrix mode word and clock in the
panel. The dot matrix read more like an LED sign than a Teenage Engineering instrument, the panel spent its height
on the screen name (already shown on the keybed), and the engine state was one LED plus a model name.

## Decision

Both header styles become a segment LCD, and both stay switchable (Local Engine, or tap the counter):

1. **Seven-segment numerals** (`SegmentText`, drawn on a Canvas, no font or dependency added). The strip shows the
   memory count; the panel shows a labelled counter with ghost segments (`MEM`, `HITS`, `ASKED`) and the clock.
2. **Status words** replace the engine LED and model name: `AI OCR GPS LOCK`, each lit or ghosted. Green = model
   ready, orange = working, display ink = setting on, ghost = off. Tapping them opens Local Engine. The panel also
   shows `STREAM VAULT ASK` with the current mode lit in its function colour.
3. **The ticker and the level meter stay** and now show in the panel too (its bottom line).
4. The panel is compact: about the height of the old panel, never taller.
5. **Amendment 2026-12-18, the panel is full bleed.** The panel is no longer a rounded, bordered box inside
   the screen margin. It is a black band from edge to edge between two hairlines, the same rule as the pinned
   LCD heading of the inspector. It starts under the status bar: the status bar keeps the app background, so
   the system clock and battery do not read as part of the display (a first version ran the black behind the
   status bar and was dropped for that reason). The strip stays a boxed `8.dp` readout inside the margin.

Colour still means function (ADR 0012); no new colours.

## Consequences

- The header no longer names the active model; Local Engine does.
- `DotMatrixText` stays for the Local Engine title, lock screen and Save to Kist sheet until those are revisited.
- The launcher and widget mark still use the dot-matrix K; a new icon is a separate decision.
