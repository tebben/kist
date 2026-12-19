# ADR 0004 — Model Storage, RAM Lifecycle, & Verified Offline/HF Delivery

- **Date:** 2026-12-16
- **Status:** Accepted (amended 2026-12-16: PaddleOCR moved to the warm tier; EmbeddingGemma 300M replaced by EmbeddingGemma 2 in [ADR 0016](0016-embeddinggemma-2-experimental-photo-search.md))

## Context

Milestone 2 introduces real local AI weights on the **Google Pixel 8 Pro** (12 GB RAM, Tensor G3, `arm64-v8a`):
- **Single-file LiteRT-LM VLMs:** `Gemma 4 E2B` (`~2,59 GB`) and `Gemma 4 E4B` (`~3,66 GB`) as `.litertlm` bundles.
- **Multi-file ONNX bundles:** `EmbeddingGemma 300M` (`model_q4.onnx`, `model_q4.onnx_data`, `tokenizer.json`, `~216 MB`) and `PaddleOCR Mobile` (`det.onnx`, `rec.onnx`, `rec_config.yml`, `~21,4 MB`).

Three constraints govern how Kist stores, loads, and acquires these weights:
1. **Android Low Memory Killer (LMK) & Thermal Discipline:** Keeping a 2–3,7 GB VLM and OCR pipelines loaded simultaneously triggers LMK kills or heavy swap thrashing, even on 12 GB devices.
2. **Pure FOSS / Zero Dependency Diet:** Adding `okhttp`, `retrofit`, or serialization libraries solely to download model artifacts bloats the APK and widens the F-Droid audit surface.
3. **Offline Sideloading + Verified Explicit Downloads:** Users on de-Googled devices (e.g., GrapheneOS) must be able to sideload weights completely offline via Android SAF, or opt into an explicit user-triggered Hugging Face download with strict integrity checks and zero credential leakage across CDN redirects.

## Decision

1. **Isolated Model Storage (`filesDir/models/<modelId>/`):**
   - Store all installed model artifacts and a lightweight atomic `manifest.json` (parsed/written via Android's built-in `org.json`) inside app-private `filesDir/models/<modelId>/`, completely separated from `raw_memories` and `filesDir/media/`.
   - Deletion of a model directory never touches vault memories or media.
2. **Two-Tier Lifecycle Discipline (`DefaultModelLifecycleManager` in `:core:engine`):**
   - **Warm tier (`WARM`):** Lightweight weights (`EmbeddingGemma 300M`, `PaddleOCR Mobile`) stay resident across queries and next to a loaded VLM unless `MemoryPressureLevel.CRITICAL` fires.
   - **Heavy tier (`HEAVY`):** `LLM_VISION` bundles (`Gemma 4 E2B/E4B`) are mutually exclusive—loading any heavy model unloads all other loaded heavy models and any model sharing the same `ModelRole`.
   - **Amendment (2026-12-16):** PaddleOCR was originally `HEAVY`, which made it swap out Gemma on every enrichment batch (multi-second VLM reloads). Its ~21 MB weights (low hundreds of MB resident) fit comfortably beside a Gemma bundle on 12 GB, so it now lives in the warm tier.
   - **Idle Eviction & OS Memory Trim:** Every model (heavy and warm) unloads after the user's **Unload after idle** time in Local Engine (`IdleUnloadOption`: 2, 5 (default) or 15 min, or never; reset by `touchModel()` and by each inference). A model inside an inference (`ModelUseTracker.beginUse`/`endUse`) or held while the ingest queue runs (`EnrichmentQueue.isWorking`) is never evicted; the check repeats every 30 s. Each load records its duration and the app's PSS before and after (`loadStats`), shown under Local Engine **Model memory**. `KistApplication.onTrimMemory` / `onLowMemory` maps OS trim signals to `BACKGROUND` / `MODERATE` (unload heavy) and `CRITICAL` (unload all).
3. **Zero-Dependency Verified Downloads & SAF Sideloading (`:core:data`):**
   - **SAF Sideload (`OpenMultipleDocuments` with `*/*`):** Android's document picker lacks MIME definitions for `.litertlm` / `.onnx`, so `*/*` ensures files remain selectable while `ModelArtifactMatcher` validates basenames/extensions before streaming to `.part` files, computing `SHA-256`, and atomically promoting them.
   - **Explicit Hugging Face HTTPS Downloader (`java.net.HttpURLConnection`):** Enforces HTTPS on initial URLs and all manual redirect hops (up to 6 hops), attaches an optional `Authorization: Bearer` header **only** when the host is `huggingface.co` or `hf.co` (never forwarding credentials to CDN/S3 redirect targets), verifies `SHA-256` against pinned hashes or Hugging Face's `X-Linked-Etag`, and enables `<uses-permission android:name="android.permission.INTERNET" />` with `android:usesCleartextTraffic="false"` strictly for user-initiated transfers in **Local Engine**.

## Consequences

- Zero new third-party Gradle dependencies (`okhttp`, `retrofit`, or JSON libraries avoided).
- All lifecycle rules (mutual exclusion, idle eviction, memory pressure, SHA-256 normalization, artifact matching) remain 100% pure Kotlin JVM and unit-tested in `:core:engine`.
- Milestone 2.2, 2.3, and 2.4 runtimes plug directly into `ManagedModelRuntime` without reworking storage or UI plumbing.
