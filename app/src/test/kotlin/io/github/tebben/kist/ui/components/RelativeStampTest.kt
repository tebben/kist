package io.github.tebben.kist.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class RelativeStampTest {

    private val today = LocalDate.of(2026, 12, 16)

    private fun stamp(date: String) = relativeStamp(date, "19:42", today)

    @Test
    fun `today and yesterday keep the time`() {
        assertEquals("today 19:42", stamp("2026-12-16"))
        assertEquals("yesterday 19:42", stamp("2026-12-15"))
    }

    @Test
    fun `recent days and weeks are compact without spaces`() {
        assertEquals("3D AGO", stamp("2026-12-13"))
        assertEquals("6D AGO", stamp("2026-12-10"))
        assertEquals("1W AGO", stamp("2026-12-09"))
        assertEquals("3W AGO", stamp("2026-11-19"))
    }

    @Test
    fun `four weeks and older fall back to the iso date`() {
        assertEquals("2026-11-18", stamp("2026-11-18"))
        assertEquals("2025-07-29", stamp("2025-07-29"))
    }

    @Test
    fun `future or unparsable dates are shown as stored`() {
        assertEquals("2026-12-20", stamp("2026-12-20"))
        assertEquals("unknown 19:42", stamp("unknown"))
    }
}
