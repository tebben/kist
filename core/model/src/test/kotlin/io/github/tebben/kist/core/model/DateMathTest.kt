package io.github.tebben.kist.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DateMathTest {

    @Test
    fun `calculates mom next birthday and turning age accurately`() {
        val momDob = LocalDate.of(1964, 5, 12)
        val today = LocalDate.of(2026, 12, 16)

        val result = DateMath.calculateNextBirthday(momDob, today)

        assertEquals(LocalDate.of(2027, 5, 12), result.nextBirthday)
        assertEquals(63, result.turningAge)
        assertFalse(result.isToday)
    }

    @Test
    fun `handles upcoming birthday later in same year`() {
        val dob = LocalDate.of(1990, 12, 25)
        val today = LocalDate.of(2026, 12, 16)

        val result = DateMath.calculateNextBirthday(dob, today)

        assertEquals(LocalDate.of(2026, 12, 25), result.nextBirthday)
        assertEquals(36, result.turningAge)
        assertFalse(result.isToday)
    }

    @Test
    fun `marks birthday happening today`() {
        val dob = LocalDate.of(1961, 12, 16)
        val today = LocalDate.of(2026, 12, 16)

        val result = DateMath.calculateNextBirthday(dob, today)

        assertEquals(today, result.nextBirthday)
        assertEquals(65, result.turningAge)
        assertTrue(result.isToday)
    }

    @Test
    fun `handles leap day birthdays safely on non-leap years`() {
        val leapDob = LocalDate.of(2000, 2, 29)
        val today = LocalDate.of(2026, 12, 16)

        val result = DateMath.calculateNextBirthday(leapDob, today)

        assertEquals(LocalDate.of(2027, 2, 28), result.nextBirthday)
        assertEquals(27, result.turningAge)
    }

    @Test
    fun `resolves relative yesterday and today expressions against capture date`() {
        val captureDate = LocalDate.of(2026, 7, 14)

        assertEquals(
            LocalDate.of(2026, 7, 14),
            DateMath.resolveRelativeDateText("Today we ate at Da Michele in Napoli", captureDate)
        )
        assertEquals(
            LocalDate.of(2026, 7, 13),
            DateMath.resolveRelativeDateText("Yesterday we arrived in Naples", captureDate)
        )
        assertEquals(
            LocalDate.of(2026, 3, 14),
            DateMath.resolveRelativeDateText("Bought dishwasher on 2026-03-14", captureDate)
        )
    }
}
