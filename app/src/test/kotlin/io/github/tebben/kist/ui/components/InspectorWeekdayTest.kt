package io.github.tebben.kist.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InspectorWeekdayTest {

    @Test
    fun `iso date gives a three letter weekday`() {
        assertEquals("FRI", inspectorWeekday("2026-11-27"))
        assertEquals("WED", inspectorWeekday("2026-12-16"))
    }

    @Test
    fun `unparseable date gives no weekday`() {
        assertNull(inspectorWeekday("16-12-2026"))
        assertNull(inspectorWeekday(""))
    }
}
