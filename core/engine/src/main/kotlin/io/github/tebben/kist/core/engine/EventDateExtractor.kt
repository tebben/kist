package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.EventDate
import java.time.LocalDate
import java.time.LocalTime

/**
 * Finds dates mentioned in memory text (ISO, D-M-Y, and NL/DE/EN/FR/IT month names, via
 * [ReceiptFactExtractor.parseDateInLine]) and pairs each with a time (`10:00`, `10.00`) on the same line.
 * Relative phrases ("zaterdag", "tomorrow") are not resolved: they depend on when a screenshot was taken.
 */
object EventDateExtractor {

    const val MAX_DATES = 10

    // `[\:` not `[:`: Android's ICU regex reads `[:` as a POSIX property (`[:alpha:]`) and throws on device.
    private val timePattern = Regex("""(?<![\d.,:])([01]?\d|2[0-3])[\:.]([0-5]\d)(?![\d.,:])""")

    fun extract(text: String): List<EventDate> {
        val found = linkedSetOf<EventDate>()
        for (line in text.lines()) {
            val iso = ReceiptFactExtractor.parseDateInLine(line) ?: continue
            val date = runCatching { LocalDate.parse(iso) }.getOrNull() ?: continue
            val time = timePattern.find(line)?.let { m ->
                LocalTime.of(m.groupValues[1].toInt(), m.groupValues[2].toInt())
            }
            found += EventDate(date, time)
            if (found.size >= MAX_DATES) break
        }
        return found.toList()
    }
}
