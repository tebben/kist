# K·01 — Unibody OP-1 Instrument Layout (ADR 0012, ADR 0019)

> **Retired.** This describes the K·01 instrument look, which is no longer in the app. The current interface is Index: see [ADR 0027](../decisions/0027-index-interface.md) and [the UI rules](../rules/ui-field-index.md). Kept as history.

Kist treats the phone as **one milled hardware instrument**: a bead-blasted anodized aluminum unibody chassis enclosing a single unbroken `1,5 dp` black modular seam grid — an inlaid pitch-black OLED glass window + `ENG` hardware button on top, uniform `80 dp` unified-plate memory rack slots in the middle, and a tactile OP-1 Field matte neumorphic deck + 3-key icon keybed at the bottom, flanked by a calibrated right-hand `K·01` aluminum rail.

## 1. Unibody shell & grid
- **Anodized chassis (`Op1Deck.kt`):** One continuous flat anodized shell (`#1B1C20` Dark Graphite / `#C8C7C0` Light OP-1 Field Stone) textured with a pre-baked `128×128 px` GPU-tiled bead-blasted micro-grain (`op1MicroGrain(0.036f)`).
- **CNC recessed cutout & modular seams:** A `1 dp` CNC recessed bevel (`op1RecessedBezel`) frames a single `1,5 dp` black seam container (`Op1SeamWidth`) running unbroken from the top OLED down to the bottom keybed. Every memory slot and day track bar closes underneath with its own `1,5 dp` `palette.seam` divider.
- **Right-hand `K·01` rail (`Op1UnibodySideRail`):** Top drilled pinhole (dark recess at rest, softly pulses signal orange while AI/OCR works), 25 etched calibration ticks where the active ruler tick illuminates directly in the current tab’s function colour as you scroll (read in the draw phase via `() -> Float`, zero recomposition), and recessed vertical `K·01` text at the bottom right.
- **OLED isolation:** Pitch-black `#050506` (`colors.display`) is reserved strictly for inlaid glass OLED windows (`op1OledGlass`: `1 dp` glass rim, faint top reflection, whisper-fine scanlines). Day track bars, media wells, and the empty reel tray (`op1ReelBackground`: GPU-tiled `0,65 dp` micro-dots) stay matte anodized tones so displays never bleed into dark backgrounds.

## 2. Colour = function & finishes
| Colour | Token | Means |
| --- | --- | --- |
| Orange `#FF5B1F` | `signal` | capture / write (Stream, save dot, `LIVE REEL` pip, `· AI` tag, inline event dot) and active work |
| Yellow `#FFC21A` | `find` | find (Vault, search hits, active filters, rank score blocks) |
| Blue `#4A8CFF` (`#2F74F0` light) | `ask` | ask / recall (Ask tab, query slips, citations) |
| Green `#36D07A` (`#248A4D` light) | `ledGreen` | local engine ready, receipt totals (`€ 34,85`), known places |
| Red `#FF4A5C` | `danger` | destructive actions only (delete) |

- **Finish override (`ThemeMode`):** Users can follow Android (`SYSTEM`) or force **Light** (OP-1 Field Matte Stone) / **Dark** (Anodized Graphite) in `ENG → 01 DISPLAY → CHASSIS FINISH`; persisted in `kist_ui` prefs, included in encrypted backups, and live-synced with edge-to-edge system bar icon contrast.
- **Calm reading ink:** Dark Mode reading copy uses warm titanium `#D2D1CB` (avoiding OLED pure-white glare), reserving crisp `#EDEBE6` strictly for inlaid OLED windows.

## 3. Buttons, iconography & recessed metal
- **Tactile OP-1 Field matte PBT buttons (`neumorphicCap`):** Low-contrast matte cap faces close to the surrounding tile tone (zero glossy plastic outlines or full-button colour wash), seated inside a subtle `1,2 dp` machined keyhole recess moat, lifted by broad velvety feathered top-left light blooms and diffused bottom-right shadows, a whisper-soft radial concave finger dish, faint PBT micro-grain, directional `1,5 dp` `translationY` press travel, and Pixel LRA haptics (`KistHaptics`).
- **3-key icon-only bottom keybed (`Active Style B`):** `Stream`, `Vault`, `Ask` raised stadium pills; the active tab lights only its icon stroke and `6 dp` pinpoint dot in its function colour. Automatically hides while the IME soft keyboard is open so the expanded composer lifts flush above the keyboard.
- **Technical line icons (`KistIcons.kt`):** `CameraGlyph`, `GalleryGlyph`, `FileGlyph` use refined `1,05 dp` hairline strokes (`1,15 dp` on `PlusGlyph`) at calm `80%` titanium ink.
- **Recessed metal text (`Op1RecessedText`):** Used selectively on stamped aluminum surfaces — deep recess (`deep = true`) on the left memory slot numerals (`050`, `049`, `048`), crisp standard recess on day track bars (`TODAY`, `YESTERDAY`, `ARCHIVE`), `K·01` on the side rail, and `ENG` on the engine key. Dynamic slot headers and bottom nav icons stay crisp and flat.

## 4. Typography
All three fonts are bundled locally under SIL OFL 1.1 (`third_party/fonts/`):
- **Geist Sans** (`res/font/geist_sans.ttf`): memory body copy (`14,5 sp / 21 sp`; short single-line Stream notes at `15,5 sp` Medium, multi-line notes with Medium first-line hierarchy) and grounded answers.
- **Geist Mono** (`res/font/geist_mono.ttf`): short uppercase labels, timestamps, meta rows, keys, and OLED telemetry.
- **Exo 2** (`res/font/exo2.ttf`, tabular figures): recessed slot numbers (`18 sp`), receipt totals, and page headings.
- **`5×7` Dot-Matrix (`DotMatrixText`):** Unified hero OLED display numeral/title style across the main header (`0050` with dim ghost leading zeros), Memory Inspector, Local Engine (`ENGINE`), and Lock Screen (`LOCKED`).

## 5. Header OLED, Stream composer & uniform `80 dp` slots
- **Top OLED (`Op1UnibodyHeader`) + circular `ENG` key (`54 dp`):**
  - Switchable between **Panel** (default) and compact **Strip** in `ENG → 01 DISPLAY` or by tapping the counter.
  - **Panel:** `MEM` (or `HITS` / `ASKED`) + `5×7` dot-matrix counter with dim leading zeros on the left, clean pitch-black negative space in the middle, ISO date + 1 Hz breathing `HH:mm` clock above the active mode word + `AI OCR GPS LOCK` status words on the right. Bottom row carries a `2 × 9 dp` mode-coloured bar, `basicMarquee` scrolling ticker (or live `ActivityMeter` while processing/searching), and Kist’s compact `13 dp` **`3×3` OLED Memory Matrix** tucked bottom-right (steps with scroll in Stream, sweeps in Vault, shimmers in Ask).
- **OLED terminal composers (`Op1OledTextField`):** All three bottom OLED inputs (Stream capture, Vault search, Ask question) use a hardware **blinking block cursor (`█`)** in the tab’s function colour, clear focus immediately when tapping anywhere outside the composer row (`dismissFocusOnTapOutside`), and sweep their bottom hairline meter smoothly while busy (`FIND…` in Vault, `RECALL` in Ask). Focusing the Stream composer folds `CAM`/`IMG`/`DOC` into `+` and expands the OLED to full multi-line width; attached media sits cleanly in an inline seam bay directly above the composer.
- **Uniform `80 dp` memory slots (`FieldIndexCards.kt`):**
  - **Unified machined plate:** The `52 dp` numeral bay and content area form one continuous anodized plate (`op1TopCatchlight`) divided internally by an inset CNC-milled vertical groove stopping `10 dp` short of top & bottom.
  - Left numeral bay: bead-blasted anodized finish (`op1MicroGrain`) right up to the inset vertical groove, with only the deeply recessed `Exo 2` numeral dead-centered vertically (no dot — Spaces are shown by the coloured Space label on the right; `ScoreBlocks` sit at the bottom on Vault search hits).
  - Content area: split header row (left = compact time, type, green-pinned `◎ PLACE`, `· AI` on AI-captioned photos, OR an inline compact OLED event pill `[● YYYY-MM-DD HH:mm · DAY]` for tickets/upcoming dates — zero extra row; right = Space code, subtly Space-tinted when filed and neutral grey for `INBOX`), vertically centered body (`maxLines = 2`, `14,5 sp / 20 sp`, `15,5 sp` Medium for short 1-line notes; PDF/ticket slots lead with the user’s note when present; receipts show `15 sp` Geist Sans Medium store name + green `Exo 2` total on the right + quiet `12,5 sp` Geist Sans subtitle), and on Vault cards a single flush-left bottom footer strip (`SlotTagStrip`: `#photo  #fiets  +2`).
  - Right `80 × 80 dp` square tile (when present): flush full-bleed 1:1 photo slide with a `0,5 dp` inner glass hairline, or a stamped anodized `FileTile` (`PDF` / `MD` / `TXT` with recessed extension label and top-right dog-ear fold on documents). Processing slots never show an orange box outline around the tile.
  - Day track bars (`Op1DayTrackBar`) group Stream into `TODAY · YYYY-MM-DD` (with a `4 dp` orange square pip + `LIVE REEL`), `YESTERDAY`, `THIS WEEK`, and `ARCHIVE · YYYY-MM`.

## 6. Memory Inspector, Local Engine & Lock Screen
- **Memory Inspector (`MemoryInspectorSheet`):** Machined anodized sheet (`18 dp` corners, bevel sheen, detent handle) wrapping one continuous `1,5 dp` seam grid with CNC recessed bezel: flush edge-to-edge `op1OledGlass()` readout (`MEM` + `5×7` dot-matrix counter with dim leading zeros, 1 Hz breathing capture time `:`, date, type/weekday, Space, and bottom-right `3×3` matrix highlighting the memory’s compartment) → full-bleed edge-to-edge hero photo (`FULL RES ↗` OLED badge) or file row → a failure strip (`READ FAILED`, reason, `↻ RE-INDEX`) only when the read failed → calm primary note + tight contrasting tag chips → separate recessed `● AI` insight module (`dedupeSummaryEcho` trims repeated LLM clauses) → spec block grouped what / when / where / how: paired half-width cells `01 SPACE | 02 TYPE` and `03 DATE | 04 EVENT` (a tapped cell opens its picker full width below, with RESET / NOT AN EVENT / UNDO / REMIND on the picker's first line), `05 PLACE` with the small map, `06 DETAILS` fold → pinned OP-1 neumorphic action deck (`edit`, `open ↗`, `+ cal`, `copy`, `del`).
- **Local Engine (`LocalEngineSheet`):** Full-height Unibody OP-1 rear service panel with anodized textured chassis, `K·01` side rail, flush `ENGINE` dot-matrix OLED header + `3×3` matrix, and a circular OP-1 `×` close key sitting in the exact `54 dp` position of `ENG`, above the collapsible numbered index (`01 DISPLAY` → `11 ARCHIVE INDEX`).
- **Lock Screen (`LockScreen`):** Full Unibody OP-1 shell + `K·01` side rail, inlaid `LOCKED` `5×7` dot-matrix OLED preserving the live `ActivityMeter` scanner + bottom-right `3×3` matrix, micro-dot empty tray with recessed biometric hint, and a wide tactile OP-1 neumorphic `unlock` key.
