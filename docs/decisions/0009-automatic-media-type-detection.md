# ADR 0009 — Automatic Media Type Detection & Small File Intake

- **Date:** 2026-12-16
- **Status:** Accepted

## Context

Capture asked the user to pick **PHOTO** or **RECEIPT** for every image, and that choice decided the whole pipeline: receipts got PaddleOCR + `ReceiptFactExtractor`, photos got only a one-sentence Gemma caption and no OCR. The Share Sheet always picked PHOTO. The result was that screenshots of chats, websites, and apps were stored as photos and none of their text became searchable. Small screen text also suffers in the VLM itself, because `LiteRtLmEngine` downscales images to ≤ 1 024 px before captioning (ADR 0007).

Kist also could not take files at all. Small PDFs (often receipts and invoices received by email), plain-text, and Markdown files had no way in. Worse, a `.txt` shared from a file manager matched the `text/plain` Share filter and was copied into the vault as a `.jpg` that could never be read.

Constraints: offline and FOSS only, no new dependencies, small files only (no chunking: one memory, one vector per file), heavy-tier RAM discipline on the Pixel 7 Pro (PaddleOCR and Gemma are mutually exclusive), `raw_memories` immutable (ADR 0002), and detection logic testable on the JVM.

## Decision

1. **One image capture path.** The composer, Share Sheet, and widget no longer ask what an image is. New images are stored as `raw_memories.kind = 'IMAGE'`. Legacy `PHOTO` / `RECEIPT` rows keep their kind. A legacy `RECEIPT` is still treated as a receipt (an explicit user choice); a legacy `PHOTO` is re-detected, because PHOTO used to be the default.
2. **Small files are `FILE` memories.** PDF, `.txt`, and `.md` can be attached from the composer's file button (`OpenDocument`) or the Share Sheet (`application/pdf`, `text/markdown`, `text/x-markdown`, and `text/plain` carrying `EXTRA_STREAM`). `MediaStoreManager.describeAttachment` decides image vs. file from the MIME type and the file-name extension; unsupported attachments are dropped. The original file name goes into a new raw column, `raw_memories.media_name`: it is capture metadata written once, never by enrichment. The name is indexed in FTS and the vector, and passed to Gemma and Ask (`File:`), so `factuur coolblue` finds the PDF.
3. **File text is read with platform APIs only (`MediaTextReader`).** `.txt` / `.md` are read as UTF-8. PDFs use the platform `PdfRenderer`: the text layer (`Page.getTextContents()`) on Android 15+, otherwise (older Android, or scanned PDFs with no text layer) each page is rendered to a white-backed PNG and read by PaddleOCR. Limits: 5 pages and 20 000 characters. The text is stored in `derived_enrichments.ocr_text`, which now holds text read from any media. A detected file type is `RECEIPT` (same receipt evidence as non-screenshot images, with invoice and order words such as `FACTUUR`, `INVOICE`, `BESTELNUMMER`) or `DOCUMENT`.
4. **The detected type is derived data.** New nullable column `derived_enrichments.media_type` (`PHOTO` | `SCREENSHOT` | `RECEIPT` | `DOCUMENT`), schema v4, `PIPELINE_VERSION` 2. It is recomputed on every enrichment pass and on **Re-index vault**. `MediaType.resolve(kind, media_type)` gives the effective type used by cards, tags, Space routing, and prompts.
5. **Deterministic detection (`MediaTypeDetector`, `:core:engine`).** It uses cheap signals read without decoding pixels (`ImageSignalReader`: upright size, PNG, camera EXIF tags) plus the OCR text:
   - Receipt: `ReceiptFactExtractor.receiptEvidence` (total line, trailing-price lines, tax, payment, receipt words, date) passes a score threshold. Screenshot-shaped images need a total plus a tax line or receipt word, so banking apps and chats that mention a total stay screenshots while web-shop order confirmations count as receipts.
   - Screenshot: no camera EXIF, and either a PNG with text or a portrait phone-screen aspect ratio (1,9–2,4).
   - Document: text-dense (≥ 8 lines or ≥ 240 characters).
   - Otherwise photo.
6. **OCR on every image.** The index pass runs PaddleOCR on all images. Only the real model's output is authoritative: a blank result clears `ocr_text`, while a stub result keeps text from an earlier real pass. The OCR model id is recorded even when no text was found, so **OCR SYNC** counts only images the real model never read (files are left out of that count: most have a text layer).
7. **A caption prompt per type.** Photo keeps the 25-word scene caption. Screenshot asks which app or site it is and what it is about. Document asks what kind of document it is, who it is from, and the subject. Receipts and files are not captioned (OCR facts and the file text already cover them; Gemma still writes the summary from that text). Screenshot and document prompts include up to 800 characters of OCR text to make up for the VLM's downscaled view.

Rejected alternatives:
- **Gemma-only classification:** costs a multi-second heavy-tier call for every image and does nothing without the optional VLM.
- **A separate image classifier model:** adds a dependency and download for a problem that EXIF plus OCR rules already handle.
- **PdfBox-Android for PDF text:** works below Android 15, but adds a multi-megabyte dependency. On older Android the platform renderer plus the existing OCR covers the same need.
- **Chunked indexing of long files:** out of scope; Kist takes small files only.
- **Writing the detected type into `raw_memories.kind`:** violates ADR 0002, and better detection rules could then never re-type old images.

## Consequences

- PaddleOCR now runs for every image. Scene photos are cheap (few detection boxes), but batch re-indexes take longer.
- Without PaddleOCR installed, only photo vs. screenshot can be detected. Receipts and documents then show as photos until OCR is installed and the vault is re-indexed.
- Detection can be wrong on edge cases (photo of a monitor → document, EXIF-stripped tall crops → screenshot). A manual type override in the Inspector is a possible follow-up; it would need a user-owned overlay like ADR 0008, not a write to the derived column.
- Older `PHOTO` memories show their detected type only after **Re-index vault**.
- Files beyond 5 pages or 20 000 characters are indexed only up to that limit, and semantic search sees only the first ~400 words (EmbeddingGemma's 512-token input).
- Files open in an on-device viewer app through a per-intent, read-only `FileProvider` grant on `filesDir/media/`.
- The widget's third button changes from RECEIPT to IMAGE (gallery picker). The `QUICK_PHOTO` / `QUICK_RECEIPT` actions on already-placed widgets map to the camera.

## Amendment (2026-12-16): Ticket type

An uploaded concert e-ticket was typed **RECEIPT**: its PDF carries an order number, a total, VAT, and a payment line, so it passed the receipt evidence. It is primarily a ticket, so `MediaType` gains **`TICKET`** (`#ticket`) for event, travel, and boarding tickets, on images and files alike.

- `TicketEvidence` (`:core:engine`) looks for ticket words (`E-TICKET`, `BOARDING PASS`, `INSTAPKAART`, `TOEGANGSBEWIJS`, `EINTRITTSKARTE`, plain `TICKET`, ...) and counts distinct ticket field groups (seat, row, block, entrance or gate, boarding, flight number, departure or arrival, platform or carriage, passenger, doors open, booking reference, travel class). It is a ticket with a strong ticket word plus one field, a plain `TICKET` plus two, or three fields without any ticket word. `KASSATICKET` / `KASTICKET` and `TICKET DE CAISSE` are receipts and do not count.
- `MediaTypeDetector` checks tickets **before** receipts, for images (including screenshots) and files.
- Tickets get their own caption prompt (event or trip, date, time, venue or route, seat, booking code), a **TICKETS** Vault filter, and Space routing context `ticket`. The Inspector offers TICKET for files too.
- Tickets are not counted in spending summaries, which stay receipt-only.
- Existing memories pick up the new type on their next enrichment pass or **Re-index vault**; the Inspector type picker works right away.

## Amendment (2026-12-16): Recipe type

Recipes are a common save (a pasted recipe, a shared recipe link, a photo of a cookbook page, a saved recipe PDF), and they landed as plain notes, documents, or photos. `MediaType` gains **`RECIPE`** (`#recipe`, slot code `COOK`, picked to read nothing like the receipt code `RCPT`).

- `RecipeEvidence` (`:core:engine`) counts ingredient lines (a quantity plus a kitchen unit such as `g`, `gr`, `ml`, `dl`, `el`, `tl`, `tbsp`, `tsp`, `cup`, `teen`, `EL`, `cuillère`, at the start or end of a line, never on a line that ends in a price) and looks for an ingredients header (`Ingrediënten`, `Ingredients`, `Zutaten`, ...) on its own line, a method header (`Bereiding`, `Method`, `Zubereitung`, ...), an oven temperature (`180 °C`, `180 graden`, `350°F`, `voorverwarmen`, `preheat`), servings (`4 personen`, `serves 4`), imperative cooking verbs (NL / EN / DE / FR / IT / ES), the word `recipe` / `recept`, and recipe links (`/recept/`, `/recipes/`, `/rezept/`, ...).
- It is a recipe with a recipe link; or an ingredients header plus a method header, two ingredient lines, or a cooking cue; or three ingredient lines plus a cooking cue or the word recipe. A bare `Method` line only counts with a cooking verb (it also heads payment details). Food packaging with a nutrition table (`Voedingswaarde`, `kJ`, carbohydrates) is not a recipe unless it also has a method and cooking cues.
- Shopping lists (ingredient lines only) and receipts stay out. `MediaTypeDetector` checks tickets, then receipts, then recipes, so a supermarket receipt that lists food with prices stays a receipt.
- **Notes can now carry a type.** Notes were always untyped; `MediaTypeDetector.detectNote` returns `RECIPE` or `null`, and `MediaType.resolve(FACT, ...)` keeps only `RECIPE`. The Inspector shows **AUTO / NOTE / RECIPE** on notes; **NOTE** stores `'NOTE'` in `memory_user_types` (`RawMemory.userKeepsNote`), so a note mistaken for a recipe stays plain across re-indexes. No schema change.
- Recipes get a caption prompt (dish, main ingredients, servings, oven temperature, cooking time), a summary rule for the AI pass, a **RECIPES** Vault filter, and Space routing context `recipe cooking food`.
- Existing memories pick up the new type on their next enrichment pass or **Re-index vault**; the Inspector type picker works right away.
