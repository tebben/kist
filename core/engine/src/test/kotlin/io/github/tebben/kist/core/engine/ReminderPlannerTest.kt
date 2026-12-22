package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.MemoryEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class ReminderPlannerTest {

    private val concert = MemoryEvent(EventDate(LocalDate.of(2026, 12, 23), LocalTime.of(20, 0)), venue = "Paard, Den Haag")
    private val birthday = MemoryEvent(EventDate(LocalDate.of(2026, 12, 24), null))
    private val bill = MemoryEvent(EventDate(LocalDate.of(2026, 12, 28), null), isDue = true)
    private val festival = MemoryEvent(EventDate(LocalDate.of(2026, 12, 21), null), endDate = LocalDate.of(2026, 12, 23))

    private fun at(day: Int, hour: Int, minute: Int = 0) = LocalDateTime.of(2026, 12, day, hour, minute)

    @Test
    fun `on the day - timed 1 h before, all-day at 08-00, due the morning before`() {
        assertEquals(listOf(at(23, 19)), ReminderPlanner.momentsFor(concert, ReminderTiming.ON_THE_DAY))
        assertEquals(listOf(at(24, 8)), ReminderPlanner.momentsFor(birthday, ReminderTiming.ON_THE_DAY))
        assertEquals(listOf(at(27, 8)), ReminderPlanner.momentsFor(bill, ReminderTiming.ON_THE_DAY))
    }

    @Test
    fun `evening and day adds a 20-00 heads-up, due adds the morning itself`() {
        assertEquals(listOf(at(22, 20), at(23, 19)), ReminderPlanner.momentsFor(concert, ReminderTiming.EVENING_AND_DAY))
        assertEquals(listOf(at(27, 8), at(28, 8)), ReminderPlanner.momentsFor(bill, ReminderTiming.EVENING_AND_DAY))
        assertEquals(listOf(at(23, 20)), ReminderPlanner.momentsFor(birthday, ReminderTiming.EVENING_BEFORE))
    }

    @Test
    fun `plan keeps only future moments, soonest first`() {
        val sources = listOf(
            ReminderSource(1, "Concert", concert),
            ReminderSource(2, "Verjaardag oma", birthday),
            ReminderSource(3, "Energierekening", bill)
        )
        val plan = ReminderPlanner.plan(sources, ReminderTiming.EVENING_AND_DAY, after = at(23, 9))
        assertEquals(listOf(at(23, 19), at(23, 20), at(24, 8), at(27, 8), at(28, 8)), plan.map { it.at })
        assertEquals(listOf(1L, 2L, 2L, 3L, 3L), plan.map { it.memoryId })
    }

    @Test
    fun `a moment that already passed is not planned again`() {
        val plan = ReminderPlanner.plan(listOf(ReminderSource(1, "Concert", concert)), ReminderTiming.ON_THE_DAY, after = at(23, 19))
        assertTrue(plan.isEmpty())
    }

    @Test
    fun `notification text`() {
        assertEquals("Today 20:00 · in 1 h · Paard, Den Haag", ReminderPlanner.textFor(concert, at(23, 19)))
        assertEquals("Tomorrow 20:00 · Paard, Den Haag", ReminderPlanner.textFor(concert, at(22, 20)))
        assertEquals("Today", ReminderPlanner.textFor(birthday, at(24, 8)))
        assertEquals("Due tomorrow · 28 Dec 2026", ReminderPlanner.textFor(bill, at(27, 8)))
        assertEquals("Today · until 23 Dec 2026", ReminderPlanner.textFor(festival, at(21, 8)))
    }

    @Test
    fun `the title leaves out the day the text already gives, and writes other dates in full`() {
        fun title(text: String) = ReminderPlanner.titleOf(testRecord(1, text), LocalDate.of(2026, 12, 23))
        assertEquals("Tandarts", title("Tandarts 2026-12-23"))
        assertEquals("Tandarts, dr. Kuipers", title("Tandarts 2026-12-23 09:30, dr. Kuipers"))
        assertEquals("Paspoort verloopt 3 Jan 2027", title("Paspoort verloopt 2027-01-03"))
    }
}
