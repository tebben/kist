# Field Index UI & Scope Rules

Full visual and hardware spec lives in [docs/design/k01-concept.md](../design/k01-concept.md) (ADR 0012, ADR 0019). Every UI change must uphold these guardrails:

## Visual Rules

1. **Modular `1,5 dp` Seams — No Colored Left-Border Stripes:** Never add thick colored left-border stripes (`3–4 dp`) on cards or orange processing outlines around memory tiles. Separate modules cleanly with the unbroken `1,5 dp` `palette.seam` grid (`Op1SeamWidth`), and identify Spaces with the coloured Space label in the slot header row.
2. **Unibody K·01 Hardware Shell (ADR 0019):** Continuous bead-blasted anodized chassis (`op1MicroGrain`), CNC recessed seam bevel (`op1RecessedBezel`), right-hand `K·01` rail with ruler-locked illuminated ticks (`Op1UnibodySideRail`), and velvety matte PBT neumorphic buttons (`neumorphicCap` with keyhole recess moat, radial dish, `1,5 dp` press travel, and `KistHaptics` — no full-button colour wash or glossy outlines).
3. **OLED Isolation & Display Language:** Reserve pitch-black `#050506` (`colors.display`) strictly for inlaid glass OLED windows (`op1OledGlass`). Every OLED window (main header, Memory Inspector, Local Engine, Lock Screen) uses **`5×7` dot-matrix hero numerals/titles** (`DotMatrixText`, dim leading zeros on counters) paired with **`Geist Mono`** telemetry, 1 Hz breathing `:`, and the bottom-right **`3×3` OLED Memory Matrix**.
4. **Colour = Function (ADR 0012):** orange `signal` capture/write + active work, yellow `find` search/Vault, blue `ask` recall + citations, green `ledGreen` engine ready + receipt totals, red `danger` delete only. Never use a function colour for decoration.
5. **Uniform `80 dp` Memory Slots:** Fixed `80 dp` height on Stream and Vault; one unified anodized plate with a subtle top catchlight, divided internally between the bead-blasted `52 dp` numeral bay and smooth content area by an inset CNC-milled vertical groove (`10 dp` top & bottom gap); clean numeral bay with only the deeply recessed `Exo 2` numeral centered vertically (`Op1RecessedText(deep = true)`); flush full-bleed `80 × 80 dp` square photos; inline OLED event pill (`[● YYYY-MM-DD HH:mm · DAY]`) inside the header row (no extra row); Vault tags pinned to a single flush-left bottom footer strip (`SlotTagStrip`). Relative dates up to 4 weeks, then `YYYY-MM-DD`.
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
