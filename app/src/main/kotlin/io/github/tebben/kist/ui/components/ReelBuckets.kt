package io.github.tebben.kist.ui.components

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** One day-bar group of the Stream and Vault reels: a stable [key] and the engraved [title]. */
internal data class ReelBucket(val key: String, val title: String, val live: Boolean = false)

/**
 * Groups a capture date the way people talk about time: TODAY, YESTERDAY, THIS WEEK, LAST WEEK
 * (Monday-based calendar weeks), then the month name (`NOVEMBER`), with the year only for
 * earlier years (`NOVEMBER 2025`). The list is sorted newest first, so each bucket stays contiguous.
 */
internal fun reelBucketFor(day: LocalDate?, today: LocalDate): ReelBucket {
    if (day == null) return ReelBucket("other", "EARLIER")
    if (day == today) return ReelBucket("today", "TODAY", live = true)
    if (day == today.minusDays(1)) return ReelBucket("yesterday", "YESTERDAY")
    val thisMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    if (day < today && day >= thisMonday) return ReelBucket("this-week", "THIS WEEK")
    if (day < thisMonday && day >= thisMonday.minusWeeks(1)) return ReelBucket("last-week", "LAST WEEK")
    val month = day.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH).uppercase(Locale.ENGLISH)
    val title = if (day.year == today.year) month else "$month ${day.year}"
    return ReelBucket("ym-${day.year}-${day.monthValue}", title)
}
