package io.github.tebben.kist.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class HybridRankerTest {

    @Test
    fun `cosine similarity returns 1 for identical vectors and 0 for orthogonal`() {
        val a = floatArrayOf(1f, 0f, 0f)
        val b = floatArrayOf(1f, 0f, 0f)
        val c = floatArrayOf(0f, 1f, 0f)

        assertEquals(1f, HybridRanker.cosineSimilarity(a, b), 0.0001f)
        assertEquals(0f, HybridRanker.cosineSimilarity(a, c), 0.0001f)
    }

    @Test
    fun `rrf boosts records present in both fts and vector rankings`() {
        val fts = listOf(11L, 14L, 8L)
        val vec = listOf(
            RankedHit(memoryId = 5L, score = 0.91),
            RankedHit(memoryId = 14L, score = 0.89),
            RankedHit(memoryId = 11L, score = 0.72)
        )

        val fused = HybridRanker.fuseReciprocalRank(fts, vec, k = 60)

        // IDs 14 (rank 2 + rank 2) and 11 (rank 1 + rank 3) both appear in both lists
        assertEquals(setOf(14L, 11L), fused.take(2).map { it.memoryId }.toSet())
        assertEquals(4, fused.size)
    }

    @Test
    fun `european formatters produce deterministic comma decimals and memory codes`() {
        assertEquals("MEM·014", EuropeanFormat.formatMemoryCode(14L))
        assertEquals("1,6 GB", EuropeanFormat.formatBytes(1_600_000_000L))
        assertEquals("48,4 MB", EuropeanFormat.formatBytes(48_400_000L))
        assertEquals("195 MB", EuropeanFormat.formatBytes(195_000_000L))
        assertEquals("€ 649,00", EuropeanFormat.formatEuro(64_900L))
    }
}
