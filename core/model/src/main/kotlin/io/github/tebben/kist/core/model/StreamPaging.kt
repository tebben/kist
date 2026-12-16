package io.github.tebben.kist.core.model

/**
 * Windowed Stream loading: the Stream shows the newest [PAGE_SIZE] memories and grows by a page when
 * the user scrolls within [PREFETCH_DISTANCE] cards of the end. Background refreshes and the
 * pending-enrichment poll only re-read the loaded window, never the whole vault.
 */
object StreamPaging {
    const val PAGE_SIZE = 60
    const val PREFETCH_DISTANCE = 15

    /** More rows may exist when the last load filled the whole window. */
    fun hasMore(loadedCount: Int, limit: Int): Boolean = loadedCount >= limit

    /**
     * `true` when the last visible card is within [prefetch] of the loaded end and more rows may exist.
     * [lastVisibleIndex] counts memory cards only, from 0; `-1` means nothing is visible yet.
     */
    fun shouldLoadMore(
        lastVisibleIndex: Int,
        loadedCount: Int,
        limit: Int,
        prefetch: Int = PREFETCH_DISTANCE
    ): Boolean {
        if (lastVisibleIndex < 0 || loadedCount == 0) return false
        if (!hasMore(loadedCount, limit)) return false
        return lastVisibleIndex >= loadedCount - 1 - prefetch
    }

    /** The next window size; never shrinks and grows by one [pageSize]. */
    fun nextLimit(limit: Int, pageSize: Int = PAGE_SIZE): Int = limit + pageSize
}
