package io.github.tebben.kist.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class MoneyTextTest {

    private fun cents(text: String) = MoneyText.find(text).map { it.cents }

    @Test
    fun `thousands and cents are told apart`() {
        assertEquals(listOf(129_900L), cents("Bank € 1.299,00"))
        assertEquals(listOf(129_900L), cents("Bank €1.299"))
        assertEquals(listOf(129_950L), cents("Sofa EUR 1,299.50"))
        assertEquals(listOf(1_250L), cents("Lunch 12.50 euro"))
        assertEquals(listOf(500L), cents("Koffie € 5,-"))
        assertEquals(listOf(1_250L, 300L), cents("€12,50 en €3"))
    }

    @Test
    fun `numbers without a currency, or of another shape, are not amounts`() {
        listOf("12.50", "om 9.30", "MEM 014", "europa 2026", "€ 12,345,6").forEach { assertEquals(it, emptyList<Long>(), cents(it)) }
    }

    @Test
    fun `the range covers the amount and nothing else`() {
        val text = "Bank € 1.299,00 bij Loods 5"
        assertEquals("€ 1.299,00", text.substring(MoneyText.find(text).single().range))
    }

    @Test
    fun `iso dates in text read as the interface writes them`() {
        assertEquals("Van 3 Dec 2026 tot 14 Jan 2027", EuropeanFormat.datesInText("Van 2026-12-03 tot 2027-01-14"))
        assertEquals("2026-02-31", EuropeanFormat.datesInText("2026-02-31"))
    }
}
