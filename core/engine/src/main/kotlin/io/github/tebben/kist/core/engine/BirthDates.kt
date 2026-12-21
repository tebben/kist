package io.github.tebben.kist.core.engine

import java.time.LocalDate

/**
 * Finds birth dates for the birthday and age hints Ask gives the model. A date only counts when a birth word stands
 * close to it on the same line ("geboren op 14 maart 1958", "Mom was born on 1964-05-12"): the model is told to
 * trust these hints, so an invoice or a garage code with an old date must never become somebody's birthday.
 */
object BirthDates {

    private val askPattern = Regex(
        """(?i)\b(?:birthdays?|birth\s+date|date\s+of\s+birth|born|age|how\s+old|verjaardag(?:en)?|jarig|geboren|""" +
            """geboortedatum|oud|leeftijd|geburtstag|wie\s+alt)\b"""
    )
    private val birthPattern = Regex(
        """(?i)\b(?:birthdays?|birth\s*date|date\s+of\s+birth|dob|born|verjaardag|jarig|geboren|geb|geboortedatum|""" +
            """geboortedag|geburtstag|geburtsdatum)\b"""
    )

    private val isoPattern = Regex("""(?<!\d)((?:18|19|20)\d{2})-(\d{1,2})-(\d{1,2})(?!\d)""")
    private val dayFirstPattern = Regex("""(?<!\d)(\d{1,2})[-/.](\d{1,2})[-/.]((?:18|19|20)\d{2})(?!\d)""")
    private val dayMonthPattern = Regex("""(?<!\d)(\d{1,2})(?:st|nd|rd|th|e)?\.?\s+(?:of\s+)?(\p{L}{3,10})\.?,?\s+((?:18|19|20)\d{2})(?!\d)""")
    private val monthDayPattern = Regex("""\b(\p{L}{3,10})\.?\s+(\d{1,2})(?:st|nd|rd|th)?,?\s+((?:18|19|20)\d{2})(?!\d)""")

    /** How far a birth word may stand before or after its date. */
    private const val MAX_BEFORE = 50
    private const val MAX_AFTER = 20

    fun isAskedFor(question: String): Boolean = askPattern.containsMatchIn(question)

    /** Birth dates in [text], in reading order. Numeric dates are read day first, as everywhere in Kist. */
    fun findIn(text: String, today: LocalDate): List<LocalDate> = text.lines().flatMap { line ->
        val births = birthPattern.findAll(line).map { it.range }.toList()
        if (births.isEmpty()) return@flatMap emptyList()
        datesIn(line)
            .filter { (range, date) ->
                !date.isAfter(today) && births.any { birth ->
                    if (birth.last < range.first) range.first - birth.last <= MAX_BEFORE else birth.first - range.last in 1..MAX_AFTER
                }
            }
            .map { it.second }
    }.distinct()

    private fun datesIn(line: String): List<Pair<IntRange, LocalDate>> {
        val iso = isoPattern.findAll(line).mapNotNull { m -> dated(m, year = 1, month = m.groupValues[2].toInt(), day = 3) }
        val dayFirst = dayFirstPattern.findAll(line).mapNotNull { m -> dated(m, year = 3, month = m.groupValues[2].toInt(), day = 1) }
        val dayMonth = dayMonthPattern.findAll(line).mapNotNull { m -> dated(m, year = 3, month = monthOf(m.groupValues[2]), day = 1) }
        val monthDay = monthDayPattern.findAll(line).mapNotNull { m -> dated(m, year = 3, month = monthOf(m.groupValues[1]), day = 2) }
        return (iso + dayFirst + dayMonth + monthDay).sortedBy { it.first.first }.toList()
    }

    private fun monthOf(name: String): Int? = ReceiptFactExtractor.monthMap[name.lowercase()]

    /** [year] and [day] are group numbers in [match]. */
    private fun dated(match: MatchResult, year: Int, month: Int?, day: Int): Pair<IntRange, LocalDate>? {
        month ?: return null
        return runCatching { LocalDate.of(match.groupValues[year].toInt(), month, match.groupValues[day].toInt()) }
            .getOrNull()?.let { match.range to it }
    }
}
