# ADR 0001 — Pure FOSS Kotlin + Jetpack Compose Stack

- **Date:** 2026-12-16
- **Status:** Accepted (embedding model superseded by [ADR 0016](0016-embeddinggemma-2-experimental-photo-search.md))

## Context

Kist is an Android-first personal memory archive running 100% locally without cloud dependencies. The target primary device is a **Google Pixel 8 Pro** (12 GB RAM, Tensor G3, `arm64-v8a`), and the app must remain FOSS and F-Droid friendly.

## Decision

1. **Application Stack:** Native **Kotlin + Jetpack Compose** (without Flutter or Rust/WASM UI layers) for direct Android hardware/lifecycle control, Camera/Gallery & Share Sheet integration (`ACTION_SEND`), and reliable `WorkManager` background enrichment.
2. **Local Model Stack (Milestone 2 runtime targets behind `:core:engine` interfaces):**
   - **LLM + Vision (`LlmEngine`):** Google **LiteRT-LM** (`litertlm-android`, Apache 2.0) running **Gemma 4 E2B / E4B** (Apache 2.0) on GPU/CPU/Vulkan.
   - **Multilingual Embeddings (`EmbeddingEngine`):** **EmbeddingGemma 300M** (open weights, Matryoshka truncated to 256 dimensions for compact SQLite vector storage).
   - **Receipt & Document OCR (`OcrEngine`):** **PaddleOCR Mobile** via ONNX Runtime / NCNN (Apache 2.0), instead of Google ML Kit.
3. **Why not Google ML Kit Text Recognition:** Although ML Kit is free of charge, its runtime libraries and models are proprietary closed-source binaries tied to Google Play Services with a no-reverse-engineering ToS, which blocks F-Droid inclusion.

## Consequences

- Zero Google Play Services (`com.google.android.gms`) or Firebase dependencies.
- All inference backends sit behind pure Kotlin interfaces in `:core:engine` (`LlmEngine`, `EmbeddingEngine`, `OcrEngine`, `ModelLifecycleManager`), keeping Milestone 1 testable with deterministic stubs and allowing seamless runtime upgrades later.
