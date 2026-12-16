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
            ┌──────────┬───┴──────┬───────────┐
          PHOTO    SCREENSHOT  DOCUMENT    RECEIPT
            └──────────┴───┬──────┘           ▼
                           ▼            ReceiptFactExtractor
              LlmEngine type-specific caption  │
              (optional; OCR text in prompt)   │
                           └─────────┬─────────┘
                                     ▼
            Structured summary + tags + Space hint
                           ▼
            EmbeddingEngine (256-dim float vector)
                           ▼
            Upsert derived_enrichments + memory_vectors + memory_fts (FTS4)
```

Enrichment runs in two passes (ADR 0007). PaddleOCR (warm tier) and the selected Gemma bundle stay loaded side by side:

1. **Index pass:** media SHA-256 + `MediaTextReader` (OCR on every image, text from PDF / `.txt` / `.md` files) → `MediaTypeDetector` (`derived_enrichments.media_type`, ADR 0009) → deterministic `ReceiptFactExtractor` facts for receipts → embedding `SpaceClassifier` → `EmbeddingEngine` → status `INDEXED` / `OCR_INDEXED`. Results are searchable immediately.
2. **AI pass (only when a Gemma 4 bundle is installed & selected):** `MemoryLlmEnricher` runs `describeImage` with a type-specific prompt (photo: one-sentence scene caption; screenshot: app/site and what it is about; document: kind, sender, subject; receipts are not captioned). Screenshot and document prompts include up to 800 characters of OCR text because the VLM sees a ≤ 1 024 px downscale and misreads small text. Then one `generate` call returning `SUMMARY / TAGS / SPACE` lines. When the user typed a note with an attachment, the note is given as context and the summary describes what the attachment adds instead of restating the note (the note is already in `raw_memories`); a summary that only repeats the note or caption is dropped, and when EmbeddingGemma is loaded `SemanticEchoGuard` also drops one that restates the note in another language (cosine ≥ `SemanticEchoGuard.THRESHOLD`, unless the summary adds a number). Captions, summaries and tags are written in the **Summary language** setting (`SummaryLanguage`: English by default, Auto, where the prompt tells Gemma to follow the note's language, else the text's, else English, or a fixed language from `SummaryLanguages`); raw text is never translated. The vector is embedded from `EmbeddingDocument`: note, file name, caption, AI summary, receipt facts, tags, and place once each, with OCR text last so the 512-token window keeps the short fields (pipeline v3). Summary + caption go to `derived_enrichments.summary`, tags merge into `tags_json`, an LLM-chosen existing Space overrides the embedding route unless the user locked it, and status becomes `LLM_INDEXED`. Raw memories and receipt `structured_facts` are never modified.

**Enrichment queue controls (roadmap 3.4).** The index pass always runs immediately. **Local Engine → Enrichment Queue** chooses when the AI pass runs (`EnrichmentQueue`, decisions in pure `EnrichmentQueuePolicy`):

- `IMMEDIATE` (default): right after capture/edit, inline.
- `CHARGING + IDLE`: deferred to `HeavyEnrichmentWorker` (unique work `kist-heavy-enrichment`, `requiresCharging` + `requiresDeviceIdle`). WorkManager stops it when the phone is unplugged or woken and re-runs it later; each run sweeps the whole backlog (`INDEXED` / `OCR_INDEXED`), including captures made mid-run. Switching back to `IMMEDIATE` releases a parked backlog as an unconstrained job.
- **Enrich pending now** runs both passes over the backlog in the app scope, ignoring the restriction.

## 2. Query & Grounded Answer Flow (`HybridRecallPipeline`)

1. **Dual Retrieval (scoped by optional `spaceId`):**
   - **Lexical (`FTS4`):** Sanitized prefix-token query (`term*`) against `memory_fts` (`MATCH`) capturing exact serials like `SN65ZX49CE` or specific names like `vongole` / `Da Michele`.
   - **Semantic (`Vector`):** Embed query with `EmbeddingEngine.embedQuery(query)` and score `memory_vectors` via exact cosine similarity (`HybridRanker.cosineSimilarity`).
2. **Reciprocal Rank Fusion (`RRF`, `k = 60`):**
   - Fuse lexical ranks and vector ranks deterministically: `score = sum(1.0 / (k + rank_1_based))`.
   - Select top `K = 5` `MemoryRecord` candidates.
3. **Deterministic Date & Age Enrichment (`DateMath`):**
   - Scan retrieved candidates for ISO dates (`YYYY-MM-DD`) when queries mention birthdays, age, *"how old"*, or *"when"*.
   - Compute `nextBirthday` and `turningAge` relative to injected `today: LocalDate` so small 2B–4B LLMs never guess calendar arithmetic.
4. **Exact Spending (`SpendingAnalyzer`, ADR 0010):**
   - Runs when the question has a spending verb (*hoeveel / how much / uitgegeven / spent*) **and** a scope: a period (*vorige maand*, *in november*, *2025*, *this week*), a store name found in the user's receipts, or an explicit *total*. "How much did the dishwasher cost?" has no scope and goes through normal retrieval.
   - Sums **every** matching receipt (`MemorySearchSource.listReceipts`, not just the top-K) from deterministic receipt facts (total in cents, date, store), per currency.
   - The result goes into the hint block with up to 10 cited receipts; the first 3 also lead the prompt evidence, and citation resolution covers all summed receipts. Without an LLM the extractive answer states the total with citations.
5. **Grounded Answer Synthesis:**
   - `GroundedPromptBuilder` formats `Today: YYYY-MM-DD`, computed date hints, and `[MEM·XXX]` evidence blocks.
   - `LlmEngine.generateInteractive(...)` writes a 1–3 sentence grounded answer, streamed to the Ask panel as it is written. It jumps ahead of background captioning: `LiteRtLmEngine` cancels a caption that is decoding, answers first, then re-runs the caption. Opening the Ask screen pre-loads EmbeddingGemma and the selected Gemma (`KistContainer.prewarmAsk`) so the first question does not wait for the weights. The answer cites `[MEM·XXX]` (`DelegatingLlmEngine` → `LiteRtLmEngine` running Gemma 4 E2B/E4B, ADR 0007). Output is cleaned by `LlmEnrichmentParser.cleanModelText`; if no generative model is installed or the reply is blank, deterministic extractive synthesis returns the exact grounded snippet + citation cleanly.
6. **Citation Resolution (`CitationParser`):**
   - Parses `[MEM·XXX]` tokens in order, maps them back to `MemoryRecord`s, and returns `AskResult` with tappable `SourceCitation` Evidence Cards.
