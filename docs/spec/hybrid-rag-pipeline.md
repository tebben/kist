# Hybrid RAG & Recall Pipeline (`:core:engine`)

## 1. Ingestion & Enrichment Flow

```text
User / Share Sheet ──▶ Insert raw_memories + copy media (< 100 ms)
                           │
                           ▼ (async WorkManager: EnrichmentWorker)
                       EXIF Reader (date, time, GPS)
                           │
            ┌──────────────┴──────────────┐
       Receipt/Text Img               Photo / Text
            ▼                             ▼
        OcrEngine (PaddleOCR)         LlmEngine vision/caption (optional)
            └──────────────┬──────────────┘
                           ▼
            Structured summary + tags + Space hint
                           ▼
            EmbeddingEngine (256-dim float vector)
                           ▼
            Upsert derived_enrichments + memory_vectors + memory_fts (FTS4)
```

Enrichment runs in two passes (ADR 0007) so the mutually exclusive heavy models swap once per batch:

1. **Index pass:** `OcrEngine` (receipts) → deterministic `ReceiptFactExtractor` facts → embedding `SpaceClassifier` → `EmbeddingEngine` → status `INDEXED` / `OCR_INDEXED`. Results are searchable immediately.
2. **AI pass (only when a Gemma 4 bundle is installed & selected):** `MemoryLlmEnricher` runs `describeImage` for photos, then one `generate` call returning `SUMMARY / TAGS / SPACE` lines. Summary + caption go to `derived_enrichments.summary`, tags merge into `tags_json`, an LLM-chosen existing Space overrides the embedding route unless the user locked it, and status becomes `LLM_INDEXED`. Raw memories and receipt `structured_facts` are never modified.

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
4. **Grounded Answer Synthesis:**
   - `GroundedPromptBuilder` formats `Today: YYYY-MM-DD`, computed date hints, and `[MEM·XXX]` evidence blocks.
   - `LlmEngine.generate(...)` writes a 1–3 sentence grounded answer citing `[MEM·XXX]` (`DelegatingLlmEngine` → `LiteRtLmEngine` running Gemma 4 E2B/E4B, ADR 0007). Output is cleaned by `LlmEnrichmentParser.cleanModelText`; if no generative model is installed or the reply is blank, deterministic extractive synthesis returns the exact grounded snippet + citation cleanly.
5. **Citation Resolution (`CitationParser`):**
   - Parses `[MEM·XXX]` tokens in order, maps them back to `MemoryRecord`s, and returns `AskResult` with tappable `SourceCitation` Evidence Cards.
