# ADR 0025 — Single-Pass Image Enrichment and Batched PaddleOCR

- **Date:** 2026-12-20
- **Status:** Accepted (timed on the phone 2026-12-20 with `just ocr-bench`: vision pass median 15,5 s, receipt text pass 8,8 s; see [ADR 0026](0026-paddleocr-reads-gemma-understands.md))
- **Refines:** [ADR 0006](0006-paddleocr-mobile-onnx-and-receipt-extraction.md), [ADR 0007](0007-litert-lm-gemma4-local-vlm.md)

## Context

Every captioned image (photo, screenshot, ticket, recipe, document) took two or three Gemma passes: `describeImage`
for the caption, then `generate` for `SUMMARY / TAGS / SPACE`, then sometimes a language retry. The second pass
mostly reworded the first, which is why `AiSummaryText.paraphrases`, `SemanticEchoGuard` and the inspector's echo
collapse exist. Separately, PaddleOCR ran `rec.onnx` once per detected text box (40–80 runs per receipt) and read
photos that arrive upside down without an EXIF hint as garbage.

## Decision

1. **One vision pass per captioned image.** `MemoryLlmEnricher` sends one `describeImage` call whose prompt
   (`LlmEnrichmentPrompts.buildImageEnrichmentPrompt`) asks for `CAPTION:` / `TAGS:` / `SPACE:` lines. The type's
   caption rule, the Space list, and context (user's note, file name, location, OCR excerpt for non-photos, facts)
   all go in that one prompt. `LlmEngine.describeImage(path, prompt, maxTokens)` gives it a 192-token budget
   (a bare caption keeps 96).
2. **Captioned images get no separate AI summary.** The caption *is* the AI text; `derived_enrichments.summary`
   stores just the caption. A caption clearly in the wrong language gets one retry, like summaries do.
3. **Notes, files and receipts are unchanged:** one `generate` call for `SUMMARY / TAGS / SPACE`, with the
   note echo checks.
4. **Batched recognition.** `RecognitionBatcher` sorts boxes by width-to-height ratio and groups up to 8 per
   `rec.onnx` run, padded to the widest crop; a batch closes early when its widest crop is more than 2,5× its
   narrowest. A model exported with a fixed batch of 1, or a batched run that fails, falls back to one box per run.
5. **Upside-down retry.** When a read is suspicious (length-weighted confidence under 0,80, or fewer than half the
   boxes readable, with at least 3 boxes), the image is read once more turned 180° and the clearly better read wins
   (`OcrOrientationPolicy`). No extra model; a PaddleOCR text-line orientation classifier stays an option.
6. `PIPELINE_VERSION` goes to `6` so single-pass rows can be told apart.

## Consequences

- Captioned images take one GPU pass instead of 2–3; receipts and documents take ~8× fewer ONNX runs for recognition.
- Existing rows are untouched until re-indexed; the echo checks stay for notes and for reading old rows.
- The thresholds in `OcrOrientationPolicy` and the 192-token budget are first guesses; check them on the phone.
- Choosing between PaddleOCR and Gemma vision OCR: decided in [ADR 0026](0026-paddleocr-reads-gemma-understands.md) (PaddleOCR only).
