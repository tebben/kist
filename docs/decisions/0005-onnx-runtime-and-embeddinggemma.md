# ADR 0005 — ONNX Runtime Mobile & EmbeddingGemma 300M Pipeline

- **Date:** 2026-12-16
- **Status:** Partially superseded by [ADR 0016](0016-embeddinggemma-2-experimental-photo-search.md) (EmbeddingGemma 300M replaced by EmbeddingGemma 2 on LiteRT-LM; ONNX Runtime remains for PaddleOCR v5 Mobile)

## Context

Milestone 2.2 replaces the heuristic hash embedder with real multilingual on-device embeddings via `EmbeddingGemma 300M` (Matryoshka-truncated to 256 dimensions), and Milestone 2.3 introduces `PaddleOCR v5 Mobile` receipt OCR. Both models ship in ONNX format and must run locally on a **Google Pixel 8 Pro** (`arm64-v8a`, 12 GB RAM) under an F-Droid-compatible FOSS license without Google Play Services or cloud inference.

## Decision

1. **Shared ONNX Runtime (`com.microsoft.onnxruntime:onnxruntime-android:1.24.3`):**
   - Added strictly to `:core:data` (MIT license, zero Play Services blobs), keeping `:core:model` and `:core:engine` pure Kotlin JVM.
   - Loaded via filesystem path (`OrtEnvironment.getEnvironment().createSession(modelPath, opts)`) so ONNX Runtime maps sibling `.onnx_data` external weights automatically on ARM64 NEON CPU (`MatMulNBits` supported without NNAPI incompatibilities).
2. **Public Ungated Bundle (`onnx-community/embeddinggemma-300m-ONNX`):**
   - Uses `model_q4.onnx`, `model_q4.onnx_data`, and `tokenizer.json` with task prompt prefixes (`task: search result | query: ` and `title: none | text: `), truncating output vectors to 256 dimensions and re-normalizing to unit L2 length (`EmbeddingGemmaPostProcessor`).
3. **Pure-JVM Streaming JSON Pull-Parser & BPE Tokenizer (`JsonStreamReader` + `HfBpeTokenizer`):**
   - Avoids native Rust `tokenizers` JNI bloat and avoids allocating a multi-hundred-megabyte DOM tree when loading `tokenizer.json`.
   - Parses `added_tokens`, `normalizer`, `pre_tokenizer`, `post_processor` (`TemplateProcessing`), and `BPE` vocab/merges (both string and array merge formats) with UTF-8 `byte_fallback` directly in `:core:engine`.
4. **Vector-Space Isolation & Upgrade Tracking:**
   - `KistRepository.scoreAllVectors` filters by `v.model_id = ?` so heuristic hash vectors (`kist-local-hash-256d`) and EmbeddingGemma vectors (`embeddinggemma-300m-q4`) are never compared in the same cosine space before **Re-index vault** upgrades stored vectors.

## Consequences

- One MIT runtime powers both Milestone 2.2 embeddings and Milestone 2.3 PaddleOCR Mobile.
- `:core:engine` tokenizer and embedding math stay testable in `< 2 s` on the JVM.
- Switching between fallback and real embeddings prompts cleanly via **INDEX SYNC** inside **Local Engine** until **Re-index vault** completes.
