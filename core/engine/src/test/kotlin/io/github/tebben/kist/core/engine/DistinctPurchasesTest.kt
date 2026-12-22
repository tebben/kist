package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** A purchase saved twice is paid once. */
class DistinctPurchasesTest {

    private fun receipt(id: Long, total: String = "11,67", time: String = "", sha256: String? = null) = testRecord(
        id, "Captured image", "ALBERT HEIJN 1234\nKASSABON\nMELK 1,19\nTOTAAL $total\nPIN $total\n2026-12-01 $time".trim(),
        MemoryKind.IMAGE, MediaType.RECEIPT, saved = "2026-12-01", sha256 = sha256
    )

    private fun ids(vararg receipts: MemoryRecord) =
        ReceiptIdentity.distinctPurchases(receipts.toList()).map { it.raw.id }

    @Test
    fun `copies fold, a second visit does not`() {
        assertEquals(listOf(1L), ids(receipt(1), receipt(2)))
        assertEquals(listOf(1L, 2L), ids(receipt(1), receipt(2, total = "5,00")))
        assertEquals(listOf(1L, 2L), ids(receipt(1, time = "09:10"), receipt(2, time = "17:45")))
        assertEquals(listOf(1L), ids(receipt(1, time = "09:10"), receipt(2, time = "09:10")))
        assertEquals(listOf(1L), ids(receipt(1, sha256 = "a"), receipt(2, total = "5,00", sha256 = "a")))
    }

    @Test
    fun `the spending answer counts it once and says so`() {
        val question = SpendingAnalyzer.parse("how much did I spend at Albert Heijn in December", LocalDate.of(2026, 12, 16))!!
        val spends = listOf(receipt(1), receipt(2), receipt(3, total = "5,00")).mapNotNull(SpendingAnalyzer::fromRecord)
        val summary = SpendingAnalyzer.summarize(question, spends)!!
        assertEquals(1667L, summary.totals.values.single())
        assertEquals(1, summary.duplicates.size)
        assertTrue(SpendingAnalyzer.hintLines(summary).any { "another copy" in it })
    }
}
