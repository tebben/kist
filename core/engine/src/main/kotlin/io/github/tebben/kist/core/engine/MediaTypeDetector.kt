package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MediaType

/**
 * Cheap facts about a stored image file plus its OCR text, read during enrichment.
 *
 * @property widthPx upright width in pixels (EXIF orientation applied), or 0 when unknown.
 * @property heightPx upright height in pixels, or 0 when unknown.
 * @property hasCameraExif EXIF names a camera or exposure (`Make`, `Model`, `FNumber`, `ExposureTime`, ...).
 *   Screenshots and most saved web images carry none.
 * @property isPng the file is a PNG; Android and iOS store screenshots as PNG, cameras never do.
 * @property ocrText text read from the image, or `null` / blank when there is none or OCR is unavailable.
 */
data class ImageSignals(
    val widthPx: Int,
    val heightPx: Int,
    val hasCameraExif: Boolean,
    val isPng: Boolean,
    val ocrText: String?
)

/**
 * Deterministic, offline image-type detection so the user never has to say whether an image is a photo,
 * screenshot, ticket, receipt, or document. Rules, in order:
 *
 * 1. **Ticket** when the OCR text carries [TicketEvidence]: an event, travel, or boarding ticket. Checked before
 *    receipts because e-tickets often list an order number, a total, and VAT, yet are primarily tickets.
 * 2. **Receipt** when the OCR text carries enough [ReceiptEvidence]. Images that look like screenshots need
 *    stronger evidence (a tax line or receipt word), so a banking app or chat that mentions a total stays a
 *    screenshot while a web-shop order confirmation still counts as a receipt.
 * 3. **Screenshot** when there is no camera EXIF and the image is a PNG with some text, or has a portrait
 *    phone-screen shape (height / width between 1,9 and 2,4).
 * 4. **Document** when the image is text-dense ([DENSE_TEXT_LINES] lines or [DENSE_TEXT_CHARS] characters).
 * 5. Otherwise **photo**.
 *
 * Without an OCR model only rules 3 and 5 can fire; tickets, receipts, and documents then fall back to photo.
 *
 * Files (PDF, plain text, Markdown) use [detectFile]: ticket or receipt by the same evidence, otherwise document.
 */
object MediaTypeDetector {

    const val DENSE_TEXT_LINES = 8
    const val DENSE_TEXT_CHARS = 240
    private const val PNG_SCREENSHOT_MIN_LINES = 2
    private const val SCREEN_ASPECT_MIN = 1.9
    private const val SCREEN_ASPECT_MAX = 2.4
    private const val RECEIPT_MIN_SCORE = 5
    private const val SCREENSHOT_RECEIPT_MIN_SCORE = 7

    fun detect(signals: ImageSignals): MediaType {
        val text = signals.ocrText.orEmpty()
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val screenLike = looksLikeScreenshot(signals, lines.size)

        if (lines.isNotEmpty() && TicketEvidence.from(text).isTicket) return MediaType.TICKET
        if (lines.isNotEmpty() && isReceipt(ReceiptFactExtractor.receiptEvidence(text), screenLike)) {
            return MediaType.RECEIPT
        }
        if (screenLike) return MediaType.SCREENSHOT
        val textChars = lines.sumOf { it.length }
        if (lines.size >= DENSE_TEXT_LINES || textChars >= DENSE_TEXT_CHARS) return MediaType.DOCUMENT
        return MediaType.PHOTO
    }

    /**
     * Type of a small file from its extracted text: an e-ticket PDF is a ticket, an emailed PDF invoice is a
     * receipt, the rest documents.
     */
    fun detectFile(text: String?): MediaType {
        if (text.isNullOrBlank()) return MediaType.DOCUMENT
        if (TicketEvidence.from(text).isTicket) return MediaType.TICKET
        val evidence = ReceiptFactExtractor.receiptEvidence(text)
        return if (isReceipt(evidence, screenLike = false)) MediaType.RECEIPT else MediaType.DOCUMENT
    }

    private fun isReceipt(evidence: ReceiptEvidence, screenLike: Boolean): Boolean =
        if (screenLike) {
            evidence.hasTotal &&
                (evidence.hasTaxLine || evidence.hasReceiptWord) &&
                evidence.score >= SCREENSHOT_RECEIPT_MIN_SCORE
        } else {
            (evidence.hasTotal || evidence.hasReceiptWord) &&
                evidence.priceLineCount >= 2 &&
                evidence.score >= RECEIPT_MIN_SCORE
        }

    private fun looksLikeScreenshot(signals: ImageSignals, textLines: Int): Boolean {
        if (signals.hasCameraExif) return false
        if (signals.isPng && textLines >= PNG_SCREENSHOT_MIN_LINES) return true
        return hasPhoneScreenShape(signals.widthPx, signals.heightPx)
    }

    private fun hasPhoneScreenShape(width: Int, height: Int): Boolean {
        if (width <= 0 || height <= width) return false
        val aspect = height.toDouble() / width
        return aspect in SCREEN_ASPECT_MIN..SCREEN_ASPECT_MAX
    }
}
