# ADR 0007 — LiteRT-LM Runtime & Gemma 4 E2B / E4B Local VLM

- **Date:** 2026-12-16
- **Status:** Accepted

## Context

Milestone 2.4 replaces `StubLlmEngine` with a real on-device generative + vision-language model on **Google Pixel 7 Pro** (12 GB RAM, Tensor G2, `arm64-v8a`) for:

1. Grounded single-pass **Ask** synthesis from `GroundedPromptBuilder` prompts with `[MEM·XXX]` citations.
2. Photo captioning (`LlmEngine.describeImage`).
3. Structured summary / topic-tag extraction and optional LLM-proposed Space routing during background enrichment.

The catalog already ships `Gemma 4 E2B` (`~2,59 GB`) and `Gemma 4 E4B` (`~3,66 GB`) `.litertlm` bundles from the public, **ungated** `litert-community/gemma-4-E{2,4}B-it-litert-lm` Hugging Face repositories (verified 2026-12-16; `requiresHfToken` corrected to `false`).

Constraints: pure FOSS / F-Droid compatible, zero Play Services, heavy-tier RAM discipline (ADR 0004), and pure-JVM testability of all prompt/parse logic.

## Decision

1. **Runtime: `com.google.ai.edge.litertlm:litertlm-android:0.19.1` (Apache 2.0) in `:core:data` only.**
   - Pinned to `0.19.1`, not the newer `0.20.x`: `0.20.0+` ships Java 25 bytecode (class major `69`), which breaks the AGP 8.13 release toolchain (`produceReleaseComposeMapping`: "Unsupported class file major version 69"). `0.19.1` is Java 21 bytecode (major `65`), statically links LiteRT into one `liblitertlm_jni.so`, and depends only on `gson`, `kotlin-reflect`, and `kotlinx-coroutines-android`.
   - The only runtime that loads `.litertlm` bundles (text + vision encoders, chat templates, KV-cache) on Android with GPU (OpenCL) and XNNPACK CPU backends. Rejected alternatives: `llama.cpp` JNI (needs GGUF conversions of Gemma 4 vision, custom JNI build), MediaPipe LLM Inference (deprecated in favour of LiteRT-LM), ONNX Runtime GenAI (no maintained Gemma 4 multimodal mobile export).
2. **Explicit Play / GMS exclusion (guard for upgrades).** From `0.20.0`, `litertlm-android → litert → litert-api` declares `com.google.android.play:ai-delivery` (Play Core SDK ToS), which pulls `com.google.android.gms:play-services-basement/tasks`. These serve only `litert-api`'s Play AI-pack `AiPackModelProvider`, which LiteRT-LM never calls (its JNI references only `com.google.ai.edge.litertlm.*`; weights are loaded from a file path). Therefore:
   - `:core:data` excludes groups `com.google.android.play` and `com.google.android.gms` on the dependency.
   - `:app` adds a global `configurations.configureEach` exclusion of `com.google.android.gms`, `com.google.android.play`, and `com.google.firebase` as a fail-safe guard against any future transitive leak.
   - ProGuard keeps only `com.google.ai.edge.litertlm.**` (JNI + reflection), never `com.google.ai.edge.litert.**`, so R8 strips `AiPackModelProvider` and no Play/GMS signatures remain in release dex; `-dontwarn` covers the dangling references.
   - Verified 2026-12-16: `debugRuntimeClasspath` contains zero `gms` / `play` artifacts, and the R8 release APK contains zero `Lcom/google/android/(gms|play)/` signatures.
3. **`LiteRtLmEngine` (`LlmEngine` + `ManagedModelRuntime`, `ModelMemoryTier.HEAVY`).** One instance per catalog bundle (E2B, E4B). Load tries `Backend.GPU()` (text + vision) and falls back to `Backend.CPU(4 threads)`; 4 096-token context, 1 image max, compiled-artifact cache in `cacheDir/litertlm`. Each call is a fresh single-pass `Conversation` (no chat history), serialized by a mutex so idle eviction / `onTrimMemory` can never free weights mid-decode. Optional `uses-native-library` entries (`libOpenCL.so`, `libOpenCL-pixel.so`, `libvndksupport.so`, all `required="false"`) expose vendor OpenCL to the GPU backend on Android 12+. Photos are EXIF-oriented and down-scaled to ≤ 1 024 px JPEG before reaching the vision encoder.
4. **Pure-JVM orchestration in `:core:engine`.**
   - `DelegatingLlmEngine` routes to the role-selected bundle, lazy-loads it via `ModelManager.ensureAutoLoaded` (respecting manual unloads), refreshes heavy idle timers around each call, falls back to `StubLlmEngine` on `IllegalStateException`, and propagates coroutine cancellation.
   - `MemoryLlmEnricher` performs one optional `describeImage` + one `generate` per memory with a line-oriented `SUMMARY / TAGS / SPACE` contract (`LlmEnrichmentParser`), which small models follow far more reliably than JSON. The LLM may only choose an existing non-Inbox Space code; user-locked Spaces are never offered. It uses `acquirePrimary()`, so stub output is never persisted as AI-derived metadata.
   - `HybridRecallPipeline` cleans model output (thinking blocks, control tokens, echoed `Answer:`) and falls back to extractive synthesis on blank replies; `GroundedPromptBuilder` caps OCR at 1 200 chars per record and includes `AI summary:` lines for `LLM_INDEXED` records so photo captions are answerable.
5. **Derived-only storage, two-pass batching.** AI output lands in `derived_enrichments.summary` / `tags_json` (+ FTS4 + vector input) with new status `LLM_INDEXED` and `model_id` recording `embedding + ocr + llm` IDs; `raw_memories` and deterministic receipt `structured_facts` are untouched. `reindexAll` / `enrichPendingMemories` run an OCR + embedding pass over all items before an LLM pass, so all OCR work finishes before the VLM runs. (Originally this kept PaddleOCR and Gemma from swapping per receipt; since 2026-12-16 PaddleOCR is warm and stays loaded beside Gemma, see ADR 0004.) **Local Engine** shows **AI SYNC** while memories await the LLM pass.

## Consequences

- One Apache 2.0 runtime (`liblitertlm_jni.so`, `~22,7 MB` arm64-v8a / `~26,9 MB` x86_64) plus transitive Apache 2.0 `gson` and `kotlin-reflect`; Kotlin stdlib resolves to `2.4.0` and coroutines to `1.11.0` at runtime. The release APK grows from `~110 MB` to `~161 MB` across all ABIs, mostly because x86/x86_64 natives ship too, so an `abiFilters` / ABI-split follow-up is worthwhile.
- On-device smoke test (Pixel 7 Pro, Tensor G2, Gemma 4 E2B): GPU backend initialized (first load `30,1 s` including GPU program compilation; warm cache reload `3,3 s`), grounded Ask answer in `12,6 s` cold, and per-memory enrichment calls took `2,6–6,0 s`.
- Ask latency on first query includes a multi-second model load; subsequent queries reuse the warm engine until the 2-minute heavy idle timeout.
- Background enrichment on capture now runs Gemma when installed; restricting it to charging/idle is deferred to Milestone 3.4.
- Upgrading `litertlm-android` requires re-checking its POM for new Play/GMS transitive dependencies and re-running the release dex signature check.
