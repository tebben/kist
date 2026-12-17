package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.EventDate
import java.time.LocalDate
import java.time.LocalTime

/**
 * Finds dates mentioned in memory text (ISO, D-M-Y, and NL/DE/EN/FR/IT month names, via
 * [ReceiptFactExtractor.parseDateInLine]) and pairs each with a time (`10:00`, `10.00`).
 *
 * The time is taken from the date's own line, or else from one of the next [TIME_LOOKAHEAD_LINES] non-blank
 * lines that holds no date of its own: tickets and PDF text layers put "Datum: Vr 18 sep 2026" and
 * "Aanvang: 16:30" on separate lines. A date found both with and without a time keeps only the timed one.
 * Relative phrases ("zaterdag", "tomorrow") are not resolved: they depend on when a screenshot was taken.
 */
object EventDateExtractor {

    const val MAX_DATES = 10
    const val TIME_LOOKAHEAD_LINES = 4

    // `[\:` not `[:`: Android's ICU regex reads `[:` as a POSIX property (`[:alpha:]`) and throws on device.
    private val timePattern = Regex("""(?<![\d.,:])([01]?\d|2[0-3])[\:.]([0-5]\d)(?![\d.,:])""")

    /** Lines below a date only lend it a colon time (`16:30`): a dotted `12.50` there is usually a price. */
    private val colonTimePattern = Regex("""(?<![\d.,:])([01]?\d|2[0-3])\:([0-5]\d)(?![\d.,:])""")

    fun extract(text: String): List<EventDate> {
        val lines = text.lines()
        val dates = lines.map { line ->
            ReceiptFactExtractor.parseDateInLine(line)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        }
        val found = linkedSetOf<EventDate>()
        for ((index, line) in lines.withIndex()) {
            val date = dates[index] ?: continue
            val time = timeIn(line) ?: timeBelow(lines, dates, index)
            found += EventDate(date, time)
            if (found.size >= MAX_DATES) break
        }
        val timed = found.filter { it.time != null }.map { it.date }.toSet()
        return found.filter { it.time != null || it.date !in timed }
    }

    private fun timeIn(line: String, pattern: Regex = timePattern): LocalTime? = pattern.find(line)?.let { m ->
        LocalTime.of(m.groupValues[1].toInt(), m.groupValues[2].toInt())
    }

    /** First time on the lines just below [index], stopping at the next date. */
    private fun timeBelow(lines: List<String>, dates: List<LocalDate?>, index: Int): LocalTime? {
        var seen = 0
        for (i in index + 1 until lines.size) {
            if (lines[i].isBlank()) continue
            if (dates[i] != null || ++seen > TIME_LOOKAHEAD_LINES) return null
            timeIn(lines[i], colonTimePattern)?.let { return it }
        }
        return null
    }
}
