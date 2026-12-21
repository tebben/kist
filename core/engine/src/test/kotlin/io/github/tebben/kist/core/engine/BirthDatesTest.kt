package io.github.tebben.kist.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BirthDatesTest {

    private val today = LocalDate.of(2026, 12, 18)
    private fun find(text: String) = BirthDates.findIn(text, today).map { it.toString() }

    @Test
    fun `only whole words ask for a birthday or age`() {
        listOf("Hoe oud wordt papa?", "Wanneer is mam jarig?", "What will be her age?", "When was Lotte born?")
            .forEach { assertTrue(it, BirthDates.isAskedFor(it)) }
        listOf("What is the garage code?", "Waar staat de storage box?", "Wie houdt van koud water?", "What was the message?")
            .forEach { assertFalse(it, BirthDates.isAskedFor(it)) }
    }

    @Test
    fun `reads every date style next to a birth word`() {
        assertEquals(listOf("1964-05-12", "1961-11-03"), find("Mom was born on 1964-05-12. Dad was born on 1961-11-03."))
        assertEquals(listOf("1958-03-14"), find("Papa is geboren op 14 maart 1958"))
        assertEquals(listOf("1964-05-12"), find("Mam geb. 12-05-1964"))
        assertEquals(listOf("1990-07-02"), find("Lotte's birthday: July 2nd, 1990"))
        assertEquals(listOf("2024-06-01"), find("Neefje geboren 1 juni 2024"))
    }

    @Test
    fun `a date without a birth word close by is no birth date`() {
        assertTrue(find("Garage code is 4471, opened 2019-05-12").isEmpty())
        assertTrue(find("Verjaardag van mam: cadeau kopen\nFactuurdatum 14-03-2020").isEmpty())
        assertTrue(find("Uitgerekend: geboren rond 1 maart 2027").isEmpty())
    }
}
