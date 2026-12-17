package io.github.tebben.kist.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** ADR 0016: photo matches are a third RRF list, thinned so weak photos do not ride along with every query. */
class PhotoHitsTest {

    @Test
    fun `filter drops everything when even the best photo is weak`() {
        assertTrue(PhotoHitFilter.keep(listOf(RankedHit(1, 0.62), RankedHit(2, 0.58))).isEmpty())
    }

    @Test
    fun `filter keeps photos close to the best and caps the count`() {
        val hits = listOf(RankedHit(1, 0.80), RankedHit(2, 0.76), RankedHit(3, 0.70), RankedHit(4, 0.79))
        assertEquals(listOf(1L, 4L, 2L), PhotoHitFilter.keep(hits).map { it.memoryId })
        val many = (1L..20L).map { RankedHit(it, 0.78) }
        assertEquals(PhotoHitFilter.MAX_HITS, PhotoHitFilter.keep(many).size)
    }

    @Test
    fun `photo hits fuse by rank, so a low cosine still lifts the photo`() {
        // Text cosines run higher than text-to-image ones; ranking by rank keeps the photo in play.
        val ranked = SearchRanking.rank(
            ftsIds = listOf(10L),
            vectorHits = listOf(RankedHit(10L, 0.86), RankedHit(11L, 0.81)),
            imageHits = listOf(RankedHit(20L, 0.74))
        )
        val ids = ranked.map { it.first }
        assertEquals(10L, ids.first())
        assertTrue(ids.indexOf(20L) < ids.indexOf(11L))
        val photo = ranked.first { it.first == 20L }.second
        assertEquals(0.74, photo.photoScore!!, 1e-9)
        assertNull(photo.semanticScore)
        assertNull(ranked.first { it.first == 10L }.second.photoScore)
    }

    @Test
    fun `without image hits fusion is unchanged`() {
        val fts = listOf(1L, 2L)
        val vec = listOf(RankedHit(2L, 0.8), RankedHit(3L, 0.5))
        assertEquals(HybridRanker.fuseReciprocalRank(fts, vec), HybridRanker.fuseReciprocalRank(fts, vec, imageHits = emptyList()))
    }
}
