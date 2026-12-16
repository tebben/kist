package io.github.tebben.kist.core.model

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class StreamPagingTest {

    @Test
    fun `full window means more rows may exist`() {
        assertTrue(StreamPaging.hasMore(loadedCount = 60, limit = 60))
        assertFalse(StreamPaging.hasMore(loadedCount = 42, limit = 60))
    }

    @Test
    fun `loads more only near the end of a full window`() {
        assertFalse(StreamPaging.shouldLoadMore(lastVisibleIndex = 10, loadedCount = 60, limit = 60))
        assertTrue(StreamPaging.shouldLoadMore(lastVisibleIndex = 44, loadedCount = 60, limit = 60))
        assertTrue(StreamPaging.shouldLoadMore(lastVisibleIndex = 59, loadedCount = 60, limit = 60))
    }

    @Test
    fun `never loads more once the vault is exhausted or nothing is visible`() {
        assertFalse(StreamPaging.shouldLoadMore(lastVisibleIndex = 41, loadedCount = 42, limit = 60))
        assertFalse(StreamPaging.shouldLoadMore(lastVisibleIndex = -1, loadedCount = 60, limit = 60))
        assertFalse(StreamPaging.shouldLoadMore(lastVisibleIndex = 0, loadedCount = 0, limit = 60))
    }

    @Test
    fun `scrolling through 1000 memories loads them in pages, not all at once`() {
        val total = 1000
        var limit = StreamPaging.PAGE_SIZE
        var loads = 1
        var maxWindow = 0
        // Simulate scrolling one card at a time to the very bottom.
        for (lastVisible in 0 until total) {
            val loaded = minOf(limit, total)
            maxWindow = maxOf(maxWindow, loaded)
            if (StreamPaging.shouldLoadMore(minOf(lastVisible, loaded - 1), loaded, limit)) {
                limit = StreamPaging.nextLimit(limit)
                loads++
            }
        }
        assertEquals(total, minOf(limit, total))
        assertEquals(17, loads) // 60, 120, ... 1020: the last page comes back short.
        assertFalse(StreamPaging.hasMore(minOf(limit, total), limit))
    }

    @Test
    fun `thumbnail decode for a 50 MP photo stays small`() {
        // Pixel 8 Pro main camera: 8160 x 6120. Cards decode to at most 512 px on the long side.
        val sample = ImageViewportMath.sampleSizeFor(8160, 6120, 512)
        assertEquals(16, sample)
        assertTrue(8160 / sample <= 512)
    }
}
