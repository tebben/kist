# ADR 0026 — PaddleOCR Reads, Gemma Understands: One OCR Stack

- **Date:** 2026-12-20
- **Status:** Accepted
- **Refines:** [ADR 0006](0006-paddleocr-mobile-onnx-and-receipt-extraction.md), [ADR 0007](0007-litert-lm-gemma4-local-vlm.md), [ADR 0025](0025-single-pass-vlm-and-batched-ocr.md)

## Context

Kist has two models that can read text in an image: PaddleOCR v5 Mobile (`det.onnx` + `rec.onnx`, 21 MB, ONNX
Runtime, ADR 0006) and Gemma 4 (2,6–3,7 GB, LiteRT-LM, ADR 0007), a VLM that can transcribe when asked. Backlog 1.2
asked whether to keep one or to split their roles, measured on the phone.

What PaddleOCR's text does today: it runs on every image before any Gemma call, and its text is the
`derived_enrichments.ocr_text` that FTS and the embedding index. `MediaTypeDetector` picks the type from it.
`ReceiptFactExtractor` turns it into the store, total and date that exact spending sums use. An excerpt of it goes
into the vision prompt as context. Gemma is optional (a 2,6 GB download), and receipts never reach its vision path:
they get a text pass over the OCR facts.

To measure this, `just ocr-bench` ([docs/spec/ocr-bench.md](../spec/ocr-bench.md)) reads 13 synthetic, photographed
images with both engines and scores them against the printed text: 9 receipts (faded, shadowed, upside down,
perspective, long, NL/DE/PT), an invoice, a letter, a ticket and a chat screenshot. Gemma ran once with a plain
transcription prompt and once with a "keep each amount on its label's line" prompt. The run below is
`20261220-180537-ocr-decision`: Kist Dev on a **Google Pixel 7 Pro** (Tensor G2, 12 GB, the reference phone), Gemma 4 E2B on GPU, fresh process, no model reloads during the run.

| | PaddleOCR | Gemma OCR | Gemma OCR, rows prompt |
|---|---:|---:|---:|
| Cold load | 0,5 s | 4,8 s | 4,8 s |
| Median / p90 per image (warm) | **2,3 s** / 4,4 s | 13,7 s / 19,3 s | 17,2 s / 22,5 s |
| App memory added | +619 MB | +3 220 MB | +3 242 MB |
| Character error rate (mean) | **6,4 %** | 11,0 % | 9,9 % |
| Word recall / precision | 92,1 % / 94,8 % | 94,6 % / 97,9 % | **96,8 % / 97,9 %** |
| Key fields found verbatim | **68/69** | 67/69 | 67/69 |
| Receipt store / total / date right | 9 / **8** / 10 of 10 | 9 / 2 / 10 | 9 / 5 / 10 |
| Type detected right | **13/13** | 12/13 | 12/13 |
| Upside-down receipt (CER, facts) | 15 %, 3/3 | 76 %, 1/3 | 81 %, 1/3 |

What the readings show:
- **Gemma reads words a bit better but loses the layout.** On shadowed, faded or slanted receipts it often gets
  more words right (Shell 3,5 % vs 14 % CER). But it splits amounts from their labels
  (`22,03 / 22,03 / Totaal`), so `ReceiptFactExtractor` finds the total on 2 of 10 receipts, or 5 of 10 with a
  prompt that asks for rows. It also lost the Shell receipt's type (read as a document). PaddleOCR finds 8 of 10.
- **Gemma rewrites.** It printed `TOTAL` for `TOTAAL`, dropped lines, and read the upside-down receipt in reverse
  order with half its lines missing. PaddleOCR's 180° retry (ADR 0025) reads that receipt correctly.
- **Gemma costs 6× the time and 5× the memory**, and only runs when the user installed it.
- **Neither engine fixes the two hard totals** (Coolblue, Shell): the amount sits on the line above `TOTAAL`, so the
  next step is pairing lines in `ReceiptFactExtractor`, not changing engines.

The production calls of ADR 0025, timed in the same run with PaddleOCR's text: the single vision pass
(`CAPTION / TAGS / SPACE`) takes a median of **14,7 s** (p90 15,6 s) for the letter, ticket and screenshot. The
receipt text pass takes a median of **7,8 s** (p90 9,3 s). Vision captions are factual and keep names, dates,
seats and codes verbatim (`VÖLKER … Ziggo Dome … Vak 112 Rij 14 Stoel 9 … TM-88213-4471`). Receipt summaries have
problems, listed under Consequences. The Ask eval with the real models (`ocr-decision`, same phone) passes
57/66 questions with the right memory in the prompt for 61/62. It stores OCR text as enrichment would, so this
decision, which leaves the pipeline unchanged, does not move it.

## Decision

1. **PaddleOCR is Kist's only OCR stack.** Every image and scanned PDF page is read by PaddleOCR. Its text alone is
   `ocr_text` and the input of `MediaTypeDetector`, `ReceiptFactExtractor`, FTS and the embedding.
2. **Gemma is never used as an OCR engine.** Its role is understanding: the single-pass caption, tags and Space for
   photos, screenshots, tickets, recipes and documents (ADR 0025), the receipt and note summaries, and Ask (with
   images, ADR 0007). PaddleOCR's text goes into its prompts as context; Gemma's text never goes into `ocr_text`.
3. **No Gemma re-read fallback for now.** Re-reading a low-confidence PaddleOCR result with Gemma would cost
   ~14 s and 3 GB per image. It would help word accuracy on shadowed and faded prints, but not the receipt totals
   that matter for spending. Revisit only if a real-receipt bench shows a gain in facts, not just in words.
4. `just ocr-bench` stays as the measurement for any OCR, image prep or receipt extraction change. Run it before and
   after, like `just eval`.

No code path changes. Nothing is removed or rebuilt, so `PIPELINE_VERSION` stays `6`. The only code change is a log
line in `KistContainer.onTrimMemory`, because a trim-driven model unload was invisible while it cost seconds per
reload (first bench run: 150 s decodes and reloads under memory pressure).

## Consequences

- One OCR model to ship, test and keep small: 21 MB, half a second to load, works without Gemma installed.
- Kist keeps two readers of an image with separate jobs: PaddleOCR for verbatim text and Gemma for meaning. Their
  misreads stay apart: an OCR typo (`Coolblue e B.V.`) can reach a summary, but Gemma's paraphrase never reaches the index.
- Follow-ups found by the bench, in backlog 1.2: total-line pairing when the amount is on the line above; receipt
  summaries that use the capture date instead of the receipt date (3 of 10); a Dutch receipt summarised in
  Portuguese under **Auto** language; OCR misreads and dates as tags (`#köin`, `#2026-12-20`); PaddleOCR's
  +619 MB working set (belongs with backlog 1.3 RAM profiling).
- The bench set is synthetic: a clean, repeatable signal, but no stand-in for crumpled real receipts. Re-run with
  real receipts (kept out of the repo) before revisiting point 3.
