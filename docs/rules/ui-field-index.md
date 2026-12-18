# Field Index UI & Scope Rules

Full visual token table lives in [docs/design/field-index.md](../design/field-index.md). Every UI change must uphold these guardrails:

## Visual Rules

1. **Uniform `1.dp` Hairline Borders Only:** Never add thick colored left-border stripes (`3–4.dp`) on cards. Identify Spaces cleanly using a small `6.dp` colored square/dot + uppercase monospace Space label inside the card header row.
2. **K.01 Density (ADR 0012):** `12.dp` screen margin, `6.dp` slot gaps, `12.dp`/`10.dp` padding, `3–5.dp` slot corners, `8.dp` keys. The panel display is a full-bleed black band without corners (ADR 0018).
3. **Colour = Function (ADR 0012):** orange `signal` capture/write + working, yellow `find` search, blue `ask` recall + citations, green `ledGreen` engine ready, red `danger` delete only. Never use a function colour for decoration.
4. **Memory Slots:** `MEM` + number column (one size), hairline, all-caps meta line (`■ INBOX  3D AGO · PHOTO`), max 3 text lines, thumbnail / file tile on the right. Receipts keep the sawtooth edge, tickets the notched stub. Relative dates only up to 4 weeks, then `YYYY-MM-DD`.
5. **Labels vs. Sentences:** Caps Geist Mono (`labelSmall`) is for short labels and readouts only (about four words). A whole sentence of help text is sans, sentence case: `FieldNote` (`bodySmall`, 13.sp).
6. **Navigation Structure:**
   - **3-Key Keybed ONLY:** `Stream`, `Vault`, `Ask`; the active key fills with its function colour.
   - **Display Header (ADR 0018):** segment LCD, strip or panel (user setting), with seven-segment counter and the status words `AI OCR GPS LOCK`; tapping the status words opens the full-height **Local Engine** sheet; it shows the level meter while anything processes.
   - **Ask Transcript (ADR 0011):** Right-aligned filled blue query slips (no `YOU` label; one `HH:mm` time rule where a burst of questions starts) and full-width Kist reply panels holding plain-text grounded answers (inline `[MEM·XXX]` tokens stripped on display, retained in storage) over **one footer line**: the cited `MEM` codes (tap to open them as K.01 memory slots plus the `Q01` step timings), the model and total time (`GEMMA 4 E2B · 3,3 s`), and an orange `+ SAVE` key. The `KIST · WORKING` label with its LED shows only while a reply is being made, a `+ NEW` bar for multi-turn transcripts (`ask_session.json`), and the live step timeline while working. Never render WhatsApp-style rounded chat bubbles, avatars, or typing dots.

## v1 Scope & Formatting Rules

- **NO voice/microphone button** anywhere in v1 (hold-to-talk is explicitly out of scope).
- **NO cloud backup/sync UI** anywhere in v1. The encrypted backup file (Local Engine → Backup, ADR 0014) is a local export the user saves through the system picker; Kist never talks to a cloud service or syncs.
- **European & Metric Standards Everywhere:**
  - Dates: ISO 8601 (`YYYY-MM-DD`, e.g., `2026-12-16`).
  - Times: 24-hour (`HH:mm`, e.g., `20:15`).
  - Numbers & currencies: Comma decimal separator (`1,6 GB`, `48,4 MB`, `€ 649,00`).
