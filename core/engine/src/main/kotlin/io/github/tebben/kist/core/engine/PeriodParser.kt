package io.github.tebben.kist.core.engine

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/** Inclusive calendar window parsed from a Dutch or English question. */
data class DateWindow(
    val start: LocalDate,
    val endInclusive: LocalDate,
    val label: String
) {
    operator fun contains(date: LocalDate): Boolean = !date.isBefore(start) && !date.isAfter(endInclusive)

    /** Days in the window, both ends included. */
    val days: Long get() = endInclusive.toEpochDay() - start.toEpochDay() + 1
}

/**
 * Reads the day or period a question is about: "yesterday", "5 december", "afgelopen vrijdag", "last weekend",
 * "in november", "sinds maart", "2025". One parser for agenda, spending and search, so they never disagree about
 * what "vorige week" means.
 *
 * A day or month without a year is the latest one that is not in the future, or with `preferFuture` the first one
 * from today on.
 */
object PeriodParser {

    private const val DEFAULT_RECENT_DAYS = 14L

    /** Start of "before 5 December": earlier than anything in an archive. */
    private val OPEN_START: LocalDate = LocalDate.of(1900, 1, 1)

    internal val monthNames = mapOf(
        "januari" to 1, "january" to 1, "januar" to 1,
        "februari" to 2, "february" to 2, "februar" to 2,
        "maart" to 3, "march" to 3, "märz" to 3, "maerz" to 3,
        "april" to 4,
        "mei" to 5, "mai" to 5,
        "juni" to 6, "june" to 6,
        "juli" to 7, "july" to 7,
        "augustus" to 8, "august" to 8,
        "september" to 9,
        "oktober" to 10, "october" to 10,
        "november" to 11,
        "december" to 12, "dezember" to 12
    )

    /** Month words next to a day number, where abbreviations ("5 dec") are safe too. */
    private val dayMonths = ReceiptFactExtractor.monthMap.filterKeys { it !in EventResolver.ambiguousMonthWords } + monthNames
    private val dayMonthNames = dayMonths.keys.joinToString("|")
    private val weekdayNames = EventResolver.weekdays.keys.joinToString("|")

    // region Explicit days

    private const val ORDINAL = """(?:st|nd|rd|th|ste|de|e)?"""
    private const val YEAR = """(?:,?\s+((?:19|20)\d{2})\b)?"""
    private const val RANGE = """(?:-|–|t/m|tm|tot\s+en\s+met|tot|to|until|till|through|en|and|of|or)"""

    private val isoDay = Regex("""\b((?:19|20)\d{2})-(\d{1,2})-(\d{1,2})\b""")
    private val numericDay = Regex("""\b(\d{1,2})[-/.](\d{1,2})[-/.]((?:19|20)\d{2})\b""")
    private val dayMonth = Regex("""(?i)(?<![\d.,/-])\b(\d{1,2})$ORDINAL\s+(?:of\s+)?($dayMonthNames)\b\.?$YEAR""")
    private val monthDay = Regex("""(?i)\b($dayMonthNames)\b\.?\s+(\d{1,2})$ORDINAL\b(?![\:.,]\d)$YEAR""")
    private val dayRangeMonth =
        Regex("""(?i)\b(\d{1,2})$ORDINAL\s*$RANGE\s*(\d{1,2})$ORDINAL\s+(?:of\s+)?($dayMonthNames)\b\.?$YEAR""")
    private val monthDayRange =
        Regex("""(?i)\b($dayMonthNames)\b\.?\s+(\d{1,2})$ORDINAL\s*$RANGE\s*(\d{1,2})$ORDINAL\b(?![\:.,]\d)$YEAR""")

    /** Right before an explicit day: everything up to it. */
    private val upTo = Regex("""(?i)\b(before|until|till|up\s+to|tot|vóór|voor)\s+(?:the\s+|de\s+)?$""")
    private val exclusiveUpTo = setOf("before", "vóór")

    // endregion
    // region Relative days and periods

    private val dayBeforeYesterday = Regex("""(?i)\b(?:day\s+before\s+yesterday|eergisteren)\b""")
    private val yesterday = Regex("""(?i)\b(?:yesterday|last\s+night|gister(?:en)?(?:avond|middag|ochtend|morgen|nacht)?)\b""")
    private val dayAfterTomorrow = Regex("""(?i)\b(?:day\s+after\s+tomorrow|overmorgen)\b""")
    private val todayWords = Regex("""(?i)\b(?:today|tonight|vandaag|vanavond|vanmiddag|vanochtend|vanmorgen)\b""")
    private val tomorrow = Regex("""(?i)(?<!'s\s)(?<!’s\s)\b(?:tomorrow|morgen(?:avond|middag|ochtend)?)\b""")
    private val daysAgo = Regex("""(?i)\b(\d{1,2}|[a-zé]{2,5})\s+(?:days\s+ago|dagen\s+geleden)\b""")

    private val weekday = Regex(
        """(?i)(?<!\bevery\s)(?<!\belke\s)(?<!\bblack\s)(?<!\bgood\s)(?<!\bgoede\s)""" +
            """\b(?:(last|past|previous|vorige|afgelopen|next|volgende|this|coming|upcoming|deze|komende|aanstaande|aankomende)""" +
            """(\s+week)?\s+)?($weekdayNames)(?:avond|middag|ochtend|morgen|nacht)?\b"""
    )
    private val pastWords = setOf("last", "past", "previous", "vorige", "afgelopen")
    private val nextWords = setOf("next", "volgende")
    private val thisWords = setOf("this", "deze")

    private val lastWeekend = Regex("""(?i)\b(?:last|past|vorig|afgelopen)\s+weekend\b""")
    private val nextWeekend = Regex("""(?i)\b(?:next|volgend)\s+weekend\b""")
    private val upcomingWeekend = Regex("""(?i)\b(?:upcoming|coming|komend|aankomend)\s+weekend\b""")
    private val thisWeekend = Regex("""(?i)\b(?:this|dit)\s+weekend\b""")
    private val nextWeek = Regex("""(?i)\b(?:next|volgende|komende)\s+week\b""")
    private val lastWeek = Regex("""(?i)\b(?:(?:last|vorige|afgelopen)\s+week|letzte\s+woche)\b""")
    private val thisWeek = Regex("""(?i)\b(?:(?:this|deze)\s+week|diese\s+woche)\b""")
    private val nextMonth = Regex("""(?i)\b(?:next\s+month|(?:volgende|komende)\s+maand)\b""")
    private val lastMonth = Regex("""(?i)\b(?:last\s+month|(?:vorige|afgelopen)\s+maand|letzten\s+monat)\b""")
    private val thisMonth = Regex("""(?i)\b(?:this\s+month|deze\s+maand|diesen\s+monat)\b""")
    private val lastYear = Regex("""(?i)\b(?:last\s+year|(?:vorig|afgelopen)\s+jaar|letztes\s+jahr)\b""")
    private val thisYear = Regex("""(?i)\b(?:this\s+year|dit\s+jaar|dieses\s+jahr)\b""")
    private val nextYear = Regex("""(?i)\b(?:next\s+year|(?:volgend|komend)\s+jaar)\b""")
    private val lastCount = Regex(
        """(?i)\b(?:last|past|afgelopen|laatste|vorige)\s+(\d{1,2}|[a-zé]{2,5})\s+(days|dagen|weeks|weken|months|maanden)\b"""
    )
    private val month = Regex("""(?i)\b(${monthNames.keys.joinToString("|")}|in\s+may|may(?=\s+\d{4}))\b(?:\s+((?:19|20)\d{2})\b)?""")
    private val year = Regex("""\b(20\d{2})\b""")
    private val recent = Regex("""(?i)\b(?:recent|recently|lately|onlangs|recentelijk)\b""")
    private val since = Regex("""(?i)\b(?:since|sinds|vanaf)\b""")

    // endregion

    /** Every way to name a period, for [names] and [strip]; longer phrases first. */
    private val all = listOf(
        dayRangeMonth, monthDayRange, isoDay, numericDay, dayMonth, monthDay, dayBeforeYesterday, dayAfterTomorrow, yesterday,
        todayWords, tomorrow, weekday, lastWeekend, nextWeekend, upcomingWeekend, thisWeekend, nextWeek, lastWeek, thisWeek,
        nextMonth, lastMonth, thisMonth, lastYear, thisYear, nextYear, month, year, recent
    )
    private val danglingPreposition = Regex(
        """(?i)(?:^|\s)(?:in|on|op|at|om|of|van|from|for|voor|during|tijdens|since|sinds|vanaf|before|until|tot)(?:\s+(?:the|de|het))?\s*$"""
    )

    /** The period [question] names, or `null`. Includes vague words ("lately") as the last two weeks. */
    fun parse(question: String, today: LocalDate, preferFuture: Boolean = false): DateWindow? =
        parseNamed(question, today, preferFuture)
            ?: DateWindow(today.minusDays(DEFAULT_RECENT_DAYS), today).takeIf { recent.containsMatchIn(question) }

    /** Like [parse] without vague words: exact enough to sum receipts over. */
    fun parseNamed(question: String, today: LocalDate, preferFuture: Boolean = false): DateWindow? {
        val isOpenEnded = since.containsMatchIn(question)
        val window = parseClosed(question.lowercase(), today, preferFuture && !isOpenEnded) ?: return null
        return if (isOpenEnded && !window.start.isAfter(today)) DateWindow(window.start, today) else window
    }

    /** True when [text] names a day or period in any form [parse] understands. */
    fun names(text: String): Boolean = all.any { it.containsMatchIn(text) } || countedPeriod(text) != null || daysAgoIn(text) != null

    /** [text] without the periods it names and the prepositions in front of them. */
    fun strip(text: String): String {
        var out = text
        for (pattern in listOf(lastCount, daysAgo) + all) {
            while (true) {
                val match = pattern.find(out) ?: break
                if (pattern === lastCount && countedPeriod(match.value) == null) break
                if (pattern === daysAgo && daysAgoIn(match.value) == null) break
                out = danglingPreposition.replace(out.substring(0, match.range.first), " ") + " " + out.substring(match.range.last + 1)
            }
        }
        return out.replace(Regex("""\s+"""), " ").replace(Regex("""\s+([?!.,])"""), "$1").trim()
    }

    private fun parseClosed(q: String, today: LocalDate, preferFuture: Boolean): DateWindow? {
        explicitDays(q, today, preferFuture)?.let { return it }

        when {
            dayBeforeYesterday.containsMatchIn(q) -> return day(today.minusDays(2))
            dayAfterTomorrow.containsMatchIn(q) -> return day(today.plusDays(2))
            yesterday.containsMatchIn(q) -> return day(today.minusDays(1))
            todayWords.containsMatchIn(q) -> return day(today)
            tomorrow.containsMatchIn(q) -> return day(today.plusDays(1))
        }
        daysAgoIn(q)?.let { return day(today.minusDays(it)) }
        weekdays(q, today, preferFuture)?.let { return it }

        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val saturday = monday.plusDays(5)
        val sunday = monday.plusDays(6)
        when {
            lastWeekend.containsMatchIn(q) -> return DateWindow(monday.minusDays(2), monday.minusDays(1))
            nextWeekend.containsMatchIn(q) -> return DateWindow(saturday.plusWeeks(1), sunday.plusWeeks(1))
            upcomingWeekend.containsMatchIn(q) -> {
                val start = if (today.dayOfWeek < DayOfWeek.SATURDAY) saturday else saturday.plusWeeks(1)
                return DateWindow(start, start.plusDays(1))
            }
            thisWeekend.containsMatchIn(q) -> return DateWindow(saturday, sunday)
            nextWeek.containsMatchIn(q) -> return DateWindow(monday.plusWeeks(1), sunday.plusWeeks(1))
            lastWeek.containsMatchIn(q) -> return DateWindow(monday.minusWeeks(1), sunday.minusWeeks(1))
            thisWeek.containsMatchIn(q) -> return if (preferFuture) DateWindow(today, sunday) else DateWindow(monday, today)
            nextMonth.containsMatchIn(q) -> return month(YearMonth.from(today).plusMonths(1))
            lastMonth.containsMatchIn(q) -> return month(YearMonth.from(today).minusMonths(1))
            thisMonth.containsMatchIn(q) -> return month(YearMonth.from(today))
        }

        countedPeriod(q)?.let { (count, unit) ->
            val start = when (unit) {
                'd' -> today.minusDays(count)
                'w' -> today.minusWeeks(count)
                else -> today.minusMonths(count)
            }
            return DateWindow(start, today)
        }

        month.find(q)?.let { m ->
            val monthValue = monthNames[m.groupValues[1]] ?: 5
            val yearValue = m.groupValues[2].toIntOrNull() ?: relativeYear(q, today) ?: when {
                preferFuture && monthValue < today.monthValue -> today.year + 1
                !preferFuture && monthValue > today.monthValue -> today.year - 1
                else -> today.year
            }
            return month(YearMonth.of(yearValue, monthValue))
        }
        return (relativeYear(q, today) ?: year.find(q)?.groupValues?.get(1)?.toInt())
            ?.let { DateWindow(LocalDate.of(it, 1, 1), LocalDate.of(it, 12, 31), it.toString()) }
    }

    /** Days written out with their month. Two of them ("1 november tot 15 december") are the span between them. */
    private fun explicitDays(q: String, today: LocalDate, preferFuture: Boolean): DateWindow? {
        fun range(year: String, month: String, from: String, to: String): DateWindow? {
            val end = resolveDay(year, month, to, q, today, preferFuture) ?: return null
            val start = safeDate(end.year, end.monthValue, from.toInt()) ?: return null
            return if (start.isAfter(end)) null else DateWindow(start, end)
        }
        dayRangeMonth.find(q)?.destructured?.let { (from, to, month, year) -> range(year, month, from, to) }?.let { return it }
        monthDayRange.find(q)?.destructured?.let { (month, from, to, year) -> range(year, month, from, to) }?.let { return it }

        val found = mutableListOf<Pair<Int, LocalDate>>()
        fun add(at: Int, date: LocalDate?) {
            if (date != null) found += at to date
        }
        isoDay.findAll(q).forEach { m ->
            val (y, mo, d) = m.destructured
            add(m.range.first, safeDate(y.toInt(), mo.toInt(), d.toInt()))
        }
        numericDay.findAll(q).forEach { m ->
            val (d, mo, y) = m.destructured
            add(m.range.first, safeDate(y.toInt(), mo.toInt(), d.toInt()) ?: safeDate(y.toInt(), d.toInt(), mo.toInt()))
        }
        dayMonth.findAll(q).forEach { m ->
            val (d, mo, y) = m.destructured
            add(m.range.first, resolveDay(y, mo, d, q, today, preferFuture))
        }
        if (found.isEmpty()) {
            monthDay.findAll(q).forEach { m ->
                val (mo, d, y) = m.destructured
                add(m.range.first, resolveDay(y, mo, d, q, today, preferFuture))
            }
        }
        if (found.isEmpty()) return null

        val first = found.minOf { it.second }
        val last = found.maxOf { it.second }
        if (first == last) {
            val limit = upTo.find(q.substring(0, found.first().first))?.groupValues?.get(1)
            if (limit != null) {
                val end = if (limit in exclusiveUpTo) last.minusDays(1) else last
                return DateWindow(OPEN_START, end, "the time up to $end")
            }
        }
        return DateWindow(first, last)
    }

    /** The weekday or weekdays [q] names; several ("vrijdag of zaterdag") are the span between them. */
    private fun weekdays(q: String, today: LocalDate, preferFuture: Boolean): DateWindow? {
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val days = weekday.findAll(q).map { m ->
            val (cue, week, name) = m.destructured
            val day = EventResolver.weekdays.getValue(name)
            val inThisWeek = monday.with(TemporalAdjusters.nextOrSame(day))
            when {
                // "last week Friday", "Friday last week"; "next Friday" is next week's, as in EventResolver.
                cue in pastWords && week.isEmpty() -> today.with(TemporalAdjusters.previous(day))
                cue in pastWords || lastWeek.containsMatchIn(q) -> inThisWeek.minusWeeks(1)
                cue in nextWords || nextWeek.containsMatchIn(q) -> inThisWeek.plusWeeks(1)
                (cue in thisWords && week.isNotEmpty()) || thisWeek.containsMatchIn(q) -> inThisWeek
                cue.isNotEmpty() || preferFuture -> today.with(TemporalAdjusters.nextOrSame(day))
                else -> today.with(TemporalAdjusters.previousOrSame(day))
            }
        }.toList()
        if (days.isEmpty()) return null
        return DateWindow(days.min(), days.max())
    }

    private fun resolveDay(year: String, month: String, day: String, q: String, today: LocalDate, preferFuture: Boolean): LocalDate? {
        val monthValue = dayMonths[month] ?: return null
        val dayValue = day.toInt()
        (year.toIntOrNull() ?: relativeYear(q, today))?.let { return safeDate(it, monthValue, dayValue) }
        // 29 February may be a few years away.
        return (0..8).firstNotNullOfOrNull { offset ->
            val date = safeDate(if (preferFuture) today.year + offset else today.year - offset, monthValue, dayValue)
            date?.takeIf { if (preferFuture) !it.isBefore(today) else !it.isAfter(today) }
        }
    }

    private fun relativeYear(q: String, today: LocalDate): Int? = when {
        lastYear.containsMatchIn(q) -> today.year - 1
        thisYear.containsMatchIn(q) -> today.year
        nextYear.containsMatchIn(q) -> today.year + 1
        else -> null
    }

    private fun countedPeriod(q: String): Pair<Long, Char>? = lastCount.find(q)?.let { m ->
        count(m.groupValues[1])?.let { it to m.groupValues[2].lowercase().first() }
    }

    private fun daysAgoIn(q: String): Long? = daysAgo.find(q)?.let { count(it.groupValues[1]) }

    private fun count(word: String): Long? =
        (word.toIntOrNull() ?: EventResolver.countWords[word.lowercase()])?.toLong()?.takeIf { it > 0 }

    private fun safeDate(year: Int, month: Int, day: Int): LocalDate? = runCatching { LocalDate.of(year, month, day) }.getOrNull()

    private fun day(date: LocalDate) = DateWindow(date, date)

    private fun month(ym: YearMonth) = DateWindow(ym.atDay(1), ym.atEndOfMonth(), ym.toString())

    private fun DateWindow(start: LocalDate, end: LocalDate) =
        DateWindow(start, end, if (start == end) start.toString() else "$start–$end")
}
