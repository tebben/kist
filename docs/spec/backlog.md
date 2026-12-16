# Kist Feature Backlog & Ideas

Unscheduled feature ideas and UX improvements live here until prioritized and moved into [roadmap.md](roadmap.md).
Any item promoted to active implementation must preserve Kist's FOSS/offline invariants ([docs/rules/foss-and-offline-invariants.md](../rules/foss-and-offline-invariants.md)) and record an ADR in `docs/decisions/` before adding external dependencies.

---

## Ideas

### Harrier-OSS-v1-0.6B for text search
- Microsoft's MIT-licensed multilingual embedder (about 100 languages, 626 MB `.tflite`) scores about 13% above EmbeddingGemma on multilingual retrieval. Text only, 512 tokens, needs a query instruction prefix and the plain LiteRT interpreter instead of LiteRT-LM. Worth adding to the ADR 0016 search compare if EmbeddingGemma 2 loses on Dutch text; it does not find photos.

### Warranty Reminders
- Combine the receipt purchase date with the extracted warranty term into an end date, list **Expiring soon** in Vault, and optionally post an on-device reminder a month before (WorkManager + local notification, no cloud).

### On-Device Calendar Sync & Previous-Day Entry Generator
- Optional read-only integration with the phone's local `CalendarContract` content provider (`READ_CALENDAR` runtime permission, 100% local/offline across any calendar synced on the device).
- Generate a structured daily recap memory for the previous day (`YYYY-MM-DD`, 24-hour `HH:mm` schedule, event titles, and locations) — triggered manually or scheduled via `WorkManager`.
- Store generated daily entries cleanly without mutating user-written `raw_memories` or adding cloud calendar APIs.

### First-Run Placeholders & Onboarding Cards
- Show lightweight Field Index placeholder cards when Kist opens for the first time (empty vault) illustrating Fact, Photo, and Receipt silhouettes, quick-capture tips, and sample **Ask** prompts.
- Dismiss automatically once the user dismisses them or captures their first real memory (never polluting `raw_memories` or search/RAG indexes).
