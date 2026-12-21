package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.GeoMath
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryLocation
import io.github.tebben.kist.core.model.MemoryRecord
import java.time.LocalDate

/** Why Kist thinks two memories belong together; shown beside the suggestion. */
sealed interface LinkReason {
    /** A booking code, model number or order number in both. */
    data class SharedCode(val code: String) : LinkReason
    /** Both are about something on [date]. */
    data class SameEvent(val date: LocalDate) : LinkReason
    /** Saved on one day within walking distance. */
    data object SameDayAndPlace : LinkReason
    /** A name few memories mention. */
    data class SharedName(val name: String) : LinkReason
}

data class LinkSuggestion(val memoryId: Long, val reason: LinkReason, /** Meaning score, `null` without vectors. */ val score: Double?)

/**
 * Proposes links on a memory's page (ADR 0028). Alike is not related, so meaning alone never proposes anything: a
 * pair needs a shared code, or a high meaning score **and** a second sign. Holds what [suggest] needs of every memory,
 * so opening the next page does not read the vault again.
 */
class LinkSuggester(records: List<MemoryRecord>, today: LocalDate) {

    private class Entry(
        val receipt: Boolean,
        val fileHash: String?,
        val codes: Set<String>,
        val names: Set<String>,
        val eventDate: LocalDate?,
        val capturedDate: String,
        /** Empty inside a known place: a whole life happens at Home. */
        val location: MemoryLocation?
    )

    private val entries: Map<Long, Entry>
    private val codeUse: Map<String, Int>
    private val nameUse: Map<String, Int>

    init {
        // An Ask answer saved as a memory repeats the codes and names of its sources.
        val usable = records.filterNot(AskConversation::isSavedAnswer)
        val lowercase = HashSet<String>()
        val names = HashSet<String>()
        usable.forEach { rec ->
            word.findAll(rec.raw.text).forEach { m -> if (m.value[0].isLowerCase()) lowercase += m.value }
            names += namesInSentences(rec.raw.text)
        }
        names.removeAll { it.lowercase() in lowercase || it.lowercase() in calendarWords }
        entries = usable.associate { rec ->
            val text = listOfNotNull(rec.raw.text, rec.raw.mediaName, rec.derived.ocrText).joinToString("\n")
            rec.raw.id to Entry(
                receipt = rec.mediaType == MediaType.RECEIPT,
                fileHash = rec.derived.mediaSha256,
                codes = codesIn(text),
                names = word.findAll(text).map { it.value }.filterTo(HashSet()) { it in names },
                eventDate = EventResolver.resolve(rec, today)?.start?.date,
                capturedDate = rec.raw.capturedDate,
                location = rec.location.takeIf { rec.place?.knownPlaceName == null }
            )
        }
        codeUse = entries.values.flatMap { it.codes }.groupingBy { it }.eachCount()
        nameUse = entries.values.flatMap { it.names }.groupingBy { it }.eachCount()
    }

    /**
     * Up to [limit] memories to link to [memoryId], shared codes first, then by meaning. [scores] are meaning scores
     * against it by memory id (empty when it has no vector); [decided] are the pairs the user already linked or dismissed.
     */
    fun suggest(
        memoryId: Long,
        scores: Map<Long, Double>,
        decided: Set<Long> = emptySet(),
        minScore: Double = MIN_SCORE,
        limit: Int = MAX_SUGGESTIONS
    ): List<LinkSuggestion> {
        val target = entries[memoryId] ?: return emptyList()
        return entries.mapNotNull { (id, other) ->
            if (id == memoryId || id in decided) return@mapNotNull null
            // Two receipts share the shop's own numbers, and the same file twice is a duplicate, not a relation.
            if (target.receipt && other.receipt) return@mapNotNull null
            if (target.fileHash != null && target.fileHash == other.fileHash) return@mapNotNull null
            val score = scores[id]
            val reason = sharedCode(target, other) ?: if (score != null && score >= minScore) secondSign(target, other) else null
            reason?.let { LinkSuggestion(id, it, score) }
        }.sortedWith(
            compareByDescending<LinkSuggestion> { it.reason is LinkReason.SharedCode }
                .thenByDescending { it.score ?: 0.0 }
                .thenByDescending { it.memoryId }
        ).take(limit)
    }

    private fun sharedCode(a: Entry, b: Entry): LinkReason? =
        a.codes.filter { it in b.codes && codeUse.getValue(it) <= MAX_CODE_USE }.maxByOrNull { it.length }?.let(LinkReason::SharedCode)

    private fun secondSign(a: Entry, b: Entry): LinkReason? = when {
        a.eventDate != null && a.eventDate == b.eventDate -> LinkReason.SameEvent(a.eventDate)
        a.capturedDate == b.capturedDate && near(a.location, b.location) -> LinkReason.SameDayAndPlace
        else -> a.names.filter { it in b.names && nameUse.getValue(it) <= MAX_NAME_USE }
            .minWithOrNull(compareBy({ nameUse.getValue(it) }, { it }))?.let(LinkReason::SharedName)
    }

    private fun near(a: MemoryLocation?, b: MemoryLocation?): Boolean =
        a != null && b != null && GeoMath.distanceMeters(a.latitude, a.longitude, b.latitude, b.longitude) <= SAME_PLACE_METERS

    companion object {
        const val MAX_SUGGESTIONS = 3

        /**
         * EmbeddingGemma 2 cosine from which two memories may be about the same thing. A first guess: the Ask eval on
         * the phone reports how many suggestions are right at other values (`EvalLinks`), so set it from that report.
         */
        const val MIN_SCORE = 0.70

        /** A code in more memories than this is not about one thing (a customer number, a shop's own number). */
        const val MAX_CODE_USE = 3
        const val MAX_NAME_USE = 5
        const val SAME_PLACE_METERS = 250.0

        private const val MIN_CODE_LENGTH = 6
        private const val MIN_NUMBER_LENGTH = 7

        private val word = Regex("""\p{L}{4,}""")
        private val codeToken = Regex("""[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*""")
        private val calendarWords = PeriodParser.monthNames.keys + EventResolver.weekdayNames

        /** Numbers of a company, a person or a payment: the same on everything from them. */
        private val otherNumber = Regex(
            """(?i)\b(?:kvk|btw|vat|iban|bic|bsn|tel|telefoon|phone|mobiel|mobile|fax|terminal|merchant|kaart|card|klantnummer|klantnr|customer)[^A-Za-z0-9\n]{0,4}(?:nr|nummer|number|no|id)?[^A-Za-z0-9\n]{0,4}$"""
        )
        private val iban = Regex("""[A-Z]{2}\d{2}[A-Z]{4}\d{6,}""")
        private val vatNumber = Regex("""[A-Z]{2}\d{9}B\d{2}""")
        /** `250GRAM`, `1200MAH`, `2026KERST`. */
        private val quantity = Regex("""\d+[A-Z]+""")
        /** `IPHONE15`, `PIXEL7`, `KERST2026`. */
        private val numberedWord = Regex("""[A-Z]{4,}\d{1,4}""")
        private val sentenceStart = Regex("""(?:^|[\n.!?\:;"'(\-•*]\s*)$""")

        /** Codes in [text] that name one thing, without hyphens and in capitals: `SX74HY21CE`, `ZP4KW9`, `440231877`. */
        internal fun codesIn(text: String): Set<String> {
            val codes = LinkedHashSet<String>()
            for (token in codeToken.findAll(text)) {
                val before = text.substring(maxOf(0, token.range.first - LABEL_CHARS), token.range.first)
                if (otherNumber.containsMatchIn(before) || before.endsWith("+")) continue
                val parts = token.value.split('-')
                val whole = parts.joinToString("").takeIf { v -> parts.size > 1 && v.none { it.isLowerCase() } }
                (parts.filterNot { p -> p.all { it.isDigit() } } + listOfNotNull(whole) + numberRuns(parts)).filter(::isCode).mapTo(codes) { it.uppercase() }
            }
            return codes
        }

        /** `2026-205516` inside `Coolblue-factuur-2026-205516`. */
        private fun numberRuns(parts: List<String>): List<String> {
            val runs = mutableListOf<String>()
            val run = StringBuilder()
            for (part in parts + "") {
                if (part.isNotEmpty() && part.all { it.isDigit() }) run.append(part) else {
                    if (run.isNotEmpty()) runs += run.toString()
                    run.clear()
                }
            }
            return runs
        }

        private fun isCode(value: String): Boolean {
            val digits = value.count { it.isDigit() }
            if (digits == value.length) return value.length >= MIN_NUMBER_LENGTH && !isPhone(value) && !isDate(value)
            // Lower case letters with a few digits are words or usernames more often than codes.
            if (value.length < MIN_CODE_LENGTH || digits < (if (value.any { it.isLowerCase() }) 3 else 2)) return false
            val upper = value.uppercase()
            return listOf(iban, vatNumber, quantity, numberedWord).none { it.matches(upper) }
        }

        private fun isPhone(digits: String): Boolean = digits.startsWith("0") && digits.length in 10..13 || digits.startsWith("316") && digits.length == 11

        /** Dates and timestamps as file names write them: `22122026`, `20261213`, `20261213101500`. */
        private fun isDate(digits: String): Boolean {
            if (digits.length !in setOf(8, 12, 14)) return false
            fun valid(year: String, month: String, day: String) =
                year.toInt() in 1900..2100 && month.toInt() in 1..12 && day.toInt() in 1..31
            return valid(digits.substring(0, 4), digits.substring(4, 6), digits.substring(6, 8)) ||
                digits.length == 8 && valid(digits.substring(4, 8), digits.substring(2, 4), digits.substring(0, 2))
        }

        /** Capitalised words inside a sentence; the first word has a capital whatever it is. */
        internal fun namesInSentences(text: String): Set<String> = word.findAll(text).filter { m ->
            m.value[0].isUpperCase() && m.value.drop(1).any { it.isLowerCase() } &&
                !sentenceStart.containsMatchIn(text.substring(maxOf(0, m.range.first - 3), m.range.first).let { if (m.range.first <= 3) "\n$it" else it })
        }.map { it.value }.toSet()

        private const val LABEL_CHARS = 24
    }
}
