package io.github.tebben.kist.ui.components

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class ReelBucketsTest {
    // Saturday
    private val today = LocalDate.parse("2026-12-19")

    private fun title(date: String) = reelBucketFor(LocalDate.parse(date), today).title

    @Test
    fun namesDaysWeeksAndMonths() {
        assertEquals("TODAY", title("2026-12-19"))
        assertEquals("YESTERDAY", title("2026-12-18"))
        assertEquals("THIS WEEK", title("2026-12-14"))
        assertEquals("LAST WEEK", title("2026-12-13"))
        assertEquals("LAST WEEK", title("2026-12-07"))
        assertEquals("DECEMBER", title("2026-12-06"))
        assertEquals("NOVEMBER", title("2026-11-30"))
        assertEquals("NOVEMBER 2025", title("2025-11-02"))
        assertEquals("EARLIER", reelBucketFor(null, today).title)
    }

    @Test
    fun mondayHasNoThisWeekBucketBeyondToday() {
        val monday = LocalDate.parse("2026-12-14")
        assertEquals("YESTERDAY", reelBucketFor(LocalDate.parse("2026-12-13"), monday).title)
        assertEquals("LAST WEEK", reelBucketFor(LocalDate.parse("2026-12-12"), monday).title)
        assertEquals("LAST WEEK", reelBucketFor(LocalDate.parse("2026-12-07"), monday).title)
        assertEquals("DECEMBER", reelBucketFor(LocalDate.parse("2026-12-06"), monday).title)
    }

    @Test
    fun futureDatesFallIntoTheirMonth() {
        assertEquals("JANUARY 2027", title("2027-01-05"))
    }
}
