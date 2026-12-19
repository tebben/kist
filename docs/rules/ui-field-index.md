# Field Index UI & Scope Rules

Full visual and hardware spec lives in [docs/design/k01-concept.md](../design/k01-concept.md) (ADR 0012, ADR 0019). Every UI change must uphold these guardrails:

## Visual Rules

1. **Modular `1,5 dp` Seams — No Colored Left-Border Stripes:** Never add thick colored left-border stripes (`3–4 dp`) on cards or orange processing outlines around memory tiles. Separate modules cleanly with the unbroken `1,5 dp` `palette.seam` grid (`Op1SeamWidth`), and identify Spaces with the coloured Space label in the slot header row.
2. **Unibody K·01 Hardware Shell (ADR 0019):** Continuous bead-blasted anodized chassis (`op1MicroGrain`), CNC recessed seam bevel (`op1RecessedBezel`), right-hand `K·01` rail with ruler-locked illuminated ticks (`Op1UnibodySideRail`), and velvety matte PBT neumorphic buttons (`neumorphicCap` with keyhole recess moat, radial dish, `1,5 dp` press travel, and `KistHaptics` — no full-button colour wash or glossy outlines).
3. **OLED Isolation & Display Language:** Reserve pitch-black `#050506` (`colors.display`) strictly for inlaid glass OLED windows (`op1OledGlass`). Every OLED window (main header, Memory Inspector, Local Engine, Lock Screen) uses **`5×7` dot-matrix hero numerals/titles** (`DotMatrixText`, dim leading zeros on counters) paired with **`Geist Mono`** telemetry, 1 Hz breathing `:`, and the bottom-right **`3×3` OLED Memory Matrix**.
4. **Colour = Function (ADR 0012):** orange `signal` capture/write + active work, yellow `find` search/Vault, blue `ask` recall + citations, green `ledGreen` engine ready + receipt totals, red `danger` delete only. Never use a function colour for decoration.
5. **Uniform `80 dp` Memory Slots (ADR 0021):** Fixed `80 dp` height on Stream and Vault, two tiles in the seam grid: a square `80 dp` lead tile on the left (the photo itself, or a bead-blasted data block: receipt total `€23⁴⁷` in green Exo 2, event calendar readout `TUE / 22 / DEC` in orange only while upcoming, a checklist count `LIST / 5 / ITEMS`, or a `1,05 dp` glyph + recessed label: NOTE lines, COOK pot, link + site name, document format; no dog-ear) and the plate on the right with one header row (`HH:mm  ◎ PLACE` left, Space as a `5 dp` colour square + code right) and the title (Geist Sans Regular 14 sp in full ink, second lines at 65 % ink, max 2 lines) directly under it. No slot number (the inspector shows it), no type word, no `· AI` tag (AI captions read in dimmer ink). Processing veils the lead tile with the orange level meter. Vault score blocks sit along the lead tile's bottom edge; tags stay a single bottom strip. Day bars read `TODAY`, `YESTERDAY`, `THIS WEEK`, `LAST WEEK`, then the month (`NOVEMBER`, `NOVEMBER 2025` for older years), with no slot counts or `LIVE REEL`; the header row adds only what the bar lacks (`12:18`, `MON 16:40`, `29 NOV`).
6. **Typography & Tone:** **Geist Sans** for body copy and answers (calm warm titanium `#D2D1CB` in Dark Mode), **Geist Mono** for short uppercase labels/readouts (`FieldNote` stays sentence-case sans), **Exo 2** tabular figures for slot numerals and totals. Reserve `Op1RecessedText` for stamped metal surfaces (`K·01`, `ENG`, numerals, day dividers) — keep dynamic headers and icons flat.
7. **Navigation Structure:**
   - **3-Key Icon-Only Keybed (`Active Style B`):** `Stream`, `Vault`, `Ask` (`contentDescription` = tab name); active pill lights only its icon stroke and `6 dp` pinpoint dot. Hides while the IME keyboard is open.
   - **Header & Local Engine:** Inlaid OLED (panel or strip, switchable) paired with a circular `54 dp` `ENG` hardware key (morphs into `×` inside Local Engine); `ENG → 01 DISPLAY` exposes Header Readout (`panel` / `strip`) and Chassis Finish (`system` / `light` / `dark`).
   - **Ask Transcript (ADR 0011):** Right-aligned filled blue query slips (no `YOU` label; one `HH:mm` time rule per burst) and full-width Kist reply panels holding plain-text grounded answers (inline `[MEM·XXX]` tokens stripped on display, retained in storage) over one footer line (cited `MEM` codes, model + total time like `GEMMA 4 E2B · 3,3 s`, orange `+ SAVE` key), `+ NEW` multi-turn bar (`ask_session.json`), and live step timeline while working. Never render chat bubbles, avatars, or typing dots.

## v1 Scope & Formatting Rules

- **NO voice/microphone button** anywhere in v1 (hold-to-talk is explicitly out of scope).
- **NO cloud backup/sync UI** anywhere in v1. The encrypted backup file (Local Engine → Backup, ADR 0014) is a local export the user saves through the system picker; Kist never talks to a cloud service or syncs.
- **European & Metric Standards Everywhere:**
  - Dates: ISO 8601 (`YYYY-MM-DD`, e.g., `2026-12-16`).
  - Times: 24-hour (`HH:mm`, e.g., `20:15`).
  - Numbers & currencies: Comma decimal separator (`1,6 GB`, `48,4 MB`, `€ 649,00`).
