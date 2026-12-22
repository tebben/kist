package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MemoryRecord
import java.time.LocalTime

/**
 * What makes two receipts "the same purchase": the same date and total, and compatible store names. Used to
 * flag the paper photo and the emailed PDF of one purchase. Store names differ between the two
 * ("ALBERT HEIJN 1234" vs. "Albert Heijn B.V."), so they only need to share one significant word, and a
 * missing store name on either side does not block a match. Two printed times that differ do: that is a second visit.
 */
data class ReceiptIdentity(
    val date: String,
    val totalCents: Long,
    val storeWords: Set<String>,
    /** Clock times printed on it, empty when none were. */
    val times: Set<LocalTime> = emptySet()
) {
    fun matches(other: ReceiptIdentity): Boolean =
        date == other.date &&
            totalCents == other.totalCents &&
            (times.isEmpty() || other.times.isEmpty() || times.any { it in other.times }) &&
            (storeWords.isEmpty() || other.storeWords.isEmpty() || storeWords.any { it in other.storeWords })

    companion object {
        private val legalSuffixes = setOf("bv", "nv", "vof", "gmbh", "ag", "kg", "ltd", "inc", "llc", "sa", "sarl", "srl", "spa")

        /** `null` when [ocrText] has no total; [fallbackDate] is used when the receipt prints no date. */
        fun of(ocrText: String?, fallbackDate: String): ReceiptIdentity? {
            if (ocrText.isNullOrBlank()) return null
            val facts = ReceiptFactExtractor.extract(ocrText)
            val cents = facts.totalCents ?: return null
            return ReceiptIdentity(facts.isoDate ?: fallbackDate, cents, storeWords(facts.storeName), timesIn(ocrText))
        }

        private fun timesIn(ocrText: String): Set<LocalTime> =
            ocrText.lineSequence().mapNotNull { ClockTimes.first(it, colonOnly = true) }.toSet()

        /**
         * [receipts] with every purchase once: the same file saved twice, or the paper receipt next to its emailed PDF,
         * counts for its first record in the list. What a sum of receipts must add up.
         */
        fun distinctPurchases(receipts: List<MemoryRecord>): List<MemoryRecord> {
            val files = mutableSetOf<String>()
            val seen = mutableListOf<ReceiptIdentity>()
            return receipts.filter { record ->
                val isNewFile = record.derived.mediaSha256?.let(files::add) ?: true
                val identity = of(record.derived.ocrText, record.raw.capturedDate)
                val isNew = isNewFile && (identity == null || seen.none { it.matches(identity) })
                if (isNew && identity != null) seen += identity
                isNew
            }
        }

        fun storeWords(store: String?): Set<String> = store.orEmpty()
            .lowercase()
            .replace(".", "")
            .split(Regex("""[^\p{L}\p{N}]+"""))
            .filter { it.length >= 3 && it.none(Char::isDigit) && it !in legalSuffixes }
            .toSet()
    }
}
