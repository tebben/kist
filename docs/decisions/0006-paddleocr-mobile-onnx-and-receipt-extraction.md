# ADR 0006 — PaddleOCR v5 Mobile ONNX Runtime & Receipt Fact Extraction

- **Date:** 2026-12-16
- **Status:** Accepted (amended 2026-12-16: warm tier, see ADR 0004)

## Context

Milestone 2.3 adds real local receipt OCR (`PaddleOCR v5 Mobile`, Apache 2.0) on **Google Pixel 8 Pro** (12 GB RAM, Tensor G3, `arm64-v8a`) so captured receipts automatically populate `derived_enrichments.ocr_text` and `derived_enrichments.structured_facts` (store names, model/serial codes, ISO 8601 dates, and European-formatted totals).

Key constraints:
1. **Pure FOSS & Offline Only:** No Google ML Kit, Play Services, or cloud OCR endpoints.
2. **Dependency Diet:** Adding an OpenCV Android AAR (~40 MB native JNI) or third-party YAML/geometry libraries solely for DBNet polygon unclipping and config parsing would bloat APK size and F-Droid audit surface.
3. **Pixel 8 Pro RAM Discipline:** Detection + recognition sessions must stay small enough to coexist with a multi-gigabyte VLM (`ModelMemoryTier.WARM`, amended 2026-12-16 from `HEAVY`) and release memory on critical OS `onTrimMemory`.
4. **Pure-JVM Testability:** Pre/post-processing math, config parsing, CTC decoding, and receipt extraction must remain in `:core:engine` with zero Android SDK imports so unit tests execute in `< 2 s`.

## Decision

1. **Reuse Existing ONNX Runtime (`com.microsoft.onnxruntime:onnxruntime-android:1.24.3`):**
   - Zero new Gradle dependencies; shares the MIT-licensed runtime already added in ADR 0005 inside `:core:data`.
   - Loads public, ungated `PaddlePaddle/PP-OCRv5_mobile_det_onnx` (`det.onnx`) and `PaddlePaddle/PP-OCRv5_mobile_rec_onnx` (`rec.onnx` + `rec_config.yml`) bundles already staged by `ModelFileStore` / `HuggingFaceModelDownloader`.
2. **Pure-JVM OCR Pipeline & Fact Extraction in `:core:engine`:**
   - `PaddleOcrConfigParser`: Parses PaddleX `rec_config.yml` (`RecResizeImg.image_shape`, `use_space_char`, single/double/unquoted `character_dict` scalars) as well as plain line-per-character `.txt` dictionaries without any YAML library.
   - `DbNetPostProcessor`: Implements DBNet probability map thresholding (`0.3`), 4-connected component extraction, boundary convex hull, minimum-area rotated bounding rectangle, DBNet polygon unclip expansion (`1.5`), coordinate scaling, and reading-order line assembly.
   - `CtcLabelDecoder`: Implements PaddleOCR CTC greedy decoding (blank index `0`, consecutive collapse, dynamic space class alignment, softmax/raw-logit confidence averaging).
   - `ReceiptFactExtractor`: Extracts verbatim merchant names, model/serial identifiers (`SX74HY21CE`, `Art.Nr.`, `S/N`, etc.), normalized ISO 8601 dates (`YYYY-MM-DD`), European-formatted totals (`€ 649,00`), and warranty terms for `derived_enrichments.structured_facts`.
   - `DelegatingOcrEngine`: Lazily loads `OnnxPaddleOcrEngine`, refreshes its last-used time via `touchModel()`, and falls back safely to `StubOcrEngine` if weights are absent or unloaded.
3. **Android Bitmap Prep & Heavy Runtime Management in `:core:data`:**
   - `PaddleOcrImagePrep` handles memory-bounded decoding (`inSampleSize`), EXIF orientation normalization, `Matrix.setPolyToPoly` perspective deskew crops, and BGR CHW normalization matching PaddleOCR training stats (`det` ImageNet BGR stats; `rec` `[-1, 1]` BGR with right-side `0.0f` padding).
   - `OnnxPaddleOcrEngine` implements both `OcrEngine` and `ManagedModelRuntime` (`ModelMemoryTier.WARM`), serialized via `sessionMutex` and evicted on critical memory trim.
   - `KistRepository` serializes enrichment per memory via `enrichmentMutex` and tracks `pendingReceiptOcrCount` in `VaultStats` so **Local Engine** surfaces **OCR SYNC** until **RE-INDEX VAULT** completes.

## Consequences

- Zero new third-party dependencies or native binary bloat; APK stays lean for F-Droid.
- All receipt OCR parsing, geometry, CTC decoding, and structured extraction logic are unit-tested on the JVM in `:core:engine`.
- Receipts captured before PaddleOCR weights are downloaded upgrade cleanly via **RE-INDEX VAULT** without mutating `raw_memories`.
