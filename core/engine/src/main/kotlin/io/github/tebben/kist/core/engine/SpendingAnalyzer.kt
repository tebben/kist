package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.PlaceLabels
import java.time.LocalDate

/** A question that asks for money spent, with its optional period. */
data class SpendingQuestion(
    val text: String,
    val period: DateWindow?,
    val asksTotal: Boolean,
    /** False for a bare "how much did I …", which is only about money when it names a store Kist has receipts of. */
    val namesMoney: Boolean = true
)

/** One receipt reduced to what aggregation needs. A memory with several receipts gives one each. */
data class ReceiptSpend(
    val receipt: ReceiptText,
    val store: String?,
    val cents: Long,
    val currency: String?,
    val date: LocalDate
) {
    val record: MemoryRecord get() = receipt.record
}

/** Exact result over every matching receipt; [totals] has one entry per currency. */
data class SpendingSummary(
    val question: SpendingQuestion,
    val storeLabel: String?,
    val receipts: List<ReceiptSpend>,
    val totals: Map<String?, Long>,
    /** What else narrowed the receipts ("aan boodschappen"): only receipts that mention these words are summed. */
    val mentions: List<String> = emptyList(),
    /** Receipts left out because another one is of the same purchase. */
    val duplicates: List<MemoryRecord> = emptyList()
)

/**
 * Answers "how much did I spend …" exactly. Retrieval hands the model only a few memories, so a model-made
 * sum silently misses receipts. This sums every matching receipt deterministically and gives the model the
 * result as a hint, the same way [DateMath][io.github.tebben.kist.core.model.DateMath] handles birthdays.
 *
 * It only runs for questions about money **and** with a scope (a period, a known store name, or an explicit
 * "total"), so "how much did the dishwasher cost?" and "hoeveel kilometer heb ik deze maand gelopen?" still go
 * through normal retrieval.
 *
 * The model is told to trust this total, so it must never be wider than the question: a store or topic named after
 * a preposition ("bij Jumbo", "aan boodschappen") always narrows the sum. A store without receipts gives "no
 * receipts found"; a topic no receipt mentions gives no total at all.
 */
object SpendingAnalyzer {

    private const val MAX_HINT_ROWS = 10
    private const val EURO = "€"

    private val moneyWords = Regex(
        """(?i)\b(?:spent|spend|spending|uitgegeven|uitgeven|uitgaven|besteed|ausgegeben|bezahlt|betaald|betalen|paid|pay|""" +
            """kosten|expenses|geld|money)\b"""
    )

    /** "How much did I …": an amount without a unit, unlike "how much coffee" or "hoeveel kilometer". */
    private val bareAmount = Regex(
        """(?i)\b(?:how\s+much|hoeveel|wie\s*viel)\s+(?:did|do|have|has|was|were|is|heb|hebben|heeft|was|waren|is|zijn|habe|haben|war)\b"""
    )
    private val totalWords = Regex("""(?i)\b(?:in\s+totaal|totaal|total|altogether|samen|insgesamt|gesamt)\b""")

    /** `null` when [question] is not about money spent. */
    fun parse(question: String, today: LocalDate): SpendingQuestion? {
        val namesMoney = moneyWords.containsMatchIn(question)
        if (!namesMoney && !bareAmount.containsMatchIn(question)) return null
        return SpendingQuestion(question, PeriodParser.parseNamed(question, today), totalWords.containsMatchIn(question), namesMoney)
    }

    /** Amount, store, and date of every receipt in [record]; empty when it is not a receipt or has no total. */
    fun fromRecord(record: MemoryRecord): List<ReceiptSpend> {
        if (record.mediaType != MediaType.RECEIPT) return emptyList()
        return MemoryReceipts.of(record).mapNotNull(::spendOf)
    }

    private fun spendOf(receipt: ReceiptText): ReceiptSpend? {
        val raw = receipt.record.raw
        val facts = ReceiptFactExtractor.extract(receipt.text ?: return null)
        val cents = facts.totalCents ?: return null
        // A day the user picked wins over the printed one, as everywhere else.
        val date = facts.isoDate?.takeUnless { raw.isRedated }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: runCatching { LocalDate.parse(raw.capturedDate) }.getOrNull()
            ?: return null
        return ReceiptSpend(receipt, facts.storeName, cents, facts.currency, date)
    }

    /**
     * Sums the receipts that match everything [question] names. `null` when ordinary retrieval should answer: no
     * scope at all (no period, no known store, no "total"), not about money, or a topic that no receipt mentions.
     */
    fun summarize(question: SpendingQuestion, receipts: List<ReceiptSpend>): SpendingSummary? {
        val questionWords = ReceiptIdentity.storeWords(question.text)
        val questionTokens = words(question.text).map(NameSpellingGuard::fold).toSet()
        val storeMatches = receipts
            .mapNotNull { it.store }
            .distinct()
            .filter { store -> namesStore(store, questionWords, questionTokens) }
        if (!question.namesMoney && storeMatches.isEmpty()) return null
        if (question.period == null && storeMatches.isEmpty() && !question.asksTotal) return null

        val storeWordSet = storeMatches.flatMap { words(it) }.map(NameSpellingGuard::fold).toSet()
        var matching = receipts
            .filter { question.period == null || it.date in question.period }
            .filter { r -> storeMatches.isEmpty() || r.store in storeMatches }
        val mentions = mutableListOf<String>()
        for (qualifier in qualifiers(question.text)) {
            val terms = qualifier.words.map(NameSpellingGuard::fold)
            val isMatchedStore = terms.any { it in storeWordSet } ||
                storeMatches.any { initials(it) in terms }
            if (isMatchedStore) continue
            if (receipts.none { mentionsAny(it, terms) }) {
                if (!qualifier.isStore) return null
                if (storeMatches.isNotEmpty()) continue
                return SpendingSummary(question, qualifier.words.joinToString(" "), emptyList(), emptyMap())
            }
            matching = matching.filter { mentionsAny(it, terms) }
            mentions += qualifier.words.joinToString(" ")
        }
        val kept = MemoryReceipts.distinct(matching.map { it.receipt })
        val (distinct, duplicates) = matching.sortedBy { it.date }.partition { spend -> kept.any { it === spend.receipt } }
        // A receipt that prints no currency was paid in the one the others use here.
        val totals = distinct.groupBy { it.currency ?: EURO.takeIf { distinct.any { r -> r.currency == EURO } } }
            .mapValues { (_, rows) -> rows.sumOf { it.cents } }
        return SpendingSummary(question, storeMatches.firstOrNull(), distinct, totals, mentions, duplicates.map { it.record })
    }

    private fun namesStore(store: String, questionWords: Set<String>, questionTokens: Set<String>): Boolean =
        ReceiptIdentity.storeWords(store).any { it.length >= 4 && it in questionWords } || initials(store) in questionTokens

    /** `ah` for "ALBERT HEIJN 1234", how people write a store of several words; empty for a single word. */
    private fun initials(store: String): String {
        val parts = ReceiptIdentity.storeWords(store)
        return if (parts.size == 2) parts.joinToString("") { NameSpellingGuard.fold(it.take(1)) } else ""
    }

    /** Words after a preposition that narrow the sum: a store ("bij Jumbo") or anything else ("aan boodschappen"). */
    private data class Qualifier(val words: List<String>, val isStore: Boolean)

    private val storeCues = setOf("bij", "at", "bei")
    private val topicCues = setOf("aan", "on", "voor", "for", "für", "in", "with", "met", "from", "van")
    private val determiners = setOf("de", "het", "een", "the", "a", "an", "mijn", "my", "onze", "ons", "our", "al", "alle", "all", "der", "die", "das")

    /** Words that end a qualifier: time, people, auxiliaries and the money words themselves. */
    private val qualifierEnds = PeriodParser.monthNames.keys + ReceiptFactExtractor.monthMap.keys + EventResolver.weekdayNames + setOf(
        "maand", "maanden", "month", "months", "week", "weken", "weeks", "weekend", "jaar", "jaren", "year", "years", "dag", "dagen",
        "day", "days", "vandaag", "today", "vanavond", "tonight", "gisteren", "gisteravond", "eergisteren", "yesterday", "ago", "geleden",
        "since", "sinds", "vanaf", "before", "until", "next", "volgende", "komende", "laatste", "vorige", "vorig", "afgelopen",
        "deze", "dit", "last", "this", "past", "may", "totaal", "total", "samen", "altogether", "heb", "hebben", "heeft", "have", "has", "did", "do", "was", "were",
        "is", "zijn", "waren", "ik", "je", "jij", "we", "wij", "i", "you", "me", "mij", "us", "elkaar", "gekocht", "bought", "en", "and",
        "of", "or", "so", "tot", "nu", "now", "far", "toe"
    )
    private const val MAX_QUALIFIER_WORDS = 3

    private val clausePattern = Regex("""[^,;.?!]+""")
    private val wordPattern = Regex("""[\p{L}\p{N}]+""")

    private fun words(text: String): List<String> = wordPattern.findAll(text).map { it.value }.toList()

    private fun qualifiers(text: String): List<Qualifier> = clausePattern.findAll(text).flatMap { clause ->
        val words = words(clause.value)
        val found = mutableListOf<Qualifier>()
        for ((index, word) in words.withIndex()) {
            val cue = word.lowercase()
            if (cue !in storeCues && cue !in topicCues) continue
            val named = words.drop(index + 1)
                .dropWhile { it.lowercase() in determiners }
                .takeWhile { !endsQualifier(it) }
                .take(MAX_QUALIFIER_WORDS)
            if (named.isNotEmpty()) found += Qualifier(named, isStore = cue in storeCues)
        }
        found
    }.toList()

    /** Where [text] names a store or person after "bij" or "at": the character range of the name, `null` when it does not. */
    internal fun storeNameIn(text: String): IntRange? {
        val words = wordPattern.findAll(text).toList()
        val cue = words.indexOfFirst { it.value.lowercase() in storeCues }
        if (cue < 0) return null
        val clauseEnd = text.indexOfAny(charArrayOf(',', ';', '.', '?', '!'), words[cue].range.last).let { if (it < 0) text.length else it }
        val named = words.drop(cue + 1)
            .takeWhile { it.range.first < clauseEnd }
            .dropWhile { it.value.lowercase() in determiners }
            .takeWhile { !endsQualifier(it.value) }
            .take(MAX_QUALIFIER_WORDS)
        return if (named.isEmpty()) null else named.first().range.first..named.last().range.last
    }

    private fun endsQualifier(word: String): Boolean {
        val lower = word.lowercase()
        return lower in storeCues || lower in topicCues || lower in qualifierEnds || lower.all(Char::isDigit) || moneyWords.matches(lower)
    }

    private fun mentionsAny(receipt: ReceiptSpend, terms: List<String>): Boolean {
        val record = receipt.record
        val tokens = words(
            listOfNotNull(
                record.raw.text, record.fileNames, receipt.receipt.text, record.derived.summary,
                record.derived.tags.joinToString(" "), PlaceLabels.display(record)
            ).joinToString(" ")
        ).map(NameSpellingGuard::fold).toSet()
        return terms.any { term -> term in tokens || (term.length >= 4 && tokens.any { it.startsWith(term) }) }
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
        if (summary.duplicates.isNotEmpty()) {
            lines += "Not counted, because each is another copy of a receipt above: " + summary.duplicates.joinToString(" ") { "[${it.raw.code}]" }
        }
        return lines
    }

    /** Model-free answer used when no LLM is available or it returns nothing. */
    fun extractiveAnswer(summary: SpendingSummary): String {
        val scope = scopeLabel(summary)
        if (summary.receipts.isEmpty()) return "No receipts found$scope."
        val cites = summary.receipts.take(MAX_HINT_ROWS).joinToString(" ") { "[${it.record.raw.code}]" }
        val count = summary.receipts.size
        val copies = summary.duplicates.size.let { if (it == 0) "" else ", not counting $it duplicate${if (it == 1) "" else "s"}" }
        return "${totalLabel(summary)} across $count receipt${if (count == 1) "" else "s"}$scope$copies. $cites"
    }

    private fun totalLabel(summary: SpendingSummary): String =
        summary.totals.entries.joinToString(" + ") { (currency, cents) ->
            ReceiptFactExtractor.formatCurrencyAmount(cents, currency)
        }

    private fun scopeLabel(summary: SpendingSummary): String = buildString {
        summary.storeLabel?.let { append(" at $it") }
        summary.mentions.forEach { append(" mentioning \"$it\"") }
        summary.question.period?.let { append(" in ${it.label}") }
    }
}
