# OCR bench: PaddleOCR vs Gemma vision OCR

The Ask eval ([ask-eval.md](ask-eval.md)) stores OCR text and captions as enrichment would have, so it measures Ask
and not OCR. The OCR bench measures the reading itself: PaddleOCR (`det.onnx` + `rec.onnx`, ADR 0006) and the
selected Gemma 4 asked to transcribe (ADR 0007) read the same images on the phone, and both readings are scored
against the text printed on them. It also times the production enrichment call per image (ADR 0025).

## Running it

Needs Kist Dev installed (`just deploy`) with PaddleOCR and a Gemma model installed and selected in Local Engine.

```bash
just ocr-bench before-change            # all phases, ~15 min with Gemma 4 E2B
just ocr-bench quick gemma,enrich       # skip phases: paddle, gemma, enrich
```

The script pushes `scripts/ocr-bench/set` into Kist Dev's private files, runs the bench in the background, and pulls
`report.md` + `results.tsv` into `eval-results/ocr-<time>-<label>/` (git-ignored). No vault database is opened for
writing. The script force-stops Kist Dev first, so the run starts in a fresh process. Keep Kist Dev open and idle: a running enrichment queue shares the models and skews the timings.

## The set

[`scripts/ocr-bench/set`](../../scripts/ocr-bench/set): 13 synthetic images rendered by
[`generate.py`](../../scripts/ocr-bench/generate.py) from known text, so the ground truth (`truth.txt`) is exact and
nothing personal is in the repo. Receipts are "photographed": laid on a table, turned, put in perspective, shaded,
blurred, noised and JPEG-compressed.

| Image | What it tests |
|---|---|
| r01 Albert Heijn | Clean, straight-on supermarket receipt |
| r02 Coolblue | Serial number, article number, order number; wooden table, 4° turn |
| r03 Jumbo | Faded thermal print, grey ink |
| r04 Pastelaria Aloma | Portuguese, slashed date, stronger blur |
| r05 Decathlon | Photographed upside down, no EXIF hint |
| r06 HEMA | Long receipt (20 items, 1200×2600): tiny once downscaled for the vision encoder |
| r07 Bäckerei Müller | German, umlauts and ß, `SUMME`, change given |
| r08 Shell | Heavy shadow over half the receipt |
| r09 IKEA | Article numbers, strong perspective, 6° turn |
| d01 Gemeente letter | A4 letter in Dutch, reference number, dates |
| d02 Northwind invoice | English invoice, thousands separator, IBAN |
| t01 Concert ticket | Ticket with date, time, seat and booking code |
| s01 Chat screenshot | PNG phone screenshot (1080×2400) of a chat |

`OcrBenchTest` checks that every image is there and that the printed text itself scores perfectly: CER 0, all
fields, the right receipt facts from `ReceiptFactExtractor`, and the right type from `MediaTypeDetector`. A miss on
the phone is the OCR engine's, not the bench's. Change the set only through `generate.py`; keep ids stable.

## What runs

1. Both models are unloaded, so each pass starts cold.
2. **PaddleOCR**: load (timed), one untimed first call, then every image through the production `OcrEngine`
   (batched recognition and upside-down retry included). App PSS after the pass. PaddleOCR is then unloaded.
3. **Gemma OCR**: the selected Gemma loads (timed), one untimed first call, then every image through
   `LlmEngine.describeImage`, on the same 1 024 px JPEG the captioner gets (1 536 tokens max), twice: with the
   plain `OcrBenchPrompts.TRANSCRIBE` prompt (**Gemma OCR**) and with `TRANSCRIBE_ROWS`, which asks to keep each
   amount on its label's line (**Gemma OCR rows**).
4. **Production enrichment**: the real `MemoryLlmEnricher` per image with PaddleOCR's text and detected type, as
   `KistRepository` calls it: one vision pass (`CAPTION / TAGS / SPACE`) for captioned types, one text pass for
   receipts. Timed, with the caption or summary, tags and Space in the report.

## The report

| Metric | Meaning |
|---|---|
| Load / First call | Cold load of the weights; first inference after it (not in the per-image numbers) |
| Median / p90 per image | Wall-clock per image, warm |
| CER | Character edit distance / reference length, lowercased, Markdown and punctuation-only tokens dropped |
| Word recall / precision | Reference words read (order-free); read words that are really on the image (low = invented or garbled) |
| Fields | Merchant, total, date, codes and names found verbatim (ignoring case and spaces) |
| Store / Total / Date | `ReceiptFactExtractor` on the reading gives the right value (receipts and the invoice) |
| Type right | `MediaTypeDetector` on the reading picks the expected type |
| App PSS | App memory after the pass |

The report then lists per-image scores, every missed field and fact, the enrichment table, and both full readings per image.

The numbers behind the PaddleOCR-only decision are in [ADR 0026](../decisions/0026-paddleocr-reads-gemma-understands.md).
