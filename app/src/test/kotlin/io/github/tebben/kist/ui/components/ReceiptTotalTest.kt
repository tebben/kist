package io.github.tebben.kist.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ReceiptTotalTest {

    @Test
    fun `total is lifted out of the facts line`() {
        assertEquals(
            "Albert Heijn · 2026-12-16" to "€ 23,47",
            splitReceiptTotal("Albert Heijn · € 23,47 · 2026-12-16")
        )
        assertEquals("Jumbo" to "1.234,50", splitReceiptTotal("Jumbo · 1.234,50"))
        assertEquals("Albert Heijn groceries" to "€ 23,47", splitReceiptTotal("Albert Heijn groceries € 23,47"))
    }

    @Test
    fun `lines without an amount stay as they are`() {
        assertEquals("Albert Heijn · 2026-12-16" to null, splitReceiptTotal("Albert Heijn · 2026-12-16"))
        assertEquals("€ 23,47" to null, splitReceiptTotal("€ 23,47"))
        assertEquals("Paid € 34,50 at the garage" to null, splitReceiptTotal("Paid € 34,50 at the garage"))
    }
}
