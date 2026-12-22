package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.core.model.MemoryEvent
import io.github.tebben.kist.core.model.MemoryRecord
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** When reminders fire (Settings > Reminders). */
enum class ReminderTiming(val key: String, val label: String) {
    /** Timed events 1 h before, all-day events at 08:00 that day, due dates at 08:00 the day before. */
    ON_THE_DAY("on_the_day", "ON THE DAY"),

    /** [ON_THE_DAY] plus a 20:00 heads-up the evening before. */
    EVENING_AND_DAY("evening_and_day", "EVE + DAY"),

    /** Only 20:00 the evening before. */
    EVENING_BEFORE("evening_before", "EVE BEFORE");

    companion object {
        val DEFAULT = ON_THE_DAY
        fun fromKey(key: String?): ReminderTiming = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/** One memory that has an event, ready for planning. */
data class ReminderSource(val memoryId: Long, val title: String, val event: MemoryEvent)

/** One notification to post at [at]. */
data class PlannedReminder(
    val memoryId: Long,
    val at: LocalDateTime,
    val title: String,
    val text: String
) {
    /** Stable per memory, event and moment, so a reminder that fired is never posted twice. */
    val key: String get() = "$memoryId@$at"
}

/**
 * Turns memory events (see [EventResolver]) into local reminders. Pure JVM: the app schedules the earliest one with
 * AlarmManager, posts each when its time comes, and plans again. Nothing leaves the phone.
 */
object ReminderPlanner {

    val MORNING: LocalTime = LocalTime.of(8, 0)
    val EVENING: LocalTime = LocalTime.of(20, 0)
    const val LEAD_MINUTES = 60L

    /** The memory's event as a reminder source, or `null` when it has none (or the user marked it not an event). */
    fun sourceOf(record: MemoryRecord, today: LocalDate): ReminderSource? =
        EventResolver.resolve(record, today)?.let { ReminderSource(record.raw.id, titleOf(record, it.start.date), it) }

    /**
     * Short notification title: receipt facts, the user's words, else the AI summary or the text read off the media. The
     * day of the event ([eventDay]) is left out, since the text under it says when; other dates read as `22 Dec 2026`.
     */
    fun titleOf(record: MemoryRecord, eventDay: LocalDate? = null): String {
        val evidence = CitationParser.buildEvidenceTitle(record).lineSequence().first().trim()
        val cut = eventDay?.let { evidence.replaceFirst(eventStamp(it), "").replace(" ,", ",").trim(' ', ',', ';', ':', '-', '·') }
        val full = EuropeanFormat.datesInText(cut?.takeIf { it.length >= MIN_TITLE } ?: evidence)
        if (full.length <= MAX_TITLE) return full
        return full.take(MAX_TITLE).substringBeforeLast(' ').trimEnd(',', '.', ' ') + "…"
    }

    private fun eventStamp(day: LocalDate) =
        Regex("""\s*(?:\b(?:on|op|voor|before|by|at|om)\s+)?$day(?:\s*(?:at|om)?\s*\d{1,2}[.\:]\d{2})?""")

    /**
     * Every reminder after [after] for [sources], soonest first. A reminder is only planned while its event has not
     * ended, so a late plan never nags about something that is over.
     */
    fun plan(sources: List<ReminderSource>, timing: ReminderTiming, after: LocalDateTime): List<PlannedReminder> =
        sources.flatMap { source ->
            momentsFor(source.event, timing)
                .filter { it.isAfter(after) && !source.event.lastDate.isBefore(it.toLocalDate()) }
                .map { at -> PlannedReminder(source.memoryId, at, source.title, textFor(source.event, at)) }
        }.distinctBy { it.key }.sortedWith(compareBy({ it.at }, { it.memoryId }))

    /** The moments [event] reminds at under [timing]. */
    fun momentsFor(event: MemoryEvent, timing: ReminderTiming): List<LocalDateTime> {
        val day = event.start.date
        val time = event.start.time
        val eve = day.minusDays(1).atTime(EVENING)
        val onTheDay = when {
            event.isDue -> day.minusDays(1).atTime(MORNING)
            time != null -> day.atTime(time).minusMinutes(LEAD_MINUTES)
            else -> day.atTime(MORNING)
        }
        return when (timing) {
            ReminderTiming.ON_THE_DAY -> listOf(onTheDay)
            // A due date already reminds the day before; its evening heads-up would come right after.
            ReminderTiming.EVENING_AND_DAY -> if (event.isDue) listOf(onTheDay, day.atTime(MORNING)) else listOf(eve, onTheDay)
            ReminderTiming.EVENING_BEFORE -> listOf(eve)
        }.distinct().sorted()
    }

    /** `Today 20:00 · in 1 h · Paard, Den Haag`, `Due tomorrow · 21 Dec 2026`, `Tomorrow · until 20 Jul 2026`. */
    fun textFor(event: MemoryEvent, at: LocalDateTime): String {
        val days = ChronoUnit.DAYS.between(at.toLocalDate(), event.start.date)
        val dayWord = when (days) {
            0L -> "Today"
            1L -> "Tomorrow"
            else -> EuropeanFormat.formatDay(event.start.date)
        }
        val parts = mutableListOf<String>()
        if (event.isDue) {
            parts += if (days in 0L..1L) "Due ${dayWord.lowercase()}" else "Due"
            parts += EuropeanFormat.formatDay(event.start.date)
        } else {
            parts += listOfNotNull(dayWord, event.start.time?.toString()).joinToString(" ")
            event.start.time?.let { time ->
                val minutes = ChronoUnit.MINUTES.between(at, event.start.date.atTime(time))
                if (minutes in 1..LEAD_MINUTES * 3) parts += "in ${leadLabel(minutes)}"
            }
            event.endDate?.let { parts += "until ${EuropeanFormat.formatDay(it)}" }
        }
        event.venue?.let { parts += it }
        return parts.joinToString(" · ")
    }

    private fun leadLabel(minutes: Long): String =
        if (minutes % 60 == 0L) "${minutes / 60} h" else if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"

    private const val MAX_TITLE = 48
    private const val MIN_TITLE = 4
}
