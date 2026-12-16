# Field Index UI & Scope Rules

Full visual token table lives in [docs/design/field-index.md](../design/field-index.md). Every UI change must uphold these guardrails:

## Visual Rules

1. **Uniform `1.dp` Hairline Borders Only:** Never add thick colored left-border stripes (`3–4.dp`) on cards. Identify Spaces cleanly using a small `6.dp` colored square/dot + uppercase monospace Space label inside the card header row.
2. **Balanced Instrument Density:** Target clean, breathable rhythm (`18.dp` screen margin, `10.dp` card list spacing, `14.dp`/`12.dp` card padding, `8–10.dp` card corner radius).
3. **Card Silhouettes by Memory Type:**
   - **Photo (`MemoryKind.PHOTO`):** Contact-sheet image crop + stamped monospace EXIF row (`MEM·014 · 2026-07-14 20:15 · NAPOLI, IT`).
   - **Receipt (`MemoryKind.RECEIPT`):** Tabular monospace line (`COOLBLUE — SIEMENS SN65ZX49CE` / `€ 649,00`), warranty metadata, and perforated sawtooth bottom edge.
   - **Fact (`MemoryKind.FACT`):** Ruled header line (`MEM·008 · FACT · 2026-02-08`) with crisp body copy.
4. **Navigation Structure:**
   - **3-Tab Bottom Nav ONLY:** `Stream`, `Vault`, `Ask`.
   - **Top-Bar Hardware Pill:** `● LOCAL · GEMMA 4` (or active model status) opens the full-height **Local Engine** sheet.
   - **Ask Transcript (ADR 0011):** Right-aligned hairline query slips (`YOU · HH:mm`) and full-width Kist reply panels (`KIST · <MODEL>` + status LED) holding grounded answer text with monospace `[MEM·XXX]` stamps, tappable evidence rows (`↗`), step timings, and the live step timeline while working. Never render WhatsApp-style rounded chat bubbles, avatars, or typing dots.

## v1 Scope & Formatting Rules

- **NO voice/microphone button** anywhere in v1 (hold-to-talk is explicitly out of scope).
- **NO cloud backup/sync UI** anywhere in v1 (Proton / one-way export is out of scope for v1).
- **European & Metric Standards Everywhere:**
  - Dates: ISO 8601 (`YYYY-MM-DD`, e.g., `2026-12-16`).
  - Times: 24-hour (`HH:mm`, e.g., `20:15`).
  - Numbers & currencies: Comma decimal separator (`1,6 GB`, `48,4 MB`, `€ 649,00`).
