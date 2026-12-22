package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.FileReading
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryFile
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Several receipts in one memory are added up; the same one twice is not. */
class MemoryReceiptsTest {

    private fun receiptText(store: String, total: String) = "$store\nKASSABON\nMELK 1,19\nTOTAAL $total\nPIN $total\n2026-12-01"

    private fun memory(id: Long, vararg files: Pair<String, MediaType>): MemoryRecord {
        val readings = files.mapIndexed { i, (text, type) ->
            MemoryFile(i + 1L, i, MemoryKind.IMAGE, "media/$i.jpg", reading = FileReading(ocrText = text, mediaType = type, isComplete = true))
        }
        return testRecord(
            id, "Captured image", MemoryFile.mergeTexts(files.map { it.first })!!, MemoryKind.IMAGE, MediaType.RECEIPT, saved = "2026-12-01"
        ).copy(files = readings)
    }

    private val ah = receiptText("ALBERT HEIJN 1234", "€ 11,67") to MediaType.RECEIPT
    private val jumbo = receiptText("JUMBO", "20,00") to MediaType.RECEIPT

    @Test
    fun `different receipts are added up and the same one counts once`() {
        val record = memory(1, ah, jumbo, ah, "Uitzicht vanaf de pier" to MediaType.PHOTO)
        assertEquals(2, MemoryReceipts.of(record).size)
        assertEquals("ALBERT HEIJN 1234 + JUMBO · 2 receipts · € 31,67 · 2026-12-01", MemoryReceipts.structuredFacts(record))
        assertEquals(3167L, SpendingAnalyzer.fromRecord(record).sumOf { it.cents })
    }

    @Test
    fun `a receipt that is also in another memory counts once`() {
        val question = SpendingAnalyzer.parse("how much did I spend in December", LocalDate.of(2026, 12, 16))!!
        val spends = listOf(memory(1, ah, jumbo), memory(2, jumbo)).flatMap(SpendingAnalyzer::fromRecord)
        val summary = SpendingAnalyzer.summarize(question, spends)!!
        assertEquals(3167L, summary.totals.values.sum())
        assertEquals(2, summary.receipts.size)
        assertEquals(listOf(2L), summary.duplicates.map { it.raw.id })
        assertTrue(SpendingAnalyzer.summarize(question.copy(text = "how much did I spend at Jumbo in December"), spends)!!.totals.values.single() == 2000L)
    }

    @Test
    fun `texts too long together give way equally`() {
        assertEquals("a\n\nb", MemoryFile.mergeTexts(listOf("a", null, " ", "b")))
        assertEquals("aaaa\n\nbbbb", MemoryFile.mergeTexts(listOf("a".repeat(9), "b".repeat(9)), maxChars = 10))
        assertEquals(null, MemoryFile.mergeTexts(listOf(null, "")))
    }
}
