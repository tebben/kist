package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** Which notes put something on the calendar. All saved Thursday 17 December 2026, looked at on Saturday the 19th. */
class EventTenseTest {

    private val today = LocalDate.of(2026, 12, 19)

    private fun dayOf(note: String): LocalDate? = EventResolver.resolve(testRecord(1, note), today)?.start?.date

    @Test
    fun `looking back is not an event to come`() {
        listOf(
            "Afgelopen zaterdag met Sanne gewandeld",
            "Vorige week dinsdag bij oma geweest",
            "Last Friday we went to the beach",
            "Zaterdag heerlijk gegeten bij Da Michele",
            "Boek uitgelezen op zondag"
        ).forEach { assertEquals(it, null, dayOf(it)) }
    }

    @Test
    fun `a habit is not one event`() {
        listOf("Elke dinsdag vuilnis buiten zetten", "Every Monday stand-up", "Dinsdags gesloten").forEach { assertEquals(it, null, dayOf(it)) }
    }

    @Test
    fun `plans stay events, also when told in the past tense`() {
        val saturday = LocalDate.of(2026, 12, 19)
        listOf(
            "Zaterdag eten bij oma",
            "De afspraak was verzet naar zaterdag",
            "Kaartjes gekocht voor zaterdag",
            "Last minute tickets, Saturday at the Paard",
            "Zaterdag de was doen",
            "Dinner with Sam on Saturday"
        ).forEach { assertEquals(it, saturday, dayOf(it)) }
    }

    @Test
    fun `each sentence has its own tense`() {
        assertEquals(LocalDate.of(2026, 12, 19), dayOf("Gisteren was gezellig. Zaterdag eten bij oma"))
    }

    @Test
    fun `morgen as a part of the day is not tomorrow`() {
        assertEquals(LocalDate.of(2026, 12, 18), dayOf("Morgen tandarts"))
        listOf("Goede morgen", "'s morgens medicijnen", "In de morgen koffie").forEach { assertEquals(it, null, dayOf(it)) }
    }

    @Test
    fun `how long something takes is not when it is`() {
        assertEquals(null, dayOf("Het boek in 3 dagen lezen"))
        assertEquals(LocalDate.of(2026, 12, 20), dayOf("Over 3 dagen tandarts"))
        assertEquals(LocalDate.of(2026, 12, 20), dayOf("Dentist in 3 days"))
    }

    @Test
    fun `a day without a year follows the tense`() {
        assertEquals(LocalDate.of(2026, 12, 3), dayOf("Het concert was op 3 december"))
        assertEquals(LocalDate.of(2027, 1, 3), dayOf("Concert op 3 januari"))
        assertEquals(LocalDate.of(2026, 1, 3), dayOf("Het concert was op 3 januari"))
    }

    @Test
    fun `a price is not a time`() {
        val note = EventResolver.resolve(testRecord(1, "Lunch 2026-12-23, 12.50 euro"), today)!!
        assertEquals(null, note.start.time)
        assertEquals(LocalTime.of(9, 30), EventResolver.resolve(testRecord(1, "Tandarts 2026-12-23 9.30, 12.50 euro"), today)!!.start.time)
        // Rows indexed before the fix stored the price.
        val old = listOf(EventDate(LocalDate.of(2026, 12, 23), LocalTime.of(12, 50)))
        assertEquals(null, EventResolver.resolve(testRecord(1, "Lunch 2026-12-23, 12.50 euro", eventDates = old), today)!!.start.time)
    }

    @Test
    fun `a price does not cost a memory the stored date its text leaves out`() {
        val stored = listOf(EventDate(LocalDate.of(2026, 12, 18), LocalTime.of(20, 0)))
        val ticket = testRecord(
            1, "Concert in Paard", "Aanvang 20:00\nPrijs € 24,50", MemoryKind.FILE, MediaType.TICKET, eventDates = stored
        )
        assertEquals(stored.single(), EventResolver.resolve(ticket, today)!!.start)
    }

    @Test
    fun `two photos without a note on one day are two agenda entries`() {
        val photos = listOf("Concert Lucas Meijer", "Museum Voorlinden").mapIndexed { i, name ->
            testRecord(i + 1L, "Captured image", "$name\nDatum: 23 december 2026\nEntree", MemoryKind.IMAGE, MediaType.TICKET)
        }
        assertEquals(2, EventAgenda.resolveAll(photos, today).size)
    }
}
