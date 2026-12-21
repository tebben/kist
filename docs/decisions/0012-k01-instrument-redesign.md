# ADR 0012 — K.01 Instrument Redesign

- **Date:** 2026-12-16
- **Status:** Superseded by [ADR 0027](0027-index-interface.md) (2026-12-21); was Accepted (refines ADR 0003 and ADR 0011)

## Context

The Field Index UI read as a stack of generic cards under a page title, with one orange accent for every action. The owner asked for a full redesign that stays in the Teenage Engineering voice, uses little margin without feeling cramped, gives different actions different colours, keeps processing visibly animated, and keeps Ask chat-style. The concept was iterated on screenshots (PR 16) before being accepted.

## Decision

Treat the phone as one instrument: a display on top, a work surface in the middle, a keybed at the bottom.

1. **Header (switchable; restyled as a segment LCD by ADR 0018):** a slim 40.dp *strip* (dot-matrix K with its one pixel in the tab colour, a ticker drawn from the archive such as `NEXT Dentist appointment · in 6 d`, and the engine LED) or the big *panel* (dot-matrix mode word, clock, readouts). The user picks in Local Engine or by tapping the dot matrix; default is the strip. Either one opens Local Engine and swaps its text for a level meter while anything processes. This replaces the top-bar hardware pill.
2. **Colour = function:** orange `signal` = capture/write and "working", yellow `find` = Vault/search, blue `ask` = Ask/recall and citations, green `ledGreen` = engine ready, red `danger` = delete only. Armed keys fill with their colour and switch to near-black `onKey` ink.
3. **Keybed:** three keycaps replace the tab bar (still exactly `Stream`, `Vault`, `Ask`). Stream gets a capture deck (`cam` `img` `file` `save`).
4. **Memory slots:** `MEM` + number (one 17.sp size up to 99999) in a left column, a hairline, then an all-caps 9,5.sp meta line (`■ INBOX  TODAY 19:42 · RCPT`), at most 3 lines of text, and a thumbnail or file tile on the right. Relative dates (`TODAY HH:mm`, `YESTERDAY HH:mm`, `3D AGO`, `2W AGO`) switch to ISO `YYYY-MM-DD` from four weeks on. Receipts keep the sawtooth edge; tickets get a notched stub.
5. **Vault search mode key:** `MIX` (FTS + vectors fused), `FTS` (words) or `VEC` (meaning), cycled by one key next to the field (`SearchMode`).
6. **Inspector:** big slot number header, hero image or file bar, text at reading size, action keys (`edit`, `open`, `+ cal`, `delete`), then numbered spec-sheet sections (01 SOURCE, 02 INDEX, 03 TYPE, 04 SPACE, 05 DATES).
7. **Ask:** the ADR 0011 transcript stays; query slips become filled blue labels (still square, 4.dp), and the running step shows the level meter.
8. **Type:** Geist Mono for every label, number and key; sans only for memory text and answers. Grid 4.dp, 12.dp margins, 6.dp slot gaps.

## Consequences

- No new dependencies; one small repository change (`searchVault(mode = …)`).
- AGENTS.md invariant 4 and `docs/rules/ui-field-index.md` now describe the display header instead of a pill.
- The header switch is temporary: drop the option the owner does not pick.
- Local Engine and the Save to Kist sheet only inherit the palette and type for now.
