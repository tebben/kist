package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryEvent
import io.github.tebben.kist.core.model.MemoryKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class EventResolverTest {

    private val today = LocalDate.of(2026, 12, 19) // Saturday

    private fun resolve(
        note: String,
        ocr: String? = null,
        kind: MemoryKind = MemoryKind.FACT,
        type: MediaType? = null,
        saved: LocalDate = LocalDate.of(2026, 12, 17) // Thursday
    ): MemoryEvent? {
        val dates = EventDateExtractor.extract(listOfNotNull(note, ocr).joinToString("\n"))
        return EventResolver.resolve(kind, type, note, ocr, dates, saved, today)
    }

    @Test
    fun `ticket date with time on the line below`() {
        val event = resolve(
            "Concert Lucas Meijer",
            ocr = "Datum: Vr 18 sep 2026\nAanvang: 16:30\nLocatie: Paard, Den Haag",
            kind = MemoryKind.FILE,
            type = MediaType.TICKET
        )!!
        assertEquals(EventDate(LocalDate.of(2026, 9, 18), LocalTime.of(16, 30)), event.start)
        assertEquals("Paard, Den Haag", event.venue)
    }

    @Test
    fun `receipt purchase date is not an event`() {
        assertNull(resolve("", ocr = "Albert Heijn\n12-12-2026 14:33\nTotaal 34,85", kind = MemoryKind.IMAGE, type = MediaType.RECEIPT))
    }

    @Test
    fun `invoice due date is a DUE event, invoice date is not`() {
        val event = resolve(
            "",
            ocr = "Coolblue B.V.\nFactuurdatum: 01-12-2026\nVervaldatum: 31-12-2026\nTotaal 649,00",
            kind = MemoryKind.FILE,
            type = MediaType.DOCUMENT
        )!!
        assertTrue(event.isDue)
        assertEquals(LocalDate.of(2026, 12, 31), event.start.date)
    }

    @Test
    fun `note with date and time is an event`() {
        assertEquals(
            EventDate(LocalDate.of(2026, 12, 20), LocalTime.of(9, 30)),
            resolve("Tandarts 2026-12-20 09:30")!!.start
        )
    }

    @Test
    fun `bare date without time or event word is not an event`() {
        assertNull(resolve("Garantie geldig vanaf 1 januari 2027"))
    }

    @Test
    fun `year-less date takes the next such day after saving`() {
        val event = resolve("Concert vr 15 jan 20:00", saved = LocalDate.of(2026, 12, 17))!!
        assertEquals(LocalDate.of(2027, 1, 15), event.start.date)
        assertEquals(LocalTime.of(20, 0), event.start.time)
    }

    @Test
    fun `date range becomes one multi-day event`() {
        val event = resolve("Festival 15 t/m 17 januari", saved = LocalDate.of(2026, 12, 17))!!
        assertEquals(LocalDate.of(2027, 1, 15), event.start.date)
        assertEquals(LocalDate.of(2027, 1, 17), event.endDate)
        assertTrue(event.isOn(LocalDate.of(2027, 1, 16)))
    }

    @Test
    fun `weekday in a typed note resolves against the save day`() {
        // Saved Thursday 17 Dec: zaterdag = 19 Dec.
        assertEquals(LocalDate.of(2026, 12, 19), resolve("zaterdag verjaardag oma")!!.start.date)
        assertEquals(LocalDate.of(2026, 12, 20), resolve("Call Marieke about Sunday dinner")!!.start.date)
    }

    @Test
    fun `next week weekday and tomorrow`() {
        assertEquals(LocalDate.of(2026, 12, 22), resolve("volgende week dinsdag Marieke bellen")!!.start.date)
        assertEquals(LocalDate.of(2026, 12, 18), resolve("morgen kapper 14:00")!!.start.date)
        assertEquals(LocalTime.of(14, 0), resolve("morgen kapper 14:00")!!.start.time)
    }

    @Test
    fun `relative days are not read from screenshots`() {
        assertNull(resolve("", ocr = "Zaterdag verjaardag oma", kind = MemoryKind.IMAGE, type = MediaType.SCREENSHOT))
    }

    @Test
    fun `a todo without a day is not an event`() {
        assertNull(resolve("Niet vergeten artisjokharten bij de Lidl"))
    }

    @Test
    fun `primary date prefers a time, then the soonest upcoming`() {
        val event = resolve(
            "Besteld 2026-11-02\nVoorstelling 2027-01-09 20:15",
            kind = MemoryKind.FILE,
            type = MediaType.TICKET
        )!!
        assertEquals(LocalDate.of(2027, 1, 9), event.start.date)
        assertFalse(event.isDue)
    }

    @Test
    fun `dotted time, colon time, and full-width colon venue`() {
        val dotted = resolve("Concert 2027-01-09 20.15\nLocatie：Paard", kind = MemoryKind.FILE, type = MediaType.TICKET)!!
        assertEquals(EventDate(LocalDate.of(2027, 1, 9), LocalTime.of(20, 15)), dotted.start)
        assertEquals("Paard", dotted.venue)

        val colon = resolve("Concert 2027-01-09 20:15\nLocatie：Paard", kind = MemoryKind.FILE, type = MediaType.TICKET)!!
        assertEquals(EventDate(LocalDate.of(2027, 1, 9), LocalTime.of(20, 15)), colon.start)
        assertEquals("Paard", colon.venue)
    }

    @Test
    fun `italian month abbreviations without a year are ignored`() {
        assertNull(resolve("Bestel 2 set handdoeken voor de vakantie"))
    }

    @Test
    fun `over N dagen and in N weeks count from the save day`() {
        // Saved Thursday 17 Dec.
        assertEquals(LocalDate.of(2026, 12, 20), resolve("over 3 dagen tandarts")!!.start.date)
        assertEquals(LocalDate.of(2026, 12, 31), resolve("Over twee weken vergadering 10:00")!!.start.date)
        assertEquals(LocalTime.of(10, 0), resolve("Over twee weken vergadering 10:00")!!.start.time)
        assertEquals(LocalDate.of(2026, 12, 22), resolve("dinner with Sam in 5 days")!!.start.date)
        assertEquals(LocalDate.of(2026, 12, 24), resolve("in a week: pick up the bike")!!.start.date)
        assertNull(resolve("over 90 dagen is de garantie voorbij"))
    }

    @Test
    fun `dutch compound event words resolve without a time`() {
        val event = resolve("Lotte gebeld: kerstdiner bij ons op 25 december", saved = LocalDate.of(2026, 12, 17))!!
        assertEquals(LocalDate.of(2026, 12, 25), event.start.date)
    }
}
