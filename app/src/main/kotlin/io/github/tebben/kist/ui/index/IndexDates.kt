package io.github.tebben.kist.ui.index

import io.github.tebben.kist.core.model.KistClock
import java.time.LocalDate
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale

/**
 * Dates as the Index look writes them: day, month, year, with the month as a word so day and month can never be
 * mixed up (`22 Dec`, `Tue 22 Dec`, `22 Dec 2026`). Times stay 24-hour.
 */
internal object IxDates {
    fun parse(iso: String?): LocalDate? = iso?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    fun month(date: LocalDate): String = date.month.getDisplayName(DateTextStyle.SHORT, Locale.ENGLISH)

    fun weekday(date: LocalDate): String = date.dayOfWeek.getDisplayName(DateTextStyle.SHORT, Locale.ENGLISH)

    /** `22 Dec` */
    fun short(date: LocalDate): String = "${date.dayOfMonth} ${month(date)}"

    /** `22 Dec 2026` */
    fun full(date: LocalDate): String = "${short(date)} ${date.year}"

    /** `Tue 22 Dec`, with the year only when it is not this one. */
    fun day(date: LocalDate, today: LocalDate = KistClock.today()): String =
        "${weekday(date)} ${short(date)}" + if (date.year != today.year) " ${date.year}" else ""

    /** `Tue 22 Dec 2026` */
    fun long(date: LocalDate): String = "${weekday(date)} ${full(date)}"

    /** An ISO date from storage as `22 Dec 2026`; anything else is returned as it came. */
    fun fullOf(iso: String): String = parse(iso)?.let(::full) ?: iso

    private val isoDay = Regex("""\b((?:19|20)\d\d)-(0[1-9]|1[0-2])-(0[1-9]|[12]\d|3[01])\b""")
    private val isoMonth = Regex("""\b((?:19|20)\d\d)-(0[1-9]|1[0-2])\b(?![-\d])""")

    /** Rewrites year-month-day dates inside running text (a model's answer) as day month year: `2026-12-03` → `3 Dec 2026`. */
    fun inText(text: String): String {
        if ('-' !in text) return text
        val days = isoDay.replace(text) { m -> parse(m.value)?.let(::full) ?: m.value }
        return isoMonth.replace(days) { m ->
            runCatching { "${month(LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), 1))} ${m.groupValues[1]}" }.getOrDefault(m.value)
        }
    }
}
