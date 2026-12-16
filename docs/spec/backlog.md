# Kist Feature Backlog & Ideas

Unscheduled feature ideas and UX improvements live here until prioritized and moved into [roadmap.md](roadmap.md).
Any item promoted to active implementation must preserve Kist's FOSS/offline invariants ([docs/rules/foss-and-offline-invariants.md](../rules/foss-and-offline-invariants.md)) and record an ADR in `docs/decisions/` before adding external dependencies.

---

## Ideas

### App Lock (Biometric & Device Credential)
- Protect Kist on launch and resume using Android's native biometric and device-credential authentication (fingerprint, face unlock, or device PIN/pattern/passcode).
- Use the platform `android.hardware.biometrics.BiometricPrompt` (available natively from API 29+, matching `minSdk = 29`) to stay within Kist's dependency diet, or evaluate `androidx.biometric` via an ADR if backward-compat UX helpers are needed.
- **Default behavior:** Enabled by default in release builds (`!BuildConfig.DEBUG`) and disabled in debug builds so ADB/dev testing stays unobstructed, with a toggle in **Local Engine** (or app settings) to adjust lock timeout / preference.

### Expanded Android Share & Text-Selection Intake
- *Current baseline:* `MainActivity` already receives single `ACTION_SEND` (`text/plain`, `image/*`) intents and pre-fills the **Stream** composer.
- Expand OS-wide capture so moving content into Kist from any app takes minimal taps:
  - Add an `ACTION_PROCESS_TEXT` activity filter so highlighting text anywhere on Android offers a direct **Save to Kist** action in the floating text-selection toolbar.
  - Support `ACTION_SEND_MULTIPLE` for batch-sharing multiple photos or receipts at once.
  - Combine `EXTRA_SUBJECT` + `EXTRA_TEXT` cleanly when sharing web links or notes.
  - Optionally support a lightweight quick-save Share Sheet / dialog flow that writes to `raw_memories` (`< 100 ms`) and returns immediately to the previous app.

### On-Device Calendar Sync & Previous-Day Entry Generator
- Optional read-only integration with the phone's local `CalendarContract` content provider (`READ_CALENDAR` runtime permission, 100% local/offline across any calendar synced on the device).
- Generate a structured daily recap memory for the previous day (`YYYY-MM-DD`, 24-hour `HH:mm` schedule, event titles, and locations) — triggered manually or scheduled via `WorkManager`.
- Store generated daily entries cleanly without mutating user-written `raw_memories` or adding cloud calendar APIs.

### First-Run Placeholders & Onboarding Cards
- Show lightweight Field Index placeholder cards when Kist opens for the first time (empty vault) illustrating Fact, Photo, and Receipt silhouettes, quick-capture tips, and sample **Ask** prompts.
- Dismiss automatically once the user dismisses them or captures their first real memory (never polluting `raw_memories` or search/RAG indexes).
