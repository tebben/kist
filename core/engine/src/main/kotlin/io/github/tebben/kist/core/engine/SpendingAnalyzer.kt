package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryRecord
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/** Inclusive date range a spending question is about. */
data class SpendingPeriod(val start: LocalDate, val endInclusive: LocalDate, val label: String) {
    operator fun contains(date: LocalDate): Boolean = !date.isBefore(start) && !date.isAfter(endInclusive)
}

/** A question that asks for money spent, with its optional period. */
data class SpendingQuestion(val text: String, val period: SpendingPeriod?, val asksTotal: Boolean)

/** One receipt reduced to what aggregation needs. */
data class ReceiptSpend(
    val record: MemoryRecord,
    val store: String?,
    val cents: Long,
    val currency: String?,
    val date: LocalDate
)

/** Exact result over every matching receipt; [totals] has one entry per currency. */
data class SpendingSummary(
    val question: SpendingQuestion,
    val storeLabel: String?,
    val receipts: List<ReceiptSpend>,
    val totals: Map<String?, Long>
)

/**
 * Answers "how much did I spend …" exactly. Retrieval hands the model only a few memories, so a model-made
 * sum silently misses receipts. This sums every matching receipt deterministically and gives the model the
 * result as a hint, the same way [DateMath][io.github.tebben.kist.core.model.DateMath] handles birthdays.
 *
 * It only runs for questions with a spending verb **and** a scope (a period, a known store name, or an
 * explicit "total"), so "how much did the dishwasher cost?" still goes through normal retrieval.
 */
object SpendingAnalyzer {

    private const val MAX_HINT_ROWS = 10

    private val spendIntent = Regex(
        """(?i)\b(?:how\s+much|hoeveel|wie\s*viel|spent|spend|spending|uitgegeven|uitgaven|besteed|ausgegeben|bezahlt|betaald|paid|kosten|expenses)\b"""
    )
    private val totalWords = Regex("""(?i)\b(?:in\s+totaal|totaal|total|altogether|samen|insgesamt|gesamt)\b""")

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
    private val monthPattern = Regex("""(?i)\b(${monthNames.keys.joinToString("|")}|in\s+may|may(?=\s+\d{4}))\b(?:\s+(\d{4}))?""")
    private val yearPattern = Regex("""\b(20\d{2})\b""")

    /** `null` when [question] is not about money spent. */
    fun parse(question: String, today: LocalDate): SpendingQuestion? {
        if (!spendIntent.containsMatchIn(question)) return null
        return SpendingQuestion(question, parsePeriod(question.lowercase(), today), totalWords.containsMatchIn(question))
    }

    fun parsePeriod(q: String, today: LocalDate): SpendingPeriod? {
        fun month(ym: YearMonth) = SpendingPeriod(ym.atDay(1), ym.atEndOfMonth(), ym.toString())
        fun year(y: Int) = SpendingPeriod(LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31), y.toString())
        val thisMonth = YearMonth.from(today)
        when {
            Regex("""\b(?:vorige|afgelopen)\s+maand\b|\blast\s+month\b|\bletzten\s+monat\b""").containsMatchIn(q) ->
                return month(thisMonth.minusMonths(1))
            Regex("""\bdeze\s+maand\b|\bthis\s+month\b|\bdiesen\s+monat\b""").containsMatchIn(q) -> return month(thisMonth)
            Regex("""\b(?:vorige|afgelopen)\s+week\b|\blast\s+week\b|\bletzte\s+woche\b""").containsMatchIn(q) -> {
                val start = today.minusWeeks(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                return SpendingPeriod(start, start.plusDays(6), "$start–${start.plusDays(6)}")
            }
            Regex("""\bdeze\s+week\b|\bthis\s+week\b|\bdiese\s+woche\b""").containsMatchIn(q) -> {
                val start = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                return SpendingPeriod(start, today, "$start–$today")
            }
            Regex("""\bvorig\s+jaar\b|\blast\s+year\b|\bletztes\s+jahr\b""").containsMatchIn(q) -> return year(today.year - 1)
            Regex("""\bdit\s+jaar\b|\bthis\s+year\b|\bdieses\s+jahr\b""").containsMatchIn(q) -> return year(today.year)
        }
        monthPattern.find(q)?.let { m ->
            val name = m.groupValues[1].removePrefix("in").trim()
            val monthValue = monthNames[name] ?: if (name == "may") 5 else return@let
            val explicitYear = m.groupValues[2].toIntOrNull()
            // Without a year, the latest such month that is not in the future.
            val yearValue = explicitYear ?: if (monthValue > today.monthValue) today.year - 1 else today.year
            return month(YearMonth.of(yearValue, monthValue))
        }
        yearPattern.find(q)?.let { return year(it.groupValues[1].toInt()) }
        return null
    }

    /** Receipt amount, store, and date of [record]; `null` when it is not a receipt or has no total. */
    fun fromRecord(record: MemoryRecord): ReceiptSpend? {
        if (record.mediaType != MediaType.RECEIPT) return null
        val facts = ReceiptFactExtractor.extract(record.derived.ocrText ?: return null)
        val cents = facts.totalCents ?: return null
        val date = facts.isoDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: runCatching { LocalDate.parse(record.raw.capturedDate) }.getOrNull()
            ?: return null
        return ReceiptSpend(record, facts.storeName, cents, facts.currency, date)
    }

    /**
     * Sums the receipts that match [question]'s period and store. `null` when the question has no scope at
     * all (no period, no known store, no "total"), so ordinary retrieval should answer it.
     */
    fun summarize(question: SpendingQuestion, receipts: List<ReceiptSpend>): SpendingSummary? {
        val questionWords = ReceiptIdentity.storeWords(question.text)
        val storeMatches = receipts
            .mapNotNull { it.store }
            .distinct()
            .filter { store -> ReceiptIdentity.storeWords(store).any { it.length >= 4 && it in questionWords } }
        if (question.period == null && storeMatches.isEmpty() && !question.asksTotal) return null

        val storeWordSet = storeMatches.flatMap { ReceiptIdentity.storeWords(it) }.toSet()
        val matching = receipts
            .filter { question.period == null || it.date in question.period }
            .filter { r ->
                storeMatches.isEmpty() || ReceiptIdentity.storeWords(r.store).any { it.length >= 4 && it in storeWordSet && it in questionWords }
            }
            .sortedBy { it.date }
        val totals = matching.groupBy { it.currency }.mapValues { (_, rows) -> rows.sumOf { it.cents } }
        return SpendingSummary(question, storeMatches.firstOrNull(), matching, totals)
    }

    /** Prompt hint lines carrying the exact result and its evidence. */
    fun hintLines(summary: SpendingSummary): List<String> {
        val scope = scopeLabel(summary)
        if (summary.receipts.isEmpty()) {
            return listOf("Exact spending (computed by Kist over all receipts): no receipts found$scope.")
        }
        val lines = mutableListOf(
            "Exact spending (computed by Kist over ALL ${summary.receipts.size} matching receipts$scope; " +
                "state this total, do not add amounts yourself): ${totalLabel(summary)}"
        )
        summary.receipts.take(MAX_HINT_ROWS).forEach { r ->
            lines += "- [${r.record.raw.code}] ${r.date} ${r.store ?: "unknown store"} " +
                ReceiptFactExtractor.formatCurrencyAmount(r.cents, r.currency)
        }
        if (summary.receipts.size > MAX_HINT_ROWS) lines += "- … and ${summary.receipts.size - MAX_HINT_ROWS} more"
        return lines
    }

    /** Model-free answer used when no LLM is available or it returns nothing. */
    fun extractiveAnswer(summary: SpendingSummary): String {
        val scope = scopeLabel(summary)
        if (summary.receipts.isEmpty()) return "No receipts found$scope."
        val cites = summary.receipts.take(MAX_HINT_ROWS).joinToString(" ") { "[${it.record.raw.code}]" }
        val count = summary.receipts.size
        return "${totalLabel(summary)} across $count receipt${if (count == 1) "" else "s"}$scope. $cites"
    }

    private fun totalLabel(summary: SpendingSummary): String =
        summary.totals.entries.joinToString(" + ") { (currency, cents) ->
            ReceiptFactExtractor.formatCurrencyAmount(cents, currency)
        }

    private fun scopeLabel(summary: SpendingSummary): String = buildString {
        summary.storeLabel?.let { append(" at $it") }
        summary.question.period?.let { append(" in ${it.label}") }
    }
}
