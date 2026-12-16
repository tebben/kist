package io.github.tebben.kist.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FtsRankerTest {

    // Columns: memory_id (not indexed), raw_text, ocr_text. Two query terms over 100 rows.
    private val weights = doubleArrayOf(0.0, 1.5, 1.0)

    private fun info(vararg perPhraseColumn: Triple<Int, Int, Int>, rows: Int = 100): IntArray {
        val values = perPhraseColumn.flatMap { listOf(it.first, it.second, it.third) }
        return (listOf(2, 3, rows) + values).toIntArray()
    }

    private val none = Triple(0, 0, 0)

    @Test
    fun `a rare term outranks a common one`() {
        // Term 0 is in 2 of 100 rows, term 1 in 90.
        val rare = info(none, Triple(1, 2, 2), none, none, Triple(0, 90, 90), none)
        val common = info(none, Triple(0, 2, 2), none, none, Triple(1, 90, 90), none)
        assertTrue(FtsRanker.score(rare, weights) > FtsRanker.score(common, weights))
    }

    @Test
    fun `matching both terms beats matching one`() {
        val both = info(none, Triple(1, 5, 5), none, none, Triple(1, 5, 5), none)
        val one = info(none, Triple(1, 5, 5), none, none, Triple(0, 5, 5), none)
        assertTrue(FtsRanker.score(both, weights) > FtsRanker.score(one, weights))
    }

    @Test
    fun `the user's own text weighs more than OCR`() {
        val inNote = info(none, Triple(1, 5, 5), none, none, none, none)
        val inOcr = info(none, none, Triple(1, 5, 5), none, none, none)
        assertTrue(FtsRanker.score(inNote, weights) > FtsRanker.score(inOcr, weights))
    }

    @Test
    fun `repeated hits saturate`() {
        val once = FtsRanker.score(info(none, none, Triple(1, 5, 5), none, none, none), weights)
        val many = FtsRanker.score(info(none, none, Triple(20, 25, 5), none, none, none), weights)
        assertTrue(many > once)
        assertTrue(many < once * (FtsRankerTestK1 + 1))
    }

    @Test
    fun `decode reads little-endian unsigned ints`() {
        val blob = byteArrayOf(2, 0, 0, 0, 3, 0, 0, 0, 0x2C, 0x01, 0, 0)
        assertEquals(listOf(2, 3, 300), FtsRanker.decode(blob).toList())
    }

    @Test
    fun `a truncated blob scores zero`() {
        assertEquals(0.0, FtsRanker.score(intArrayOf(2, 3, 100, 1), weights), 0.0)
    }

    private companion object {
        const val FtsRankerTestK1 = 1.2
    }
}
