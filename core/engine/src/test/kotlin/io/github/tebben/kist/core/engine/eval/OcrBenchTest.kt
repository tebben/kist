package io.github.tebben.kist.core.engine.eval

import io.github.tebben.kist.core.engine.ImageSignals
import io.github.tebben.kist.core.engine.MediaTypeDetector
import io.github.tebben.kist.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OcrBenchTest {

    private val setDir = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "scripts/ocr-bench/set") }
        .first { it.isDirectory }

    private val cases = OcrBenchSet.parse(File(setDir, OcrBenchSet.TRUTH_FILE).readText())

    @Test
    fun `set parses and every image is on disk`() {
        assertTrue("at least 12 cases", cases.size >= 12)
        assertEquals("ids are unique", cases.size, cases.map { it.id }.toSet().size)
        for (c in cases) {
            assertTrue("${c.file} exists", File(setDir, c.file).isFile)
            assertTrue("${c.id} has text", c.text.lines().size >= 5)
            assertTrue("${c.id} has fields", c.fields.isNotEmpty())
            assertTrue("${c.id} has a size", c.widthPx > 0 && c.heightPx > 0)
        }
        assertTrue("receipts carry facts", cases.filter { it.type == MediaType.RECEIPT }.all { it.facts != null })
    }

    /** The printed text itself must score perfectly, so a miss on the phone is the OCR engine's, not the bench's. */
    @Test
    fun `ground truth reads perfectly`() {
        for (c in cases) {
            val score = OcrBenchScorer.score(c, OcrReading("truth", c.id, c.text, 0))
            assertEquals("${c.id} CER", 0.0, score.cer, 0.0)
            assertEquals("${c.id} word recall", 1.0, score.wordRecall, 0.0)
            assertEquals("${c.id} missed ${score.missedFields}", c.fields.size, score.fieldsFound)
            if (c.facts != null) {
                assertEquals("${c.id} facts from truth: ${score.extracted}", 3, score.factsOk)
            }
        }
    }

    @Test
    fun `ground truth gets the expected type`() {
        for (c in cases) {
            val signals = ImageSignals(c.widthPx, c.heightPx, hasCameraExif = false, isPng = c.isPng, ocrText = c.text)
            assertEquals(c.id, c.type, MediaTypeDetector.detect(signals))
        }
    }

    @Test
    fun `scorer ignores markdown and order but counts invented words`() {
        val c = OcrBenchCase(
            id = "x", file = "x.jpg", type = MediaType.RECEIPT, language = "nl",
            text = "Bakker Bart\nCroissant 6 x 1,20\nTOTAAL 7,20",
            fields = listOf("Bakker Bart", "7,20")
        )
        val markdown = OcrBenchScorer.score(c, OcrReading("g", "x", "**Bakker Bart**\n| Croissant | 6 x 1,20 |\nTOTAAL 7,20", 1))
        assertEquals(0.0, markdown.cer, 0.0)
        assertEquals(2, markdown.fieldsFound)

        val reordered = OcrBenchScorer.score(c, OcrReading("g", "x", "TOTAAL 7,20\nBakker Bart\nCroissant 6 x 1,20", 1))
        assertEquals(1.0, reordered.wordRecall, 0.0)
        assertTrue(reordered.cer > 0.0)

        val invented = OcrBenchScorer.score(c, OcrReading("g", "x", c.text + "\nThank you for shopping at Bakker Bart", 1))
        assertEquals(1.0, invented.wordRecall, 0.0)
        assertTrue(invented.wordPrecision < 0.8)

        val garbled = OcrBenchScorer.score(c, OcrReading("g", "x", "Bakkcr Bort\nTOTAAL 7.2O", 1))
        assertEquals(0, garbled.fieldsFound)
    }

    @Test
    fun `levenshtein and percentile`() {
        assertEquals(3, OcrBenchScorer.levenshtein("kitten", "sitting"))
        assertEquals(0, OcrBenchScorer.levenshtein("", ""))
        assertEquals(4, OcrBenchScorer.levenshtein("", "abcd"))
        assertEquals(30L, OcrBenchReport.percentile(listOf(10, 20, 30, 40, 50), 50))
        assertEquals(50L, OcrBenchReport.percentile(listOf(10, 20, 30, 40, 50), 90))
    }
}
