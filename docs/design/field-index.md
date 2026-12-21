# Field Index Visual Spec (`:app`)

> **Retired.** This describes the first Field Index and K·01 look, which is no longer in the app. The current interface is Index: see [ADR 0027](../decisions/0027-index-interface.md) and [the UI rules](../rules/ui-field-index.md). Kept as history.

> **Superseded by Unibody K·01 (ADR 0012 & ADR 0019):** layout, anodized unibody shell, matte neumorphic buttons, uniform `76 dp` slots, colours, Geist Sans / Geist Mono / Exo 2 typography, and OLED displays now follow [k01-concept.md](k01-concept.md). Only the brand mark notes below remain active here.

Visual aesthetic inspired by Dieter Rams / Teenage Engineering pocket instruments paired with a physical index-card & receipt cabinet.

## 1. Color Tokens

| Token | Matte Stone (Light) | Anodized Graphite (Dark) | Role |
| :--- | :--- | :--- | :--- |
| `canvas` | `#F0EEE9` | `#121315` | Screen background |
| `card` | `#FAF9F6` | `#1B1D20` | Memory cards, answer evidence cards, engine cards |
| `recessed` | `#E6E3DC` | `#25282D` | Capture composer, search field, tag chips |
| `ink` | `#141413` | `#F2F0EB` | Primary headings & copy |
| `muted` | `#5C5A55` | `#A0A0A7` | Monospace metadata, secondary labels |
| `border` | `#CCC8BE` | `#2F333A` | Uniform `1.dp` hairline borders |
| `signal` | `#E84C1E` | `#FF5A2A` | Primary capture/send action, active tab, `[MEM·XXX]` stamps |
| `onSignal` | `#FAF9F6` | `#121315` | Contrast foreground on `signal` |

### Space Swatch Palette (`SpaceColorPalette`, Inline `6.dp` Square Marker)

- `INBOX` (default): `#62605A`
- User-created Space swatches: `#E84C1E`, `#2B5B84`, `#2E6F4E`, `#B58318`, `#7B4B94`, `#62605A`

## 2. Density & Geometry

- **Screen Padding:** `18.dp` horizontal margins
- **List Gap:** `10.dp` vertical spacing between cards
- **Card Padding:** `14.dp` horizontal / `12.dp` vertical
- **Corner Radii:** `8.dp`–`10.dp` on cards, chips, and composer boxes
- **Borders:** Strictly uniform `1.dp` hairline border around every card (no colored left-border stripes)
- **Receipt Edge:** `PerforatedBottomShape` (`5.dp` sawtooth teeth) along the bottom edge of receipt cards
- **Recipe Holes / Document Corner:** `rememberBinderShape` (two `4.dp` half-round holes in the left edge of recipe slots) and `rememberDogEarShape` (`13.dp` folded top-right corner on document slots)
- **Typography:** Page headings (`headlineSmall`) and big numbers (`titleLarge`) in bundled **Exo 2** Light with tabular figures (`res/font/exo2.ttf`, SIL OFL 1.1 — see `third_party/fonts/exo2/OFL.txt`); labels and keys in bundled **Geist Mono** (`res/font/geist_mono.ttf`, SIL OFL 1.1 — see `third_party/fonts/geist-mono/OFL.txt`); headings, set **lowercase** for tab pages (`stream`, `vault`, `ask`) like TE hardware labels; Sans Bold/Regular for card titles and body copy; `FontFamily.Monospace` for `MEM·XXX` IDs, ISO 8601 dates (`YYYY-MM-DD`), 24-hour times (`HH:mm`), decimal-comma sizes/prices (`1,6 GB`, `€ 649,00`), and Space labels

## 3. Brand Mark

- **Mark:** a keepsake chest (*kist*) as an isometric line drawing, in the style of an instrument manual illustration: three faces, lid seam, two straps, and exactly one `signal` latch ("one memory"). Lines in `displayInk` on the near-black `display` tile; Kist Dev uses near-black lines on the orange tile. The widget and in-app marks still use the older 5×7 dot-matrix `K`.
- **Dot-matrix K pixel map** (widget and in-app mark; `#` lit, `*` signal, `.` unlit): `#...#` / `#..#.` / `#.#..` / `##...` / `#.#..` / `#..#.` / `#...*`
- **In-app:** `KistMarkTile` (`ui/components/KistIcons.kt`): `30.dp` dark display window (`#18191C`, launcher palette in both themes) with a `1.dp` `border` hairline and the mark at `60%` height, placed `10.dp` before the page heading in the Stream, Vault, and Ask headers (the heading names the current page, not the app).
- **Launcher:** adaptive icon with `#18191C` background, `ic_launcher_foreground.xml` (lit `#FAF9F6`, unlit `#2A2D33`, signal `#FF5A2A`), and `ic_launcher_monochrome.xml` for Android 13+ themed icons (lit + signal pixels only).
- **Rules:** no texture, wear, or gradients; orange stays a single pixel, never a fill.
