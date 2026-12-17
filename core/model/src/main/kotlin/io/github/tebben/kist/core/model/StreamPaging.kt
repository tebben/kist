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

    /**
     * The window size that shows the card at [position] (0 = newest) with a page of [prefetch] cards
     * below it, so a just-saved memory that sorts far down can be scrolled to. Never shrinks [limit].
     */
    fun limitToInclude(position: Int, limit: Int, pageSize: Int = PAGE_SIZE, prefetch: Int = PREFETCH_DISTANCE): Int {
        if (position < 0 || position + prefetch < limit) return limit
        val pages = (position + prefetch) / pageSize + 1
        return maxOf(limit, pages * pageSize)
    }

    /**
     * Scroll decision after the user saves a memory that sits at [cardIndex] (memory cards only, from 0):
     * the newest one goes to the very top (above any banner too); a card further down is brought to the
     * top of the viewport unless it is already fully on screen. `null` leaves the list where it is.
     */
    fun scrollTargetForSaved(cardIndex: Int, leadingItems: Int, alreadyVisible: Boolean): Int? = when {
        cardIndex < 0 -> null
        cardIndex == 0 -> 0
        alreadyVisible -> null
        else -> cardIndex + leadingItems
    }
}
