# FOSS & Offline Invariants

Kist must remain 100% functional offline and clean enough for F-Droid and de-Googled Android phones (e.g., GrapheneOS) on **Google Pixel 7 Pro** and other Android devices.

## Hard Prohibitions

1. **Zero Proprietary Google Play Services / ML Kit:**
   - Never add `com.google.android.gms:*`, `com.google.mlkit:*`, or `com.google.firebase:*`.
   - Do not bundle proprietary vendor NPU binary blobs in the APK. Prefer standard Apache 2.0 / MIT inference backends (`litertlm-android`, `onnxruntime-android`, NCNN, XNNPack, GPU/OpenGL/Vulkan).
2. **Zero Cloud AI or Telemetry:**
   - Never send user notes, photos, receipts, OCR text, or queries over the network.
   - No analytics, crash-reporting SDKs, or silent background pings.
3. **Explicit User Consent for Model Downloads:**
   - Model weight files (`*.litertlm`, `*.onnx`) are large (`21 MB – 3,7 GB`), never bundled in the APK, and only fetched or imported via explicit user action (SAF sideload picker or user-triggered Hugging Face download in **Local Engine**).
   - `android.permission.INTERNET` is enabled strictly for explicit user-triggered Hugging Face model downloads in **Local Engine** with HTTPS-only (`android:usesCleartextTraffic="false"`) and `SHA-256` verification; never trigger background network requests, telemetry, or cloud inference.
4. **Location stays local unless the user opts in (ADR 0013):**
   - Place names come from the bundled GeoNames index by default. The only exception to "no background network" is the opt-in **Street names** switch in Local Engine > Places: it lets the platform `android.location.Geocoder` (not a Play services SDK) receive bare latitude/longitude pairs, throttled, never for memories inside a known place. Never pass anything else into `PlatformGeocoder`.

## Mobile RAM & Thermal Discipline (Pixel 7 Pro · 12 GB RAM)

- Never hold both a multi-gigabyte VLM and separate heavy OCR networks resident in RAM simultaneously unless explicitly configured.
- **Warm-tier models** — `EmbeddingGemma 2` (~388 MB quantized, LiteRT-LM) and `OcrEngine` (`PaddleOCR Mobile`, ~21,4 MB, ONNX Runtime, per ADR 0004 amendment) — may stay resident across queries and next to a loaded VLM, unloading via `ModelLifecycleManager` on `MemoryPressureLevel.CRITICAL`. **Heavy-tier models** — generative `LlmEngine` (`Gemma 4 E2B / E4B`) — are mutually exclusive and must unload on idle timeout and `BACKGROUND` / `MODERATE` / `CRITICAL` memory trim (`onTrimMemory`).
- Capture (`raw_memories` insert + local image copy) must stay `< 100 ms` and **never** await LLM/VLM/OCR execution on the UI path.
