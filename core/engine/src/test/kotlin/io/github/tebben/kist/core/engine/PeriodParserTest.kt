package io.github.tebben.kist.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PeriodParserTest {

    // A Friday.
    private val today = LocalDate.of(2026, 12, 18)

    private fun label(question: String, preferFuture: Boolean = false) = PeriodParser.parse(question, today, preferFuture)?.label

    @Test
    fun `a day with its month is that day, not the whole month`() {
        listOf(
            "Wat heb ik op 5 december gedaan?", "What did I do on December 5?", "on the 5th of December", "op 5 dec", "2026-12-05",
            "op 5-12-2026", "December 5th, 2026", "5 december 2026 om 20:00", "op 5 december 20:00"
        ).forEach { assertEquals(it, "2026-12-05", label(it)) }
        assertEquals("2025-12-24", label("Wat deden we op 24 december?"))
        assertEquals("2026-12-24", label("Wat doen we op 24 december?", preferFuture = true))
        assertEquals("2025-12-05", label("5 december vorig jaar"))
        assertEquals("2026-05-02", label("on 2 May"))
        assertEquals("2024-02-29", label("op 29 februari"))
    }

    @Test
    fun `ranges and open ends cover every day they name`() {
        assertEquals("2026-11-01–2026-11-15", label("Hoeveel heb ik van 1 tot 15 november uitgegeven?"))
        assertEquals("2026-11-01–2026-11-15", label("between November 1 and 15"))
        assertEquals("2026-11-20–2026-12-05", label("tussen 20 november en 5 december"))
        assertEquals("2026-11-01–2026-12-18", label("sinds november"))
        assertEquals("2026-12-05–2026-12-18", label("since 5 December"))
        assertEquals(LocalDate.of(2026, 12, 4), PeriodParser.parse("before 5 December", today)!!.endInclusive)
        assertEquals(LocalDate.of(2026, 12, 5), PeriodParser.parse("until 5 December", today)!!.endInclusive)
    }

    @Test
    fun `weekdays are read backwards or forwards`() {
        assertEquals("2026-12-14", label("Wat heb ik maandag gekocht?"))
        assertEquals("2026-12-21", label("Welke afspraken heb ik maandag?", preferFuture = true))
        assertEquals("2026-12-11", label("What did I buy last Friday?"))
        assertEquals("2026-12-11", label("Wat deed ik vorige week vrijdag?"))
        assertEquals("2026-12-08", label("Tuesday last week"))
        assertEquals("2026-12-22", label("volgende week dinsdag"))
        assertEquals("2026-12-19", label("komende zaterdag"))
        assertEquals("2026-12-16", label("woensdagavond"))
        listOf("What do I do every Monday?", "Wat kocht ik op Black Friday?", "Hoe laat is yoga op maandagen?").forEach { assertNull(it, label(it)) }
    }

    @Test
    fun `counted and relative periods`() {
        assertEquals("2026-12-04–2026-12-18", label("the last 2 weeks"))
        assertEquals("2026-09-18–2026-12-18", label("afgelopen drie maanden"))
        assertEquals("2026-12-15", label("3 dagen geleden"))
        assertEquals("2026-12-17", label("last night"))
        assertEquals("2026-12-18", label("vanavond"))
        assertEquals("2025-11", label("in november vorig jaar"))
        assertEquals("2027", label("volgend jaar"))
        assertNull(label("How many days ago was that?"))
        assertNull(PeriodParser.parseNamed("Wat heb ik onlangs betaald?", today))
    }

    @Test
    fun `strip removes the period and its preposition`() {
        assertEquals("How much did I spend at Albert Heijn?", PeriodParser.strip("How much did I spend at Albert Heijn in November?"))
        assertEquals("Hoeveel heb ik uitgegeven?", PeriodParser.strip("Hoeveel heb ik op 5 december uitgegeven?"))
        assertEquals("Welke afspraken heb ik?", PeriodParser.strip("Welke afspraken heb ik volgende week?"))
        assertTrue(PeriodParser.names("de laatste 3 weken"))
        assertFalse(PeriodParser.names("Wat is de wifi code?"))
    }
}
