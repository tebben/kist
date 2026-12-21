# Hybrid RAG & Recall Pipeline (`:core:engine`)

## 1. Ingestion & Enrichment Flow

```text
User / Share Sheet ──▶ Insert raw_memories + copy media (< 100 ms)
                           │
                           ▼ (async WorkManager: EnrichmentWorker)
                       EXIF Reader (date, time, GPS)
                           │
                           ▼ (images & files)
                       MediaTextReader: OCR every image; PDF text layer
                       (or page render + OCR); .txt/.md as UTF-8
                           │
                           ▼
                       MediaTypeDetector (EXIF + PNG + shape + text)
        ┌──────┬───────────┬──────┬──────────┬──────────┐
      PHOTO  SCREENSHOT  TICKET  RECIPE   DOCUMENT   RECEIPT
        └──────┴───────────┴──┬───┴──────────┘          ▼
                              ▼                   ReceiptFactExtractor
                LlmEngine type-specific caption         │
                (optional; OCR text in prompt)          │
                              └───────────┬─────────────┘
                                          ▼
                  Structured summary + tags + Space hint
                                          ▼
                  EmbeddingEngine (768-dim text + photo vectors, ADR 0016)
                                          ▼
                  Upsert derived_enrichments + memory_vectors + memory_fts (FTS4)
```

Enrichment runs in two passes (ADR 0007). PaddleOCR (warm tier) and the selected Gemma bundle stay loaded side by side:

1. **Index pass:** media SHA-256 + `MediaTextReader` (OCR on every image, text from PDF / `.txt` / `.md` files) → `MediaTypeDetector` (`derived_enrichments.media_type`, ADR 0009) → deterministic `ReceiptFactExtractor` facts for receipts (other memories get no `structured_facts`: the full note and OCR text are already indexed) → `EmbeddingSpaceClassifier` → `EmbeddingEngine` (768-dim `TEXT` vector, plus a 768-dim `IMAGE` pixel vector for photos up to `1 024 px` on the long side, ADR 0016) → status `INDEXED` / `OCR_INDEXED`. Results are searchable immediately.
2. **AI pass (only when a Gemma 4 bundle is installed & selected):** Captioned images (photo, screenshot, ticket, recipe, or document; receipts are not captioned) take **one** `describeImage` call with a type-specific caption rule that returns `CAPTION / TAGS / SPACE` lines (ADR 0025); they get no separate summary, so nothing rewords the caption. Non-photo prompts include up to 800 characters of OCR text because the VLM sees a ≤ 1 024 px downscale and misreads small text. Notes, files and receipts take one `generate` call returning `SUMMARY / TAGS / SPACE` lines. When the user typed a note with an attachment, the note is given as context and the summary describes what the attachment adds instead of restating the note (the note is already in `raw_memories`); a summary that only repeats the note, or rewords the caption in any word order (`AiSummaryText.paraphrases`: 80 % of its content words already in the caption, no new numbers), is dropped, and older stored rows are collapsed the same way when read; and when EmbeddingGemma 2 is loaded `SemanticEchoGuard` also drops one that restates the note or the caption in another language (cosine ≥ `SemanticEchoGuard.THRESHOLD`, unless the summary adds a number). Captions, summaries and tags are written in the **Summary language** setting (`SummaryLanguage`: English by default, Auto, where the on-device `LanguageDetector` picks the language of the note, else of the OCR/document text, else English, or a fixed language from `SummaryLanguages`). The chosen language is named at the top and bottom of the prompt, because Gemma E2B ignores "follow the note's language" in an English prompt; a summary that `LanguageDetector` clearly reads as another language gets one retry. `LanguageDetector` is pure Kotlin: script ranges for non-Latin scripts and function-word counts for Latin ones, so mixed Dutch/English notes follow whichever grammar dominates (ML Kit is closed source); raw text is never translated, and `NameSpellingGuard.restore` restores exact proper-noun spellings. `MemoryMarkdown.toPlainText` strips markdown syntax before FTS indexing and embedding (ADR 0015). The text vector is embedded from `EmbeddingDocument`: note, file name, caption, AI summary, receipt facts, tags, and place once each, with OCR text last so the `4 096`-token window (`~13 000` chars, ADR 0016) keeps the short fields. Summary + caption go to `derived_enrichments.summary`, tags merge into `tags_json`, an LLM-chosen existing Space overrides the embedding route unless the user locked it, and status becomes `LLM_INDEXED`. Raw memories and receipt `structured_facts` are never modified.

**Enrichment queue controls.** The index pass always runs immediately. **Local Engine → Enrichment Queue** chooses when the AI pass runs (`EnrichmentQueue`, decisions in pure `EnrichmentQueuePolicy`):

- `IMMEDIATE` (default): right after capture/edit, inline.
- `CHARGING + IDLE`: deferred to `HeavyEnrichmentWorker` (unique work `kist-heavy-enrichment`, `requiresCharging` + `requiresDeviceIdle`). WorkManager stops it when the phone is unplugged or woken and re-runs it later; each run sweeps the whole backlog (`INDEXED` / `OCR_INDEXED`), including captures made mid-run. Switching back to `IMMEDIATE` releases a parked backlog as an unconstrained job.
- **Enrich pending now** runs both passes over the backlog in the app scope, ignoring the restriction.

## 2. Query & Grounded Answer Flow (`HybridRecallPipeline`)

1. **Multi-turn Follow-up Context (ADR 0011):**
   - Active conversation turns persist in `ask_session.json` (resetting after 30 minutes idle).
   - `AskConversation.isFollowUp` checks short or referential follow-ups (EN/NL heuristics) and appends the previous question for retrieval (`AskConversation.retrievalQuery`) while carrying forward previously cited memory IDs (`AskConversation.carriedMemoryIds`).
2. **3-Way Retrieval (scoped by optional `spaceId`):**
   - **Lexical (`FTS4`):** Sanitized prefix-token query (`term*`) against `memory_fts` (`MATCH`), scored with `FtsRanker` (BM25-style via `matchinfo(memory_fts, 'pcnx')`), capturing exact serials like `SX74HY21CE` or specific names like `vongole` / `Da Michele`.
   - **Semantic text (`TEXT` vectors):** Embed query with `EmbeddingEngine.embedQuery(query)` and score `TEXT` rows in `memory_vectors` from the flat contiguous int8 cache (`FlatInt8VectorSet.scoreTopK`, ADR 0020; cosine error `< 0,002` vs exact float32 `HybridRanker.cosineSimilarity`).
   - **Semantic photo (`IMAGE` vectors, ADR 0016):** Score photo pixel vectors against `queryVector` and filter via `PhotoHitFilter` (`MIN_SCORE = 0,66`, `MARGIN = 0,06`, max 8 hits) so unrelated queries are dropped.
   - **Nearby (`NearbyPlaceSearch`, a boost, never a filter):** when the query names a place after a location cue (`near` / `around` / `in de buurt van` / `omgeving` in any casing; `in` / `at` / `bij` / `naar` only before a capitalised name), the name resolves offline to coordinates via `OfflinePlaceIndex.findByName` (GeoNames, plus Dutch/English exonyms such as *Den Haag* → *The Hague*) or via the user's own place labels (a geocoded *Leidschendam*). Among towns sharing a name, the one with the most of the user's memories within `10 km` wins; with none nearby nothing happens, so shop names (*bij de Lidl*) stay plain text. Memories within `10 km` (max 30), closest first, form a fourth ranked list. Memories inside known places (Home, Work) are never in it and known place names never resolve (ADR 0013). Memories without GPS keep their word and meaning ranks.
3. **Reciprocal Rank Fusion (`RRF`, `k = 60`):**
   - Fuse lexical, text-vector, photo-vector and nearby ranks deterministically (`HybridRanker.fuseReciprocalRank`): `score = sum(weight / (k + rank_1_based))`, weight `1,0` for every list (`NearbyPlaceSearch.FUSION_WEIGHT` for nearby). Vault hits lifted by distance show it after the place (`◎ LEIDSCHENDAM, NL · 6,2 KM`); Ask adds `[MEM·XXX] saved 6,2 km from Den Haag` hint lines so the model links nearby records to the place asked about.
   - Prepend any carried follow-up memories and select top `K = 5` `MemoryRecord` candidates.
4. **Deterministic Date & Age Enrichment (`DateMath`):**
   - When the question asks for a birthday or age (whole words only), `BirthDates` reads birth dates in any usual style from the candidates. A date counts only next to a birth word on the same line, because the model is told to trust the hint.
   - Compute `nextBirthday` and `turningAge` relative to injected `today: LocalDate` so small 2B–4B LLMs never guess calendar arithmetic.
   - **Event dates:** every evidence block lists the record's own dates as `Dates named: 2026-09-18 16:30 (Friday)` (`derived_enrichments.event_dates`, from `EventDateExtractor`; a time on one of the next 4 lines below a date, colon times only, is paired with it, as e-tickets split "Datum: Vr 18 sep 2026" and "Aanvang: 16:30"). For *when* questions (`TimeQuestion`) the hint block also gets `[MEM·XXX] date named in the record: … (Friday, 90 days ago); saved in Kist on …` for the top 3 dated records, and the prompt's `DATE_RULE` says the header date is the save date. The extractive fallback uses the first named date over the save date.
5. **Exact Spending (`SpendingAnalyzer`, ADR 0010):**
   - Runs when the question is about money (*uitgegeven / betaald / spent / paid*, or a bare *hoeveel heb ik …* naming a store with receipts) **and** has a scope: a period (*vorige maand*, *in november*, *2025*, *this week*), a store found in the user's receipts (initials count: *AH*), or an explicit *total*. "How much did the dishwasher cost?" and "Hoeveel kilometer heb ik deze maand gelopen?" go through normal retrieval.
   - The total is never wider than the question. A store without receipts (*bij Jumbo*) gives "no receipts found"; a topic (*aan boodschappen*) sums only receipts that mention it, and gives no total when none do.
   - Sums **every** matching receipt (`MemorySearchSource.listReceipts`, not just the top-K) from deterministic receipt facts (total in cents, date, store), per currency.
   - The result goes into the hint block with up to 10 cited receipts; the first 3 also lead the prompt evidence, and citation resolution covers all summed receipts. Without an LLM the extractive answer states the total with citations.
6. **Grounded Answer Synthesis:**
   - The question in the prompt (not the one shown to the person) takes the archive's spelling of accented names (`NameSpellingGuard.alignAccents`: "Volker" → "Völker", names only, so Dutch *één*/*een* is left alone); FTS already folds accents, the model does not.
   - The prompt has two turns. The **system turn** (`GroundedPromptBuilder.systemPrompt`, sent as LiteRT-LM's `systemInstruction`) frames the role and answer rules, language-neutral: the records are the user's own notes in any language, first-person words in them mean the user, answer the user in the second person and in the question's language, use only the records, give every relevant fact (what, where, who, when, amounts) and every activity when asked what was done, keep before/after as written, keep it short, cite `[MEM·XXX]`, copy names, use named dates, and re-read the records on follow-ups. The **user turn** (`buildPrompt`) carries data only: `Today: YYYY-MM-DD (Weekday), HH:mm` (time read through `KistClock` by the caller), the question, the last 3 conversation turns (`AskConversation.promptTurns`, capped at 360 chars each), computed date hints, `[MEM·XXX]` evidence blocks, a one-line second-person reminder (`CLOSING_REMINDER`; E2B otherwise mirrors "what did we do" with "We ate"), and the question again. A plain note shown in full drops its AI summary (the summary repeats the headline and a small model then skips the rest). Both turns together stay under `PROMPT_CHAR_BUDGET` (9 600 chars, about 3 200 tokens of the 4 096-token context): excerpts shrink to 300 chars, then the lowest-ranked records are dropped.
   - `LlmEngine.generateInteractive(...)` writes a grounded answer (one sentence for a simple fact, a few sentences or a short list for more), streamed to the Ask panel as it is written. It jumps ahead of background captioning: `LiteRtLmEngine` cancels a caption that is decoding, answers first, then re-runs the caption. Opening the Ask screen pre-loads EmbeddingGemma 2 and the selected Gemma (`KistContainer.prewarmAsk`) so the first question does not wait for the weights. The answer cites `[MEM·XXX]` (`DelegatingLlmEngine` → `LiteRtLmEngine` running Gemma 4 E2B/E4B, ADR 0007). Output is cleaned by `LlmEnrichmentParser.cleanModelText` followed by `NameSpellingGuard.restore` to keep exact proper-noun spellings; if no generative model is installed or the reply is blank, deterministic extractive synthesis returns the exact grounded snippet + citation cleanly.
   - **Places in the prompt:** a question that is nothing but an agenda or "what did I save" question may fill every place with its records. When a topic is named too, or for spending, the 2 best search hits keep their places; when no event matches the topic, the events are hints only.
7. **Citation Resolution (`CitationParser`):**
   - `normalize` rewrites the forms small models produce (`[MEM·002, MEM·005]`, `(MEM·004)`, `[MEM.4]`) as separate `[MEM·XXX]` stamps. An answer that cites nothing gets no source; Kist never guesses one.
   - Parses `[MEM·XXX]` tokens in order, maps them back to `MemoryRecord`s, and returns `AskResult` with tappable `SourceCitation` Evidence Cards.
