# ADR 0015 — EmbeddingGemma 2 as an Experimental Search Model (Photo Vectors, Long Context)

- **Date:** 2026-12-16
- **Status:** Accepted (experimental; EmbeddingGemma 300M stays the default)

## Context

Kist finds a photo only through words: the user's note, the Gemma caption and OCR text. When the caption misses
what is in the picture, meaning search misses it too. EmbeddingGemma 300M (ADR 0005) also reads only its first
512 tokens (about 350 words), so the tail of long notes and PDFs never reaches the vector.

Google released **EmbeddingGemma 2** on 2026-10-06 (Apache 2.0). It maps text, images, audio and video into one
768-dim space (Matryoshka 768/512/256/128), reads up to 8 192 tokens, and runs on LiteRT-LM, the runtime Kist
already ships for Gemma 4 (ADR 0007). On MTEB Multilingual it is level with version 1 overall (61,4 vs 61,1) but
slightly lower on retrieval (60,8 vs 62,5). Its Dutch quality and its speed on a Tensor G3 are unknown.

Sources: [Google blog](https://blog.google/innovation-and-ai/technology/developers-tools/embeddinggemma-2/),
[LiteRT-LM embedding guide](https://developers.google.com/edge/litert-lm/embedding_models),
[Google Developers blog](https://developers.googleblog.com/google-ai-edge-with-embeddinggemma-2/),
[model files](https://huggingface.co/litert-community/embeddinggemma-2-text-vision-440m-litert-lm).

## Decision

1. **Selectable, experimental.** EmbeddingGemma 2 is a second model in Local Engine → *Semantic search*, badge
   `EXPERIMENTAL`, downloaded or imported like any model. EmbeddingGemma 300M stays first in the catalog and the
   default; the selected model serves Vault, Ask, Space routing and echo checks (`DelegatingEmbeddingEngine`).
2. **Bundle.** `litert-community/embeddinggemma-2-text-vision-440m-litert-lm`, file
   `embeddinggemma-2-text-vision-440m.litertlm` (388 MB, CPU/GPU, int4/int8). The text+vision bundle leaves out the
   audio encoder Kist has no use for. No new dependency: `litertlm-android` 0.19.1 already has `EmbeddingEngine`.
   GPU first, CPU fallback. Memory tier WARM.
3. **Vectors per model (schema v8).** `memory_vectors` is keyed `(memory_id, model_id, kind)` with `kind` `TEXT` or
   `IMAGE`. Switching models never overwrites the other model's vectors, so the two can be compared and switching
   back is free. Migration keeps every existing vector as a `TEXT` row.
4. **Photo vectors.** With a model that reads images, enrichment also embeds each image's pixels (JPEG, long side
   1 024 px) into an `IMAGE` vector, once per model. Search fuses photo hits as a **third RRF list by rank**, not by
   cosine, because text-to-image similarities run lower than text-to-text ones. `PhotoHitFilter` keeps a photo
   only above 0,10 and within 0,06 of the best photo, at most 8, so one good match does not drag every photo
   along. These thresholds are guesses until measured on the phone. Vault shows a `PIX` tag on photo matches.
5. **Longer context.** Text goes in with the version 2 task prompts (`task: search result | text:` /
   `task: search query | text:`), clipped to about 13 000 characters with `maxInputLength = 4 096` tokens (about
   3 000 words): half the model's window, because attention cost grows with the square of the length and indexing
   runs on the phone. Too long for the runtime anyway: one retry on the first half.
6. **Update search vectors.** A new embed-only pass fills what the selected model is missing from stored text and
   media, without OCR or the LLM. After a switch this takes minutes instead of a full **Re-index vault**.
7. **Kist Dev compare.** Debug builds show *Search compare* under the search models: one query embedded by every
   installed model, each ranked against its own vectors, with raw scores and the photos the filter would drop.
   The non-selected model is loaded beside the selected one for the call and unloaded after
   (`DefaultModelLifecycleManager.withSideLoaded`), without changing the selection.

Captions stay: word search, Ask answers and the Inspector still need words.

Rejected alternatives:
- **Switch the default now:** text retrieval is slightly worse on paper and nothing is measured on Dutch notes.
- **One joint text+image vector per photo:** a single vector cannot be scored separately, so a weak caption and a
  strong image (or the reverse) blur together; separate vectors also let FTS-only and text-only paths stay as they are.
- **Mix photo and text cosines in one list:** photos would always rank below text hits.
- **Full 8 192-token context:** roughly four times the attention cost of 4 096 for the few memories that long.
- **Harrier-OSS-v1-0.6B (MIT):** better multilingual text retrieval, but text only, 512 tokens, a query
  instruction prefix and a different LiteRT API. Worth a later comparison for text; it does not solve photos.

## Consequences

- Vectors of both models can live in the database: about 3 KB per memory (plus 3 KB per photo) for version 2.
  Deleting a memory removes all of them (cascade). Backups carry them like any derived table.
- With version 2 selected, memories it has not embedded yet are found by words only until **Update search
  vectors** runs; Local Engine shows the count.
- Switch the default only if the compare view shows a clear win on the owner's own photos and Dutch and English
  questions. Then decide whether to drop version 1, and tune the photo thresholds.
