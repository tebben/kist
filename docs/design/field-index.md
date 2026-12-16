# Field Index Visual Spec (`:app`)

Visual aesthetic inspired by Dieter Rams / Teenage Engineering pocket instruments paired with a physical index-card & receipt cabinet.

## 1. Color Tokens

| Token | Matte Stone (Light) | Anodized Graphite (Dark) | Role |
| :--- | :--- | :--- | :--- |
| `canvas` | `#F0EEE9` | `#121315` | Screen background |
| `card` | `#FAF9F6` | `#1B1D20` | Memory cards, answer evidence cards, engine cards |
| `recessed` | `#E6E3DC` | `#25282D` | Capture composer, search field, tag chips |
| `ink` | `#141413` | `#F2F0EB` | Primary headings & copy |
| `muted` | `#62605A` | `#9699A0` | Monospace metadata, secondary labels |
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
- **Typography:** Sans Bold/Regular for titles and body copy; `FontFamily.Monospace` for `MEM·XXX` IDs, ISO 8601 dates (`YYYY-MM-DD`), 24-hour times (`HH:mm`), decimal-comma sizes/prices (`1,6 GB`, `€ 649,00`), and Space labels
