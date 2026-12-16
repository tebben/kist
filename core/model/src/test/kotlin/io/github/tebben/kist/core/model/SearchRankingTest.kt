package io.github.tebben.kist.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRankingTest {

    @Test
    fun `top of both lists scores full relevance and rank 1`() {
        val ranked = SearchRanking.rank(
            ftsIds = listOf(7L, 3L),
            vectorHits = listOf(RankedHit(7L, 0.9), RankedHit(9L, 0.4))
        )
        val (id, rank) = ranked.first()
        assertEquals(7L, id)
        assertEquals(1, rank.position)
        assertEquals(1.0, rank.relevance, 1e-9)
        assertTrue(rank.keywordMatch)
        assertEquals(0.9, rank.semanticScore!!, 1e-9)
    }

    @Test
    fun `positions follow fused order and single-source hits stay at or under half`() {
        val ranked = SearchRanking.rank(
            ftsIds = listOf(1L, 2L),
            vectorHits = listOf(RankedHit(2L, 0.8), RankedHit(5L, 0.6))
        )
        assertEquals(listOf(2L, 1L, 5L), ranked.map { it.first })
        assertEquals(listOf(1, 2, 3), ranked.map { it.second.position })

        val keywordOnly = ranked.first { it.first == 1L }.second
        assertTrue(keywordOnly.relevance <= 0.5)
        assertNull(keywordOnly.semanticScore)

        val vectorOnly = ranked.first { it.first == 5L }.second
        assertFalse(vectorOnly.keywordMatch)
        assertTrue(vectorOnly.relevance < keywordOnly.relevance)
    }

    @Test
    fun `duplicate ids count once so relevance never exceeds one`() {
        val ranked = SearchRanking.rank(
            ftsIds = listOf(4L, 4L, 8L),
            vectorHits = listOf(RankedHit(8L, 0.7), RankedHit(4L, 0.6), RankedHit(4L, 0.5))
        )
        assertEquals(listOf(4L, 8L), ranked.map { it.first })
        val second = ranked[1].second
        assertTrue(second.relevance < 1.0)
        assertEquals(0.6, ranked[0].second.semanticScore!!, 1e-9)
    }

    @Test
    fun `no hits gives no ranks`() {
        assertTrue(SearchRanking.rank(emptyList(), emptyList()).isEmpty())
    }
}
