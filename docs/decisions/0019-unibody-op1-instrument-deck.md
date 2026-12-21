# ADR 0019 — Unibody K·01 OP-1 Neumorphic Instrument Deck & Unified OLED Language

- **Date:** 2026-12-18
- **Status:** Superseded by [ADR 0027](0027-index-interface.md) (2026-12-21); was Accepted *(supersedes ADR 0018 and updates ADR 0012)*

## Context

After shipping the K.01 instrument layout (ADR 0012) and segment LCD header (ADR 0018), daily use on the Pixel 7 Pro exposed several visual and ergonomic gaps:

1. **Fragmented chrome:** Stacking separate boxed bands, a full-bleed black header touching dark canvas, a generic rounded Material 3 inspector drawer, and flat filled keycaps broke the feeling of one cohesive Teenage Engineering–inspired hardware instrument.
2. **Mixed display typography:** The main header and inspector used seven-segment digits (`SegmentText`) while Local Engine, Lock Screen, and Share Sheet used `5×7` dot-matrix (`DotMatrixText`), and body copy used stock Android Roboto alongside Geist Mono and Exo 2.
3. **Uneven memory rhythm & glaring dark ink:** Tickets stacked an extra event strip + raw PDF filename + multi-line body, producing tall irregular rows beside short 1-line notes; wrapped Vault tag chips misaligned left and inflated card height; `#EDEBE6` body ink on dark tiles caused OLED glare.
4. **No in-app finish switch:** Users who wanted to test or use the Light OP-1 Field Matte Stone finish on a dark-mode phone could not override the Android system theme.

## Decision

1. **Unibody Anodized Shell & Modular Seam Grid (`Op1Deck.kt`):**
   - Wrap the main app, Memory Inspector, Local Engine, and Lock Screen in one continuous bead-blasted anodized chassis (`op1MicroGrain`, pre-baked `128×128 px` GPU-tiled `BitmapShader`) with a milled CNC recessed bevel (`op1RecessedBezel`) framing a single unbroken `1,5 dp` black modular seam grid (`Op1SeamWidth`).
   - Flank the main shell, Local Engine, and Lock Screen with the right-hand aluminum rail (`Op1UnibodySideRail`): top drilled pinhole (pulses signal orange while AI/OCR works), 25 etched ruler ticks illuminated directly on the active tick as you scroll (read inside the Canvas draw phase via `() -> Float` so scrolling causes zero recomposition), and recessed vertical `K·01` chassis text.
   - Reserve pitch-black `#050506` strictly for inlaid glass OLED displays (`op1OledGlass`: faint top sheen + whisper scanlines + `1 dp` glass rim); day dividers, empty reel trays (GPU-tiled micro-dots via `drawWithCache`), and media wells stay matte anodized tones so OLEDs never bleed into black backgrounds.

2. **Tactile Matte PBT Neumorphic Controls & Hardware Haptics (`Op1Deck.kt`, `KistHaptics.kt`):**
   - Replace full-colour-wash buttons with velvety matte OP-1 Field neumorphic caps (`neumorphicCap`): subtle machined keyhole recess moat around the base, soft feathered top-left light bloom and diffused bottom-right cast shadow, whisper-soft radial concave finger dish, subtle PBT micro-grain, directional `1,5 dp` `translationY` press travel, and Pixel LRA haptics (`KistHaptics`).
   - **Icon-only 3-key bottom keybed (`Active Style B`):** `Stream`, `Vault`, `Ask` use raised matte stadium pills; the active tab lights only its icon stroke and `6 dp` pinpoint dot in its function colour (zero whole-button glow wash). The keybed hides automatically while the IME soft keyboard is open so the expanded composer sits flush above the keyboard.
   - **Auto-expanding OLED terminal composers (`Op1OledTextField`):** All three OLED composers (Stream, Vault, Ask) render a blinking terminal block cursor (`█`) in the tab’s accent colour, dismiss focus when tapping anywhere outside the composer row (`dismissFocusOnTapOutside`), and sweep their bottom hairline meter smoothly while busy (`FIND…` in Vault, `RECALL` in Ask). Focusing Stream folds `CAM` / `IMG` / `DOC` (`1,05 dp` hairline icons) into a compact `+` key and expands the composer to full width.

3. **Unified `5×7` Dot-Matrix OLEDs & `3×3` Memory Matrix:**
   - Standardize every OLED window (main header, Memory Inspector, Local Engine, Lock Screen) on `5×7` dot-matrix hero numerals/titles (`DotMatrixText`, with dim ghost leading zeros on counters) paired with `Geist Mono` telemetry and a calm 1 Hz breathing clock `:`.
   - Big-panel OLED places `MEM` + `5×7` counter on the left, clean negative space in the center, date/clock + mode + `AI OCR GPS LOCK` on the right, and a bottom row with a mode-coloured ticker bar, `basicMarquee` scrolling text, and Kist's compact `13 dp` **`3×3` OLED Memory Matrix** tucked bottom-right (stepping with scroll in Stream, sweeping in Vault, shimmering in Ask, and highlighting the memory's compartment in the Inspector).
   - Pair the top OLED with a physical circular extruded `ENG` key on the right (`54 dp` slot); opening Local Engine swaps `ENG` for a circular `×` close key in the exact same position.

4. **Uniform `80 dp` Unified-Plate Memory Slots & Calmer Inspector (`FieldIndexCards.kt`, `MemoryInspectorSheet.kt`):**
   - Lock Stream and Vault memory slots to a uniform **`80 dp`** modular rack height (`80 × 80 dp` full-bleed 1:1 square photo slides with `0,5 dp` inner glass hairline).
   - Join the `52 dp` bead-blasted numeral bay and smooth content area into **one continuous anodized plate** (`op1TopCatchlight`) separated internally by an inset CNC-milled vertical groove (`10 dp` top & bottom gap); keep the numeral bay clean with only the deeply recessed `Exo 2` numeral (`Op1RecessedText(deep = true)`) dead-centered vertically (Spaces are identified cleanly by the coloured Space label in the slot header row).
   - Move ticket/upcoming event indicators into a compact inline OLED pill (`[● YYYY-MM-DD HH:mm · DAY]`) inside the header row (zero extra vertical row); lead PDF/ticket cards with the user's note when present; drop orange processing outlines around tiles; pin Vault tags to a single flush-left bottom footer strip (`SlotTagStrip`).
   - Render filed Space codes with subtle Space colour identity (keeping `INBOX` neutral), receipt store names in `15 sp` Geist Sans Medium with `ledGreen` totals and `12,5 sp` Geist Sans subtitles, AI-captioned photo slots with `· AI`, and places with a green-pinned `◎`.
   - Unify `MemoryInspectorSheet` into the same seam-framed chassis with flush edge-to-edge OLED and hero photo, calm separated `● AI` insight module (`dedupeSummaryEcho` trims repeated LLM clauses), flush spec rows (`01 SPACE`, `02 TYPE`, `03 DETAILS`), and pinned OP-1 neumorphic action keys.

5. **Typography, Warm Titanium Ink & Chassis Finish Override (`Theme.kt`, `LocalEngineSheet.kt`):**
   - Bundle **Geist Sans** (`app/src/main/res/font/geist_sans.ttf`, SIL OFL 1.1, `third_party/fonts/geist-sans/OFL.txt`) for body copy alongside **Geist Mono** (labels/telemetry) and **Exo 2** (slot numbers/totals) — zero third-party Gradle dependencies added.
   - Soften Dark Mode reading ink from `#EDEBE6` to calm warm titanium `#D2D1CB` while keeping bright `#EDEBE6` inside pitch-black OLED glass windows.
   - Add a persisted `SYSTEM` / `LIGHT` / `DARK` **Chassis Finish** override (`ThemeMode`, `kist_ui` prefs, backed up via ADR 0014) in `ENG → 01 DISPLAY` that live-syncs Android edge-to-edge system bar icon contrast.

## Consequences

- Every screen (`Stream`, `Vault`, `Ask`, `MemoryInspectorSheet`, `LocalEngineSheet`, `LockScreen`) shares one physical OP-1 K·01 hardware shell, one OLED display family (`5×7` dot-matrix + `Geist Mono`), and one matte neumorphic button language.
- UI tests and `:baselineprofile` target the icon-only navigation and save keys by `contentDescription` (`"Stream"`, `"Vault"`, `"Ask"`, `"Save memory"`).
- `just seed-demo` / `just deploy-demo` (debug-only `app/src/debug/` source set) seeds 50 realistic memories into `Kist Dev` for visual verification without shipping any demo data in release builds.
