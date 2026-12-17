# ADR 0016 — EmbeddingGemma 2 as Default Search Model (Photo Vectors, Long Context)

- **Date:** 2026-12-16 (promoted to default and EmbeddingGemma 300M removed: 2026-12-17)
- **Status:** Accepted (replaces EmbeddingGemma 300M from ADR 0005)

## Context

Kist previously found photos only through words: the user's note, the Gemma caption, and OCR text. When the caption
missed what was in the picture, meaning search missed it too. EmbeddingGemma 300M (ADR 0005) also read only its first
512 tokens (about 350 words), so the tail of long notes and PDFs never reached the vector.

Google released **EmbeddingGemma 2** on 2026-10-06 (Apache 2.0). It maps text and images into one 768-dim space
(Matryoshka 768/512/256/128), reads up to 8 192 tokens, and runs on LiteRT-LM, the runtime Kist already ships for
Gemma 4 (ADR 0007).

We initially shipped EmbeddingGemma 2 side by side with EmbeddingGemma 300M to measure Dutch quality, photo recall,
and speed on real hardware. An on-device A/B benchmark on a Pixel 7 Pro (`embeddinggemma-300m-q4` ONNX CPU vs
`embeddinggemma-2-text-vision-440m` LiteRT-LM GPU) settled the comparison:

- **Photo search (12 controlled photos × 36 EN/NL/missed-detail queries + 2 real vault photos):**
  - EmbeddingGemma 2 pixel vectors alone hit **100,0% Recall@1** (MRR `1,000`), including **12/12** visual details
    absent from captions (vs **58,3% R@1** for EmbeddingGemma 300M with captions).
- **Multilingual text retrieval (24 memories × 30 paraphrased NL, EN, and cross-lingual queries):**
  - Exact tie at **96,7% Recall@1 / 100,0% Recall@3 / 0,983 MRR** (100% NL→NL, 100% EN→EN, 90% NL↔EN).
- **Long-context retrieval (8 documents ~1 200 words, fact buried past 512 tokens):**
  - EmbeddingGemma 2: **100,0% R@1** (MRR `1,000`) vs EmbeddingGemma 300M: **87,5% R@1** (MRR `0,900`).
- **Cosine scale & calibration:**
  - EmbeddingGemma 2's cosine space sits higher than 300M's. With query prefix `task: search result | query: `
    (empirically wider margin `0,155` vs `0,138` and lower unrelated top-1 `0,612` vs `0,648` than
    `task: search query | text: `), true photo matches average `0,756` while wrong/unrelated photos average `0,602–0,612`.
  - `SemanticEchoGuard` (`0,88`) improved from **2/6** echoes caught (300M) to **6/6** with 0 false drops (EG2).
  - `EmbeddingSpaceClassifier` needs a `0,65` threshold for EG2 (retaining `0,18` for the keyword-hash fallback)
    so unrelated notes still fall back to Inbox.
- **On-device latency (Pixel 7 Pro):**
  - Load `13,3 s` (GPU), warm query `153 ms` median (vs `84 ms` on 300M), short doc `162 ms` (vs `156 ms`),
    long doc `1 723 ms` (vs `1 543 ms`), full-res phone photo `1,4–1,5 s`.

Sources: [Google blog](https://blog.google/innovation-and-ai/technology/developers-tools/embeddinggemma-2/),
[LiteRT-LM embedding guide](https://developers.google.com/edge/litert-lm/embedding_models),
[Google Developers blog](https://developers.googleblog.com/google-ai-edge-with-embeddinggemma-2/),
[model files](https://huggingface.co/litert-community/embeddinggemma-2-text-vision-440m-litert-lm).

## Decision

1. **Sole semantic search model.** EmbeddingGemma 2 replaces EmbeddingGemma 300M as the single `ModelRole.EMBEDDING`
   entry in `ModelCatalog` (`RECOMMENDED`). EmbeddingGemma 300M (`OnnxEmbeddingGemmaEngine`, `HfBpeTokenizer`,
   `JsonStreamReader`, and the temporary Kist Dev `SearchCompare` UI) is removed. On startup, `ModelFileStore`
   deletes any retired `embeddinggemma-300m-q4` directory on disk so upgrading devices reclaim ~208 MB automatically.
   ONNX Runtime stays in `:core:data` solely for PaddleOCR v5 Mobile (ADR 0006).
2. **Bundle.** `litert-community/embeddinggemma-2-text-vision-440m-litert-lm`, file
   `embeddinggemma-2-text-vision-440m.litertlm` (388 MB, CPU/GPU, int4/int8). The text+vision bundle leaves out the
   audio encoder Kist has no use for. No new dependency: `litertlm-android` 0.19.1 already has `EmbeddingEngine`.
   Runs on LiteRT-LM CPU (`Backend.CPU(4)` for both text and vision). Memory tier WARM.
   - **Amendment (2026-12-17):** Originally tried GPU first with CPU fallback. In `litertlm-android` `0.19.1`,
     `ml_drift_gpu_accelerator` stores a single process-global raw pointer to `LiteRtEnvironment` that is
     overwritten by whichever GPU engine initializes last and never cleared or ref-counted on `close()`. Running
     both EmbeddingGemma 2 (`WARM`) and Gemma 4 (`HEAVY`) on `Backend.GPU()` left that pointer dangling after
     Gemma 4 unloaded (2-minute idle eviction or `onTrimMemory`), crashing the next `embedImage()` call with
     `SIGSEGV` in `gpu_environment.cc`. Running EmbeddingGemma 2 on CPU keeps Gemma 4 as the sole LiteRT-LM GPU
     engine in the process and preserves `WARM` retention across Gemma 4 evictions.
3. **Vectors per model & kind (schema v8).** `memory_vectors` is keyed `(memory_id, model_id, kind)` with `kind`
   `TEXT` or `IMAGE`. Existing fallback or legacy vectors never collide with EmbeddingGemma 2 vectors.
4. **Photo vectors & calibrated filter.** Enrichment also embeds each image's pixels (JPEG, long side 1 024 px) into
   an `IMAGE` vector. Search fuses photo hits as a **third RRF list by rank**, not by cosine. `PhotoHitFilter` uses
   the Pixel-calibrated `MIN_SCORE = 0,66` and `MARGIN = 0,06` (max 8 hits) so unrelated queries are dropped while
   genuine photo matches stay in play. Vault shows a `PIX` tag on photo matches.
5. **Longer context & calibrated prompts.** Text uses `task: search result | query: ` for queries and
   `task: search result | text: ` for documents, clipped to about 13 000 characters with `maxInputLength = 4 096`
   tokens (about 3 000 words): half the model's window, because attention cost grows with the square of length.
   If the runtime still rejects an input as too long, retry once on the first half.
6. **Model-aware Space routing threshold.** `EmbeddingSpaceClassifier` uses `0,65` when EmbeddingGemma 2 is active
   and `0,18` when running on the keyword-hash fallback.
7. **Update search vectors.** An embed-only pass fills what EmbeddingGemma 2 is missing from stored text and media,
   without re-running OCR or the LLM, so upgrading an existing vault takes minutes instead of a full **Re-index vault**.

Captions stay: word search, Ask answers, and the Inspector still need words.

Rejected alternatives:
- **Keep EmbeddingGemma 300M alongside version 2:** maintaining two embedding runtimes, a custom BPE tokenizer, and a
  comparison UI added complexity with no quality win on Dutch or English text.
- **One joint text+image vector per photo:** a single vector cannot be scored separately, so a weak caption and a
  strong image (or the reverse) blur together.
- **Mix photo and text cosines in one list:** photos still score slightly below text hits (`~0,76` vs `~0,80`), so
  RRF by rank keeps visual matches competitive.
- **Full 8 192-token context:** roughly four times the attention cost of 4 096 for the few memories that long.

## Consequences

- About 3 KB per memory (plus 3 KB per photo) in `memory_vectors`. Deleting a memory removes all of them (cascade).
- Upgrading from an earlier Kist version automatically deletes cached `embeddinggemma-300m-q4` weights on disk; once
  EmbeddingGemma 2 is downloaded, Local Engine prompts to run **Update search vectors**.
- Cold model load is ~13 s on Pixel 7 Pro (vs ~5,5 s for 300M), mitigated by WARM retention and `prewarmAsk()`.
