package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaTypeDetectorTest {

    private val supermarketReceipt = """
        ALBERT HEIJN 1234
        Kalverstraat 12 1012 AB Amsterdam
        KASSABON
        HALFVOLLE MELK          1,19 B
        BRUINE BOLLEN 6ST       2,49 B
        KOFFIE BONEN 500G       7,99 B
        TOTAAL                 11,67
        PIN                    11,67
        BTW 9%  OVER 10,71      0,96
        16-12-2026 14:32  KASSA 3
    """.trimIndent()

    private val webshopConfirmation = """
        Bestelling bevestigd
        Bestelnummer 4021-7783
        Sony WH-1000XM5 koptelefoon     349,00
        Verzendkosten                     0,00
        Totaal incl. BTW                349,00
        BTW 21%                          60,57
        Betaald met iDEAL op 03-11-2026
    """.trimIndent()

    private val bankingApp = """
        Rekeningoverzicht
        Albert Heijn 1234        -11,67
        NS Reizigers             -24,10
        Salaris                +2.450,00
        Totaal deze maand       2.414,23
        PIN betaling 16-12-2026
    """.trimIndent()

    private val chat = """
        Anna
        Zullen we zaterdag naar de markt?
        Ja leuk! Hoe laat?
        Om 10:00 bij de fontein
        Top, tot dan
    """.trimIndent()

    private val letter = """
        Gemeente Utrecht
        Postbus 16200
        3500 CE Utrecht
        Betreft: aanvraag parkeervergunning
        Geachte heer Jansen,
        Hierbij ontvangt u het besluit op uw aanvraag voor een parkeervergunning
        voor het adres Oudegracht 1. Uw vergunning is geldig vanaf 1 januari 2027.
        Met vriendelijke groet,
        Afdeling Parkeren
    """.trimIndent()

    private fun camera(ocr: String?, w: Int = 4080, h: Int = 3072) =
        ImageSignals(widthPx = w, heightPx = h, hasCameraExif = true, isPng = false, ocrText = ocr)

    private fun pixelScreenshot(ocr: String?) =
        ImageSignals(widthPx = 1344, heightPx = 2992, hasCameraExif = false, isPng = true, ocrText = ocr)

    @Test
    fun `camera photo of a supermarket receipt is a receipt`() {
        assertEquals(MediaType.RECEIPT, MediaTypeDetector.detect(camera(supermarketReceipt, w = 3072, h = 4080)))
    }

    @Test
    fun `receipt photo forwarded without EXIF is still a receipt`() {
        val signals = ImageSignals(1200, 1600, hasCameraExif = false, isPng = false, ocrText = supermarketReceipt)
        assertEquals(MediaType.RECEIPT, MediaTypeDetector.detect(signals))
    }

    @Test
    fun `screenshot of a web shop order confirmation is a receipt`() {
        assertEquals(MediaType.RECEIPT, MediaTypeDetector.detect(pixelScreenshot(webshopConfirmation)))
    }

    @Test
    fun `screenshot of a banking app with a total stays a screenshot`() {
        assertEquals(MediaType.SCREENSHOT, MediaTypeDetector.detect(pixelScreenshot(bankingApp)))
    }

    @Test
    fun `chat screenshot is a screenshot`() {
        assertEquals(MediaType.SCREENSHOT, MediaTypeDetector.detect(pixelScreenshot(chat)))
    }

    @Test
    fun `chat mentioning a total and payment is not a receipt`() {
        val ocr = "Marco\nIk heb de pizza betaald\nTotaal was 24,50\nTikkie volgt!"
        assertEquals(MediaType.SCREENSHOT, MediaTypeDetector.detect(pixelScreenshot(ocr)))
    }

    @Test
    fun `screen-shaped JPEG without EXIF is a screenshot even when OCR is missing`() {
        val signals = ImageSignals(1080, 2400, hasCameraExif = false, isPng = false, ocrText = null)
        assertEquals(MediaType.SCREENSHOT, MediaTypeDetector.detect(signals))
    }

    @Test
    fun `PNG logo without text is not a screenshot`() {
        val signals = ImageSignals(512, 512, hasCameraExif = false, isPng = true, ocrText = "")
        assertEquals(MediaType.PHOTO, MediaTypeDetector.detect(signals))
    }

    @Test
    fun `tall camera photo is never a screenshot`() {
        assertEquals(MediaType.PHOTO, MediaTypeDetector.detect(camera(null, w = 1080, h = 2400)))
    }

    @Test
    fun `camera photo of a letter is a document`() {
        assertEquals(MediaType.DOCUMENT, MediaTypeDetector.detect(camera(letter, w = 3072, h = 4080)))
    }

    @Test
    fun `camera photo with a street sign stays a photo`() {
        assertEquals(MediaType.PHOTO, MediaTypeDetector.detect(camera("Kalverstraat\nAmsterdam")))
    }

    @Test
    fun `receipt evidence separates receipts from prose`() {
        val receipt = ReceiptFactExtractor.receiptEvidence(supermarketReceipt)
        assertTrue(receipt.hasTotal)
        assertTrue(receipt.hasReceiptWord)
        assertTrue(receipt.priceLineCount >= 4)
        val prose = ReceiptFactExtractor.receiptEvidence(letter)
        assertFalse(prose.hasTotal)
        assertEquals(0, prose.priceLineCount)
    }

    @Test
    fun `total label with the amount on the next OCR line counts as a total`() {
        val evidence = ReceiptFactExtractor.receiptEvidence("TOTAAL\n11,67\nPIN\n11,67")
        assertTrue(evidence.hasTotal)
    }

    @Test
    fun `effective type honours legacy receipts and re-detects legacy photos`() {
        assertEquals(MediaType.RECEIPT, MediaType.resolve(MemoryKind.RECEIPT, MediaType.SCREENSHOT))
        assertEquals(MediaType.SCREENSHOT, MediaType.resolve(MemoryKind.PHOTO, MediaType.SCREENSHOT))
        assertEquals(MediaType.PHOTO, MediaType.resolve(MemoryKind.IMAGE, null))
        assertNull(MediaType.resolve(MemoryKind.FACT, MediaType.PHOTO))
    }

    @Test
    fun `emailed PDF invoice is a receipt`() {
        val pdfText = """
            Coolblue B.V.
            Factuur
            Factuurnummer 2026-118833
            Factuurdatum 28-11-2026
            Artikel
            Bosch Serie 6 vaatwasser SMV6ECX51E
            1
            749,00
            Totaal incl. btw
            749,00
            Btw 21%
            130,00
            Betaald met iDEAL
        """.trimIndent()
        assertEquals(MediaType.RECEIPT, MediaTypeDetector.detectFile(pdfText))
    }

    @Test
    fun `markdown note and empty file are documents`() {
        val markdown = "# Wifi\n\n- SSID: Thuis\n- Router: Fritzbox 7590, gekocht 2024-03-02"
        assertEquals(MediaType.DOCUMENT, MediaTypeDetector.detectFile(markdown))
        assertEquals(MediaType.DOCUMENT, MediaTypeDetector.detectFile(null))
    }

    @Test
    fun `files resolve to document until detected`() {
        assertEquals(MediaType.DOCUMENT, MediaType.resolve(MemoryKind.FILE, null))
        assertEquals(MediaType.RECEIPT, MediaType.resolve(MemoryKind.FILE, MediaType.RECEIPT))
    }
}
