package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.DateSource
import io.github.tebben.kist.core.model.DateSuggestion
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryEvent
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.MoneyText
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/**
 * Decides which memories are events and when, for the Vault DATES view. A memory can mention many dates (a receipt's
 * purchase date, an invoice date, "geldig vanaf 1 januari"); only some of those are events.
 *
 * What counts:
 * - a ticket's date;
 * - in notes, photos and screenshots: a date with a time, or a date next to an event word (afspraak, concert,
 *   verjaardag, deadline…);
 * - in receipts and documents: only a due date (vervaldatum, due date) or a date next to an event word, never the
 *   purchase or invoice date;
 * - date ranges (`18 t/m 20 juli`) as one event over several days;
 * - dates without a year (`vr 18 dec`) as the next such day after the memory was saved, or the last one before it when
 *   the note tells about it in the past ("het concert was op 3 december", see [EventTense]);
 * - in notes typed in Kist: relative days (`zaterdag`, `morgen`, `volgende week dinsdag`), read against the moment the
 *   note was saved, unless the note looks back ("afgelopen zaterdag") or tells a habit ("elke dinsdag"). Screenshots
 *   and documents are skipped: their "zaterdag" depends on when they were made.
 *
 * When several dates qualify, the primary one is: with a time and an event word, then with a time, then with an event
 * word; ties go to the soonest one from today on, else the latest one before.
 */
object EventResolver {

    private val eventWords = Regex(
        """(?i)\b(afspraak|appointment|tandarts|dentist|huisarts|dokter|doctor|arts|ziekenhuis|hospital|kapper|""" +
            """concert|festival|voorstelling|show|optreden|film|bioscoop|cinema|theater|theatre|wedstrijd|match|""" +
            """verjaardag|birthday|jarig|feest|feestje|verjaardagsfeest|party|bruiloft|wedding|diner|kerstdiner|dinner|etentje|lunch|borrel|kerstborrel|nieuwjaarsborrel|""" +
            """vergadering|meeting|overleg|deadline|vlucht|flight|vertrek|departure|check-?in|inchecken|""" +
            """reservering|reservation|aanvang|zaal open|deuren open|doors|apk|interview|sollicitatie|examen|exam|""" +
            """toets|vakantie|holiday|vacation|trip|reis|weekend|uitje|training|cursus|workshop|event)\b"""
    )

    private val dueWords = Regex(
        """(?i)(vervaldatum|verval\s*datum|te betalen v[oó]{1,2}r|uiterlijk|betalen v[oó]{1,2}r|betaal v[oó]{1,2}r|""" +
            """due date|payment due|pay before|pay by|due by|due on)"""
    )

    /** Lines that name when something was bought or issued: those dates are never the event. */
    private val issueWords = Regex(
        """(?i)(factuurdatum|factuur datum|besteldatum|orderdatum|aankoopdatum|datum aankoop|bestelling geplaatst|""" +
            """invoice date|order date|purchase date|date of issue|uitgiftedatum|afgedrukt|printed|kassabon)"""
    )

    private val yearlessPattern = Regex("""(?i)\b(\d{1,2})\s+([a-zà-ÿ]{3,10})\.?\b(?!\s*[,.]?\s*\d{4})""")

    private val rangePattern = Regex(
        """(?i)\b(\d{1,2})\s*(?:-|–|—|t/m|tm|tot en met|to|until|till)\s*(\d{1,2})\s+([a-zà-ÿ]{3,10})\.?(?:\s+(20\d{2}))?\b"""
    )

    private val venuePattern = Regex("""(?i)^\s*(locatie|location|venue|plaats|zaal|adres|address|waar|where)\s*[\:：]\s*(.+?)\s*$""")

    internal val weekdays: Map<String, DayOfWeek> = mapOf(
        "maandag" to DayOfWeek.MONDAY, "monday" to DayOfWeek.MONDAY,
        "dinsdag" to DayOfWeek.TUESDAY, "tuesday" to DayOfWeek.TUESDAY,
        "woensdag" to DayOfWeek.WEDNESDAY, "wednesday" to DayOfWeek.WEDNESDAY,
        "donderdag" to DayOfWeek.THURSDAY, "thursday" to DayOfWeek.THURSDAY,
        "vrijdag" to DayOfWeek.FRIDAY, "friday" to DayOfWeek.FRIDAY,
        "zaterdag" to DayOfWeek.SATURDAY, "saturday" to DayOfWeek.SATURDAY,
        "zondag" to DayOfWeek.SUNDAY, "sunday" to DayOfWeek.SUNDAY
    )

    internal val weekdayNames: Set<String> get() = weekdays.keys

    private val nextWeekDay = Regex(
        """(?i)\b(?:volgende week|next week|next)\s+(${weekdays.keys.joinToString("|")})"""
    )
    private val weekdayPattern = Regex(
        """(?i)\b(${weekdays.keys.joinToString("|")})(?:avond|middag|ochtend|morgen|nacht)?\b"""
    )
    internal val countWords: Map<String, Int> = mapOf(
        "een" to 1, "één" to 1, "a" to 1, "one" to 1, "twee" to 2, "two" to 2, "drie" to 3, "three" to 3,
        "vier" to 4, "four" to 4, "vijf" to 5, "five" to 5, "zes" to 6, "six" to 6, "zeven" to 7, "seven" to 7,
        "acht" to 8, "eight" to 8, "negen" to 9, "nine" to 9, "tien" to 10, "ten" to 10
    )

    /** `over 99 dagen` is a duration, not a plan. */
    private const val MAX_COUNT = 60L

    /**
     * `over 3 dagen`, `over twee weken`, `in 5 days`, `in a week`. Dutch "in 3 dagen" and English "over 3 days" say how
     * long something takes, not when it is.
     */
    private val inCountDays = Regex(
        """(?i)\b(?:over\s+(\d{1,2}|${countWords.keys.joinToString("|")})\s+(dagen|dag|weken|week)|""" +
            """in\s+(\d{1,2}|${countWords.keys.joinToString("|")})\s+(days|day|weeks|week))\b"""
    )
    private val dayAfterTomorrow = Regex("""(?i)\b(overmorgen|day after tomorrow)\b""")
    private val tomorrow = Regex("""(?i)\b(morgen(?:avond|middag|ochtend)?|tomorrow)\b""")

    /** Short month words that are also everyday words (Italian `set`, `mag`…): only trusted next to a year. */
    internal val ambiguousMonthWords = setOf("set", "gen", "mag", "ago", "dic", "lug", "ott", "giu", "mai", "mars")

    const val MAX_VENUE = 32

    /** The event of [record], or `null` when it is not one. The user's own fix (`UserEvent`) always wins. */
    fun resolve(record: MemoryRecord, today: LocalDate): MemoryEvent? {
        val fix = record.raw.userEvent
        if (fix != null) {
            val start = fix.start ?: return null
            val lines = listOfNotNull(record.raw.text, record.derived.ocrText).joinToString("\n").lines()
            return MemoryEvent(start, venue = venueIn(lines), isSetByUser = true)
        }
        return detect(record, today)
    }

    /** What Kist finds by itself, ignoring the user's fix: the "detected" date the inspector shows next to it. */
    fun detect(record: MemoryRecord, today: LocalDate): MemoryEvent? = resolve(
        kind = record.raw.kind,
        mediaType = record.mediaType,
        noteText = record.raw.text,
        ocrText = record.derived.ocrText,
        eventDates = eventDatesOf(record),
        savedDate = runCatching { LocalDate.parse(record.raw.savedDate) }.getOrElse { today },
        today = today
    )

    /**
     * The dates stored with [record]. Rows from before [ClockTimes] knew about amounts can hold a price as a time
     * (`12.50 euro`); those are read again from the text, unless it names no date itself.
     */
    private fun eventDatesOf(record: MemoryRecord): List<EventDate> {
        val stored = record.derived.eventDates
        if (stored.none { it.time != null }) return stored
        val text = listOfNotNull(record.raw.text, record.derived.ocrText).joinToString("\n")
        return if (MoneyText.find(text).isEmpty()) stored else EventDateExtractor.extract(text).ifEmpty { stored }
    }

    fun resolve(
        kind: MemoryKind,
        mediaType: MediaType?,
        noteText: String,
        ocrText: String?,
        eventDates: List<EventDate>,
        /** Day the memory was first saved (before any move to another day). */
        savedDate: LocalDate,
        today: LocalDate
    ): MemoryEvent? {
        val lines = listOfNotNull(noteText, ocrText).joinToString("\n").lines()
        val noteLines = noteText.lines().size
        val venue = venueIn(lines)
        val strict = mediaType == MediaType.RECEIPT || mediaType == MediaType.DOCUMENT
        val anyDate = mediaType == MediaType.TICKET

        val candidates = mutableListOf<Candidate>()
        for ((index, line) in lines.withIndex()) {
            if (line.isBlank()) continue
            val near = listOfNotNull(lines.getOrNull(index - 1), line, lines.getOrNull(index + 1)).joinToString(" ")
            val isDue = dueWords.containsMatchIn(line)
            if (issueWords.containsMatchIn(line) && !isDue) continue
            val hasEventWord = eventWords.containsMatchIn(near)

            val ownWords = index < noteLines
            rangeIn(line, savedDate, ownWords)?.let { (start, end) ->
                if (!strict || hasEventWord) {
                    candidates += Candidate(EventDate(start, timeFor(start, eventDates)), end, false, hasEventWord || anyDate, true)
                }
            }
            val date = dateIn(line, savedDate, ownWords) ?: continue
            if (candidates.any { it.endDate != null && it.start.date == date }) continue
            val time = timeIn(line) ?: timeFor(date, eventDates)
            val accepted = when {
                isDue -> true
                mediaType == MediaType.RECEIPT -> false
                anyDate -> true
                strict -> hasEventWord
                else -> time != null || hasEventWord
            }
            if (accepted) candidates += Candidate(EventDate(date, time), null, isDue, hasEventWord, false)
        }

        // Dates found by the extractor that no line above gave (stored before this resolver, or from text it no longer
        // has): same rules, with the event word looked for in the whole text.
        val seen = candidates.map { it.start.date }.toSet()
        val wholeHasEventWord = eventWords.containsMatchIn(lines.joinToString(" "))
        eventDates.filter { it.date !in seen }.forEach { date ->
            val accepted = when {
                mediaType == MediaType.RECEIPT -> false
                anyDate -> true
                strict -> wholeHasEventWord
                else -> date.time != null || wholeHasEventWord
            }
            if (accepted) candidates += Candidate(date, null, false, wholeHasEventWord, false)
        }

        if (candidates.isEmpty() && kind == MemoryKind.FACT && mediaType != MediaType.RECIPE) {
            relativeIn(noteText, savedDate)?.let { return MemoryEvent(it, venue = venue) }
        }
        val best = candidates.maxWithOrNull(
            compareBy<Candidate> { it.rank }.thenBy { -distance(it.start.date, today) }
        ) ?: return null
        return MemoryEvent(best.start, best.endDate, best.isDue, venue)
    }

    private data class Candidate(
        val start: EventDate,
        val endDate: LocalDate?,
        val isDue: Boolean,
        val hasEventWord: Boolean,
        val isRange: Boolean
    ) {
        val rank: Int get() = (if (start.time != null) 2 else 0) + (if (hasEventWord || isRange || isDue) 1 else 0)
    }

    /** Smaller is better: upcoming dates by days ahead, past dates after every upcoming one, latest first. */
    private fun distance(date: LocalDate, today: LocalDate): Long {
        val days = date.toEpochDay() - today.toEpochDay()
        return if (days >= 0) days else 100_000 - days
    }

    private fun dateIn(line: String, savedDate: LocalDate, ownWords: Boolean): LocalDate? {
        ReceiptFactExtractor.parseDateInLine(line)?.let { iso -> return runCatching { LocalDate.parse(iso) }.getOrNull() }
        for (m in yearlessPattern.findAll(line)) {
            val name = m.groupValues[2].lowercase()
            if (name in ambiguousMonthWords) continue
            val month = ReceiptFactExtractor.monthMap[name] ?: continue
            occurrence(m.groupValues[1].toInt(), month, savedDate, ownWords && tellsPast(line, m))?.let { return it }
        }
        return null
    }

    private fun rangeIn(line: String, savedDate: LocalDate, ownWords: Boolean): Pair<LocalDate, LocalDate>? {
        val m = rangePattern.find(line) ?: return null
        val month = ReceiptFactExtractor.monthMap[m.groupValues[3].lowercase()] ?: return null
        val from = m.groupValues[1].toInt()
        val to = m.groupValues[2].toInt()
        if (to <= from) return null
        val year = m.groupValues[4].toIntOrNull()
        val end = if (year != null) safeDate(year, month, to) else occurrence(to, month, savedDate, ownWords && tellsPast(line, m))
        end ?: return null
        val start = safeDate(end.year, month, from) ?: return null
        return start to end
    }

    private fun tellsPast(line: String, date: MatchResult): Boolean =
        EventTense.of(EventTense.sentenceAt(line, date.range.first)) == EventTense.PAST

    /** First [day]-[month] on or after [from], or with [past] the last one on or before it. */
    private fun occurrence(day: Int, month: Int, from: LocalDate, past: Boolean): LocalDate? {
        val thisYear = safeDate(from.year, month, day)
        if (past) return if (thisYear != null && !thisYear.isAfter(from)) thisYear else safeDate(from.year - 1, month, day)
        return if (thisYear != null && !thisYear.isBefore(from)) thisYear else safeDate(from.year + 1, month, day)
    }

    private fun safeDate(year: Int, month: Int, day: Int): LocalDate? = runCatching { LocalDate.of(year, month, day) }.getOrNull()

    private fun timeIn(line: String): LocalTime? = ClockTimes.first(line)

    /** The extractor pairs times from lines below a date (`Aanvang: 16:30`); reuse that. */
    private fun timeFor(date: LocalDate, eventDates: List<EventDate>): LocalTime? =
        eventDates.firstOrNull { it.date == date && it.time != null }?.time

    private fun relativeIn(text: String, savedDate: LocalDate): EventDate? {
        for (line in text.lines()) {
            val (at, date) = relativeDay(line, savedDate) ?: continue
            // "Afgelopen zaterdag" and "elke dinsdag" name a day, but nothing that is still to come.
            if (EventTense.of(EventTense.sentenceAt(line, at)) != EventTense.AHEAD) continue
            return EventDate(date, timeIn(line))
        }
        return null
    }

    /** Where [line] names a relative day, and the day it means when it lies ahead of [savedDate]. */
    private fun relativeDay(line: String, savedDate: LocalDate): Pair<Int, LocalDate>? {
        inCountDays.find(line)?.let { m ->
            val (count, unit) = m.groupValues.drop(1).filter { it.isNotEmpty() }
            val days = (count.toIntOrNull() ?: countWords.getValue(count.lowercase())).toLong()
            if (days in 1..MAX_COUNT) return m.range.first to savedDate.plusDays(days * if (unit.lowercase().startsWith("d")) 1L else 7L)
        }
        nextWeekDay.find(line)?.let { m ->
            val day = weekdays.getValue(m.groupValues[1].lowercase())
            return m.range.first to savedDate.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).with(TemporalAdjusters.nextOrSame(day))
        }
        dayAfterTomorrow.find(line)?.let { return it.range.first to savedDate.plusDays(2) }
        weekdayPattern.find(line)?.let { m ->
            return m.range.first to savedDate.with(TemporalAdjusters.next(weekdays.getValue(m.groupValues[1].lowercase())))
        }
        return tomorrow.findAll(line).firstOrNull { !isMorning(line, it) }?.let { it.range.first to savedDate.plusDays(1) }
    }

    /** "Morgen" as a part of the day: 's morgens, in de morgen, goedemorgen. */
    private fun isMorning(line: String, match: MatchResult): Boolean =
        match.value.equals("morgen", ignoreCase = true) && morningBefore.containsMatchIn(line.substring(0, match.range.first))

    private val morningBefore = Regex("""(?i)(?:'s|’s|\bde|\bgoede|\bgoeie|\bdeze|\belke|\biedere)\s*$""")

    /**
     * Dates the user may pick as [record]'s event in the EVENT DATE picker: every date in its text, past or ahead
     * (with the other reading of an ambiguous `02-03-2027`), upcoming ones first, minus [current].
     */
    fun suggestions(record: MemoryRecord, current: LocalDate?, today: LocalDate): List<DateSuggestion> {
        val text = listOfNotNull(record.raw.text, record.derived.ocrText).joinToString("\n")
        val found = DateSuggester.findInText(text).map { DateSuggestion(it.date, DateSource.TEXT, it.label ?: DateSource.TEXT.label, it.alternate) }
        val detected = detect(record, today)?.start?.date?.let { date ->
            DateSuggestion(date, DateSource.TEXT, "DETECTED", found.firstOrNull { it.date == date }?.alternate)
        }
        val seen = mutableSetOf<LocalDate>()
        return (listOfNotNull(detected) + found)
            .sortedBy { if (it.date.isBefore(today)) 1 else 0 }
            .filter { it.date != current && seen.add(it.date) }
            .take(DateSuggester.MAX_SUGGESTIONS)
    }

    private fun venueIn(lines: List<String>): String? = lines.firstNotNullOfOrNull { line ->
        venuePattern.find(line)?.groupValues?.get(2)?.trim()?.trimEnd('.', ',')?.takeIf { it.isNotEmpty() }
    }?.let { if (it.length > MAX_VENUE) it.take(MAX_VENUE - 1).trimEnd() + "…" else it }
}
