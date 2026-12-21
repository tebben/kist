package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.QueryTokenizer
import java.text.Normalizer
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/** Inclusive calendar window parsed from a Dutch or English question. */
data class DateWindow(
    val start: LocalDate,
    val endInclusive: LocalDate,
    val label: String
) {
    operator fun contains(date: LocalDate): Boolean = !date.isBefore(start) && !date.isAfter(endInclusive)
}

/** Optional media filter when a capture-window query asks specifically for notes, photos, or receipts. */
enum class CaptureKindFilter { NOTES, PHOTOS, RECEIPTS }

/** Deterministic temporal intent recognized before running ordinary Ask synthesis. */
sealed interface TemporalIntent {
    data class Agenda(
        val window: DateWindow?,
        val topicTerms: List<String>,
        val nextOnly: Boolean
    ) : TemporalIntent

    data class CaptureWindow(
        val window: DateWindow,
        val kindFilter: CaptureKindFilter?
    ) : TemporalIntent
}

/** Resolved memories and deterministic prompt hint lines for a [TemporalIntent]. */
data class TemporalResult(
    val intent: TemporalIntent,
    val records: List<MemoryRecord>,
    val hints: List<String>,
    /**
     * True when the question asks for exactly these records and nothing else ("Welke afspraken heb ik volgende
     * week?"). When it also names a topic, the best search hits keep their places in the prompt next to them.
     */
    val isWholeQuestion: Boolean = true,
    /** Every memory a hint line names, so an answer built on the hints can cite it. */
    val hinted: List<MemoryRecord> = records
)

/**
 * Routes Dutch and English agenda/upcoming questions ("What's coming up this weekend?", "When is my next
 * appointment?", "Welke afspraken heb ik volgende week?") and capture-window questions ("What did I save
 * last week?", "Wat heb ik gisteren opgeslagen?", "What notes did I write this month?") deterministically.
 *
 * Specific-topic questions that happen to mention a time word (e.g. "What did I buy at Gamma in November?",
 * "Where did I park yesterday?") intentionally return `null` so normal hybrid retrieval handles them.
 */
object TemporalQueryRouter {

    private const val MAX_HINT_ITEMS = 8
    private const val MAX_NEXT_HINT_ITEMS = 3
    private const val MAX_TITLE_CHARS = 72
    private const val MAX_RECENT_DAYS = 90
    private const val DEFAULT_RECENT_DAYS = 14L

    private val combiningMarks = Regex("""\p{Mn}+""")

    private val monthNames = mapOf(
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
    private val futureMonthPattern = Regex(
        """(?i)\b(${monthNames.keys.joinToString("|")}|in\s+may|may(?=\s+\d{4}))\b(?:\s+(20\d{2}))?"""
    )

    private val todayPattern = Regex("""(?i)\b(?:today|vandaag)\b""")
    private val dayBeforeYesterdayPattern = Regex("""(?i)\b(?:day\s+before\s+yesterday|eergisteren)\b""")
    private val yesterdayPattern = Regex("""(?i)\b(?:yesterday|gisteren)\b""")
    private val dayAfterTomorrowPattern = Regex("""(?i)\b(?:day\s+after\s+tomorrow|overmorgen)\b""")
    private val tomorrowPattern = Regex("""(?i)(?<!'s\s)(?<!’s\s)\b(?:tomorrow|morgen(?:avond|middag|ochtend)?)\b""")
    private val thisWeekendPattern = Regex("""(?i)\b(?:this|dit)\s+weekend\b""")
    private val lastWeekendPattern = Regex("""(?i)\b(?:last|vorig|afgelopen)\s+weekend\b""")
    private val nextWeekendPattern = Regex("""(?i)\b(?:next|volgend)\s+weekend\b""")
    private val upcomingWeekendPattern = Regex("""(?i)\b(?:upcoming|komend)\s+weekend\b""")
    private val nextWeekPattern = Regex("""(?i)\b(?:next|volgende|komende)\s+week\b""")
    private val thisWeekPattern = Regex("""(?i)\b(?:this|deze)\s+week\b""")
    private val lastWeekPattern = Regex("""(?i)\b(?:last|vorige|afgelopen)\s+week\b""")
    private val nextMonthPattern = Regex("""(?i)\b(?:next\s+month|(?:volgende|komende)\s+maand)\b""")
    private val lastNDaysPattern = Regex("""(?i)\b(?:last|past|afgelopen)\s+(\d{1,2})\s+(?:days|dagen)\b""")
    private val recentPattern = Regex("""(?i)\b(?:recent|recently|lately|onlangs|recentelijk)\b""")

    private val agendaNouns = Regex(
        """(?i)\b(?:agenda|schedule|calendar|kalender|planning|plans|plannen|appointments?|afspra(?:ak|ken)|""" +
            """events?|evenement(?:en)?|concerts?|concerten|tickets?|kaartjes?|flights?|vlucht(?:en)?|""" +
            """deadlines?|meetings?|vergadering(?:en)?|trips?|reis|reizen|birthdays?|verjaardag(?:en)?)\b"""
    )
    private val upcomingCues = Regex(
        """(?i)\b(?:coming\s+up|upcoming|binnenkort|aankomende?|op\s+de\s+planning|op\s+het\s+programma|""" +
            """on\s+(?:my|the)\s+schedule|planned|gepland|scheduled|""" +
            """what'?s\s+(?:happening|next)|""" +
            """what'?s\s+on\s+(?:today|tomorrow|tonight|this|next|(?:my|the|our)\s+(?:agenda|calendar|schedule|planning))|""" +
            """wat\s+(?:staat\s+er|heb\s+ik|is\s+er)\s+(?:op\s+de\s+planning|gepland|binnenkort|vandaag|morgen|deze\s+week|volgende\s+week|dit\s+weekend|volgend\s+weekend)|""" +
            """what\s+do\s+i\s+have\s+(?:planned|scheduled|coming\s+up|today|tomorrow|this\s+weekend|this\s+week|next\s+week))\b"""
    )
    private val nextCues = Regex("""(?i)\b(?:next|eerstvolgende|volgende|komende)\b""")
    private val pastCues = Regex("""(?i)\b(?:did|was|were|had|went|bought|paid|geweest|ging|kocht|gekocht|betaald)\b""")
    private val singularNextPattern = Regex(
        """(?i)\b(?:appointment|afspraak|concert|flight|vlucht|event|evenement|meeting|vergadering|""" +
            """ticket|deadline|trip|reis|train|trein)\b|what'?s\s+next|wat\s+is\s+de\s+volgende|wanneer\s+is\s+mijn\s+volgende"""
    )

    private val captureVerbs = Regex(
        """(?i)\b(?:save|saved|capture|captured|add|added|store|stored|log|logged|record|recorded|""" +
            """write|wrote|written|note|noted|jot|jotted|take|took|taken|snap|snapped|upload|uploaded|""" +
            """share|shared|opslaan|opgeslagen|bewaar|bewaard|toevoegen|toegevoegd|vastleggen|vastgelegd|""" +
            """schrijven|geschreven|noteren|genoteerd|maken|gemaakt|delen|gedeeld)\b"""
    )
    private val archiveNouns = Regex(
        """(?i)\b(?:memor(?:y|ies)|herinnering(?:en)?|notes?|notities?|items?|things?|dingen|stuff|""" +
            """everything|alles|photos?|foto'?s|fotos|pictures?|screenshots?|receipts?|bonnetjes?|bonnen|""" +
            """files?|bestanden|documents?|documenten)\b"""
    )

    private val notesFilterRegex = Regex("""(?i)\b(?:notes?|notities?)\b""")
    private val photosFilterRegex = Regex("""(?i)\b(?:photos?|foto'?s|fotos|pictures?)\b""")
    private val receiptsFilterRegex = Regex("""(?i)\b(?:receipts?|bonnetjes?|bonnen)\b""")

    private val genericAgendaTerms = setOf(
        "agenda", "schedule", "calendar", "kalender", "planning", "plans", "plannen",
        "event", "events", "evenement", "evenementen",
        "appointment", "appointments", "afspraak", "afspraken",
        "upcoming", "coming", "next", "volgende", "volgend", "eerstvolgende", "komende", "komend",
        "binnenkort", "aankomend", "aankomende", "planned", "gepland", "scheduled", "happening",
        "staat", "heb", "hebben", "deze", "dit", "morgen", "morgenavond", "morgenmiddag", "morgenochtend",
        "overmorgen", "vandaag", "today", "tomorrow", "week", "weekend", "month", "maand",
        "year", "jaar", "do", "have", "er", "op", "het", "programma", "welke", "wat", "wanneer",
        "is", "my", "mijn", "de", "in", "on", "for", "allemaal", "nog", "all", "any", "anything", "got", "ik", "we", "me", "voor", "this", "that", "there", "are", "whats",
        "what's"
    ) + monthNames.keys

    private val captureIgnoredTerms = setOf(
        "save", "saved", "capture", "captured", "add", "added", "store", "stored", "log", "logged",
        "record", "recorded", "write", "wrote", "written", "note", "noted", "jot", "jotted",
        "take", "took", "taken", "snap", "snapped", "upload", "uploaded", "share", "shared",
        "opslaan", "opgeslagen", "bewaar", "bewaard", "toevoegen", "toegevoegd", "vastleggen", "vastgelegd",
        "schrijven", "geschreven", "noteren", "genoteerd", "maken", "gemaakt", "delen", "gedeeld",
        "memory", "memories", "herinnering", "herinneringen", "notes", "notitie", "notities",
        "item", "items", "thing", "things", "dingen", "stuff", "everything", "alles",
        "photo", "photos", "foto", "fotos", "picture", "pictures", "screenshot", "screenshots",
        "receipt", "receipts", "bon", "bonnetje", "bonnetjes", "bonnen",
        "file", "files", "bestand", "bestanden", "document", "documents", "documenten",
        // Time & helper words
        "today", "vandaag", "yesterday", "gisteren", "eergisteren", "tomorrow", "morgen", "overmorgen",
        "day", "days", "dag", "dagen", "before", "after", "week", "weekend", "month", "maand",
        "year", "jaar", "last", "past", "this", "deze", "dit", "vorig", "vorige", "afgelopen",
        "recent", "recently", "lately", "onlangs", "recentelijk",
        "heb", "ik", "je", "we", "wij", "zijn", "was", "waren", "heeft", "nog", "al", "allemaal",
        "er", "voor", "met", "naar", "bij", "in", "aan", "uit", "om", "over", "van", "did", "all",
        "any", "anything", "show", "list", "tell", "me", "toon", "geef", "laat", "zien",
        "welke", "wat", "hoe", "from", "during", "since", "in", "may"
    ) + monthNames.keys

    private val topicSynonyms: List<Set<String>> = listOf(
        setOf("concert", "concerts", "concerten", "optreden", "live", "poppodium", "show", "festival"),
        setOf("flight", "flights", "vlucht", "vluchten", "klm", "airport", "vlieg", "vliegen"),
        setOf("train", "trains", "trein", "treinen", "ns", "spoor", "station"),
        setOf("dentist", "tandarts", "tandartspraktijk"),
        setOf("doctor", "huisarts", "dokter", "arts", "ziekenhuis", "hospital"),
        setOf("birthday", "birthdays", "verjaardag", "verjaardagen", "jarig", "feest", "feestje", "party"),
        setOf("ticket", "tickets", "kaartje", "kaartjes", "entree"),
        setOf("meeting", "meetings", "vergadering", "vergaderingen", "call", "overleg")
    )

    /** Parses a relative or named calendar window from [question] anchored at [today]. */
    fun parseDateWindow(question: String, today: LocalDate, preferFuture: Boolean = false): DateWindow? {
        val q = question.lowercase()
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val saturday = monday.plusDays(5)
        val sunday = monday.plusDays(6)

        when {
            dayBeforeYesterdayPattern.containsMatchIn(q) -> {
                val d = today.minusDays(2)
                return DateWindow(d, d, d.toString())
            }
            dayAfterTomorrowPattern.containsMatchIn(q) -> {
                val d = today.plusDays(2)
                return DateWindow(d, d, d.toString())
            }
            yesterdayPattern.containsMatchIn(q) -> {
                val d = today.minusDays(1)
                return DateWindow(d, d, d.toString())
            }
            todayPattern.containsMatchIn(q) -> {
                return DateWindow(today, today, today.toString())
            }
            tomorrowPattern.containsMatchIn(q) -> {
                val d = today.plusDays(1)
                return DateWindow(d, d, d.toString())
            }
            lastWeekendPattern.containsMatchIn(q) -> {
                val start = monday.minusDays(2)
                val end = monday.minusDays(1)
                return DateWindow(start, end, "$start–$end")
            }
            nextWeekendPattern.containsMatchIn(q) -> {
                val start = saturday.plusWeeks(1)
                val end = sunday.plusWeeks(1)
                return DateWindow(start, end, "$start–$end")
            }
            upcomingWeekendPattern.containsMatchIn(q) -> {
                val start = if (today.dayOfWeek < DayOfWeek.SATURDAY) saturday else saturday.plusWeeks(1)
                val end = start.plusDays(1)
                return DateWindow(start, end, "$start–$end")
            }
            thisWeekendPattern.containsMatchIn(q) -> {
                return DateWindow(saturday, sunday, "$saturday–$sunday")
            }
            nextWeekPattern.containsMatchIn(q) -> {
                val start = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                val end = start.plusDays(6)
                return DateWindow(start, end, "$start–$end")
            }
            lastWeekPattern.containsMatchIn(q) -> {
                val start = monday.minusWeeks(1)
                val end = start.plusDays(6)
                return DateWindow(start, end, "$start–$end")
            }
            thisWeekPattern.containsMatchIn(q) -> {
                return if (preferFuture) {
                    DateWindow(today, sunday, "$today–$sunday")
                } else {
                    DateWindow(monday, today, "$monday–$today")
                }
            }
            nextMonthPattern.containsMatchIn(q) -> {
                val ym = YearMonth.from(today).plusMonths(1)
                return DateWindow(ym.atDay(1), ym.atEndOfMonth(), ym.toString())
            }
        }

        lastNDaysPattern.find(q)?.let { match ->
            val days = match.groupValues[1].toIntOrNull()?.coerceIn(1, MAX_RECENT_DAYS) ?: return@let
            val start = today.minusDays(days.toLong())
            return DateWindow(start, today, "$start–$today")
        }

        if (recentPattern.containsMatchIn(q)) {
            val start = today.minusDays(DEFAULT_RECENT_DAYS)
            return DateWindow(start, today, "$start–$today")
        }

        if (preferFuture) {
            futureMonthPattern.find(q)?.let { m ->
                val rawName = m.groupValues[1].removePrefix("in").trim()
                val monthValue = monthNames[rawName] ?: if (rawName == "may") 5 else return@let
                val explicitYear = m.groupValues[2].toIntOrNull()
                val yearValue = explicitYear ?: if (monthValue < today.monthValue) today.year + 1 else today.year
                val ym = YearMonth.of(yearValue, monthValue)
                return DateWindow(ym.atDay(1), ym.atEndOfMonth(), ym.toString())
            }
        }

        return SpendingAnalyzer.parsePeriod(q, today)?.let { p ->
            DateWindow(p.start, p.endInclusive, p.label)
        }
    }

    /** Classifies [question] into a temporal intent, or `null` when normal hybrid retrieval should run. */
    fun classify(question: String, today: LocalDate): TemporalIntent? {
        val trimmed = question.trim()
        if (trimmed.isEmpty()) return null

        val futureWindow = parseDateWindow(trimmed, today, preferFuture = true)
        val windowIsFutureCapable = futureWindow != null && !futureWindow.endInclusive.isBefore(today)
        val hasUpcoming = upcomingCues.containsMatchIn(trimmed)
        val hasAgendaNoun = agendaNouns.containsMatchIn(trimmed)
        val hasNext = nextCues.containsMatchIn(trimmed)
        val hasPast = pastCues.containsMatchIn(trimmed)

        if (hasUpcoming || (hasAgendaNoun && !hasPast && (hasNext || windowIsFutureCapable))) {
            val topicTerms = QueryTokenizer.contentTerms(trimmed, minLength = 3)
                .map(::fold)
                .filter { it !in genericAgendaTerms }
                .distinct()
            val nextOnly = hasNext && futureWindow == null && singularNextPattern.containsMatchIn(trimmed)
            return TemporalIntent.Agenda(
                window = futureWindow?.takeIf { !it.endInclusive.isBefore(today) },
                topicTerms = topicTerms,
                nextOnly = nextOnly
            )
        }

        val pastWindow = parseDateWindow(trimmed, today, preferFuture = false) ?: return null
        if (pastWindow.start.isAfter(today)) return null

        val hasCaptureVerb = captureVerbs.containsMatchIn(trimmed)
        val hasArchiveNoun = archiveNouns.containsMatchIn(trimmed)
        if (!hasCaptureVerb && !hasArchiveNoun) return null

        val residualTerms = QueryTokenizer.contentTerms(trimmed, minLength = 2)
            .map(::fold)
            .filter { it !in captureIgnoredTerms && !it.all(Char::isDigit) }
        if (residualTerms.isNotEmpty()) return null

        val kindFilter = when {
            notesFilterRegex.containsMatchIn(trimmed) -> CaptureKindFilter.NOTES
            photosFilterRegex.containsMatchIn(trimmed) -> CaptureKindFilter.PHOTOS
            receiptsFilterRegex.containsMatchIn(trimmed) -> CaptureKindFilter.RECEIPTS
            else -> null
        }
        return TemporalIntent.CaptureWindow(pastWindow, kindFilter)
    }

    /** Executes temporal routing against [searchSource] and returns records + deterministic prompt hints. */
    suspend fun resolve(
        question: String,
        today: LocalDate,
        spaceId: Long?,
        searchSource: MemorySearchSource,
        fallbackCandidates: List<MemoryRecord> = emptyList(),
        maxRecords: Int = 5
    ): TemporalResult? {
        val intent = classify(question, today) ?: return null
        return when (intent) {
            is TemporalIntent.Agenda -> resolveAgenda(intent, today, spaceId, searchSource, fallbackCandidates, maxRecords)
            is TemporalIntent.CaptureWindow -> resolveCaptureWindow(intent, spaceId, searchSource, fallbackCandidates, maxRecords)
        }
    }

    private suspend fun resolveAgenda(
        intent: TemporalIntent.Agenda,
        today: LocalDate,
        spaceId: Long?,
        searchSource: MemorySearchSource,
        fallbackCandidates: List<MemoryRecord>,
        maxRecords: Int
    ): TemporalResult {
        val pool = (searchSource.listEventCandidates(spaceId) + fallbackCandidates).distinctBy { it.raw.id }
        val allEvents = EventAgenda.resolveAll(pool, today)
        val window = intent.window
        val inWindow = allEvents.filter { row ->
            if (window != null) {
                !row.event.lastDate.isBefore(window.start) && !row.event.start.date.isAfter(window.endInclusive)
            } else {
                row.event.isUpcoming(today)
            }
        }.sortedWith(
            compareBy<DatedMemory> { it.event.start.date }
                .thenBy { it.event.start.time != null }
                .thenBy { it.event.start.time ?: LocalTime.MIN }
                .thenBy { it.record.raw.id }
        )

        val matching = inWindow.filter { intent.topicTerms.isNotEmpty() && matchesTopicTerms(it, intent.topicTerms) }
        // A topic no event is about: the events stay available as hints, but search answers the question.
        val topicMissed = intent.topicTerms.isNotEmpty() && matching.isEmpty()
        val selected = if (matching.isNotEmpty()) matching else inWindow

        val scopeLabel = window?.label ?: "upcoming"
        val hintLimit = if (intent.nextOnly) MAX_NEXT_HINT_ITEMS else MAX_HINT_ITEMS
        val hints = when {
            pool.isEmpty() -> emptyList()
            selected.isEmpty() -> listOf("Scheduled events (computed by Kist for $scopeLabel): none found.")
            else -> buildList {
                add(
                    if (intent.nextOnly) {
                        "Next upcoming event(s) (computed by Kist, soonest first):"
                    } else {
                        "Scheduled events (computed by Kist for $scopeLabel, soonest first):"
                    }
                )
                selected.take(hintLimit).forEach { row ->
                    val endSuffix = row.event.endDate?.let { " until $it" }.orEmpty()
                    val venueSuffix = row.event.venue?.let { " · venue: $it" }.orEmpty()
                    add(
                        "[${row.record.raw.code}] ${GroundedPromptBuilder.describeDate(row.event.start, today)}" +
                            "$endSuffix$venueSuffix · ${shortTitle(row.record)}"
                    )
                }
            }
        }
        return TemporalResult(
            intent = intent,
            records = if (topicMissed) emptyList() else selected.map { it.record }.take(maxRecords),
            hints = hints,
            isWholeQuestion = intent.topicTerms.isEmpty(),
            hinted = selected.take(hintLimit).map { it.record }
        )
    }

    private suspend fun resolveCaptureWindow(
        intent: TemporalIntent.CaptureWindow,
        spaceId: Long?,
        searchSource: MemorySearchSource,
        fallbackCandidates: List<MemoryRecord>,
        maxRecords: Int
    ): TemporalResult {
        val window = intent.window
        val fromSource = searchSource.listByCapturedDateRange(
            startDateIso = window.start.toString(),
            endDateIso = window.endInclusive.toString(),
            spaceId = spaceId,
            limit = maxRecords * 3
        )
        val rawInWindow = if (fromSource.isNotEmpty()) {
            fromSource
        } else {
            fallbackCandidates.filter { rec ->
                runCatching { LocalDate.parse(rec.raw.capturedDate) }.getOrNull()?.let { it in window } == true
            }
        }
        val filtered = when (intent.kindFilter) {
            CaptureKindFilter.NOTES -> rawInWindow.filter { it.raw.kind == MemoryKind.FACT }.ifEmpty { rawInWindow }
            CaptureKindFilter.PHOTOS -> rawInWindow.filter {
                it.raw.kind == MemoryKind.PHOTO || it.mediaType == MediaType.PHOTO || it.mediaType == MediaType.SCREENSHOT
            }.ifEmpty { rawInWindow }
            CaptureKindFilter.RECEIPTS -> rawInWindow.filter { it.mediaType == MediaType.RECEIPT }.ifEmpty { rawInWindow }
            null -> rawInWindow
        }

        val hints = if (filtered.isEmpty()) {
            listOf("Memories saved in ${window.label} (computed by Kist by effective date): none found.")
        } else {
            buildList {
                add("Memories saved in ${window.label} (computed by Kist by effective date, newest first; ${filtered.size} found):")
                filtered.take(MAX_HINT_ITEMS).forEach { rec ->
                    add("[${rec.raw.code}] ${rec.raw.capturedDate} ${rec.raw.capturedTime} · ${shortTitle(rec)}")
                }
            }
        }
        return TemporalResult(intent, filtered.take(maxRecords), hints, hinted = filtered.take(MAX_HINT_ITEMS))
    }

    private fun matchesTopicTerms(row: DatedMemory, topicTerms: List<String>): Boolean {
        val rec = row.record
        val haystack = fold(
            listOfNotNull(
                rec.raw.text,
                rec.raw.mediaName,
                rec.derived.ocrText,
                rec.derived.summary,
                rec.derived.tags.joinToString(" "),
                row.event.venue
            ).joinToString(" ")
        )
        val isTicket = rec.mediaType == MediaType.TICKET
        return topicTerms.any { term ->
            val group = topicSynonyms.firstOrNull { term in it }
            val candidates = group ?: setOf(term)
            if (isTicket && ("ticket" in candidates || "tickets" in candidates || "kaartje" in candidates)) {
                return@any true
            }
            candidates.any { candidate ->
                val stem = if (candidate.length >= 5 && candidate.endsWith("s")) candidate.dropLast(1) else candidate
                stem in haystack
            }
        }
    }

    private fun shortTitle(rec: MemoryRecord): String {
        val source = rec.raw.text.replace('\n', ' ').trim()
            .ifEmpty { rec.derived.summary?.replace('\n', ' ')?.trim().orEmpty() }
            .ifEmpty { rec.raw.mediaName.orEmpty() }
        return if (source.length <= MAX_TITLE_CHARS) source else source.take(MAX_TITLE_CHARS - 1).trimEnd() + "…"
    }

    private fun fold(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(combiningMarks, "")
            .replace('ø', 'o')
            .replace("ß", "ss")
}
