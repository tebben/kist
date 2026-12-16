package io.github.tebben.kist.core.model

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * A date (optionally with a time) mentioned inside a memory's text, e.g. "Om 10:00 op 2027-01-09" in a chat
 * screenshot or "geldig vanaf 1 januari 2027" in a letter. Stored in `derived_enrichments.event_dates` as
 * tokens (`2027-01-09` or `2027-01-09T10:00`).
 */
data class EventDate(val date: LocalDate, val time: LocalTime? = null) : Comparable<EventDate> {

    /** Storage token: ISO date, plus `THH:mm` when a time is known. */
    val token: String get() = time?.let { "${date}T${it.format(HH_MM)}" } ?: date.toString()

    /** European display: `2027-01-09 10:00` or `2027-01-09`. */
    val label: String get() = time?.let { "$date ${it.format(HH_MM)}" } ?: date.toString()

    override fun compareTo(other: EventDate): Int =
        compareValuesBy(this, other, { it.date }, { it.time ?: LocalTime.MIN })

    companion object {
        private val HH_MM = DateTimeFormatter.ofPattern("HH:mm")

        fun parse(token: String): EventDate? = runCatching {
            val parts = token.trim().split('T')
            EventDate(LocalDate.parse(parts[0]), parts.getOrNull(1)?.let { LocalTime.parse(it, HH_MM) })
        }.getOrNull()

        /** Dates from [dates] on or after [today], soonest first. */
        fun upcoming(dates: List<EventDate>, today: LocalDate): List<EventDate> =
            dates.filter { !it.date.isBefore(today) }.sorted()
    }
}
