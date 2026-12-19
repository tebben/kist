package io.github.tebben.kist.core.model

import java.time.LocalDate

/**
 * The one event a memory stands for, as shown in the Vault DATES view: a concert, an appointment, a birthday, a
 * bill to pay. Derived at read time from the memory's text and type (see `EventResolver`); a memory can mention many
 * dates but has at most one event.
 */
data class MemoryEvent(
    /** First day (and time, when known). */
    val start: EventDate,
    /** Last day of a multi-day event (`18 t/m 20 juli`), or `null` for a one-day event. */
    val endDate: LocalDate? = null,
    /** True for a payment deadline (vervaldatum, due date): the tile reads DUE instead of the weekday. */
    val isDue: Boolean = false,
    /** Where it happens, when the text names it (`Locatie: Paard, Den Haag`); never the place it was saved. */
    val venue: String? = null,
    /** True when the user picked this date (`memory_user_events`) instead of Kist finding it. */
    val isSetByUser: Boolean = false
) {
    val lastDate: LocalDate get() = endDate ?: start.date

    /** True when the event runs on [day] (any day of a range). */
    fun isOn(day: LocalDate): Boolean = !day.isBefore(start.date) && !day.isAfter(lastDate)

    /** True when the event has not ended before [today]. */
    fun isUpcoming(today: LocalDate): Boolean = !lastDate.isBefore(today)
}

/**
 * The user's own call on a memory's event, kept in the `memory_user_events` overlay (ADR 0023) and never touched by
 * enrichment or re-index: a date ([start]), or "not an event" ([start] = `null`).
 */
data class UserEvent(val start: EventDate?) {
    val isNotEvent: Boolean get() = start == null
}
