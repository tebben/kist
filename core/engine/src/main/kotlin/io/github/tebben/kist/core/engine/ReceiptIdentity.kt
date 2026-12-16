package io.github.tebben.kist.core.engine

/**
 * What makes two receipts "the same purchase": the same date and total, and compatible store names. Used to
 * flag the paper photo and the emailed PDF of one purchase. Store names differ between the two
 * ("ALBERT HEIJN 1234" vs. "Albert Heijn B.V."), so they only need to share one significant word, and a
 * missing store name on either side does not block a match.
 */
data class ReceiptIdentity(
    val date: String,
    val totalCents: Long,
    val storeWords: Set<String>
) {
    fun matches(other: ReceiptIdentity): Boolean =
        date == other.date &&
            totalCents == other.totalCents &&
            (storeWords.isEmpty() || other.storeWords.isEmpty() || storeWords.any { it in other.storeWords })

    companion object {
        private val legalSuffixes = setOf("bv", "nv", "vof", "gmbh", "ag", "kg", "ltd", "inc", "llc", "sa", "sarl", "srl", "spa")

        /** `null` when [ocrText] has no total; [fallbackDate] is used when the receipt prints no date. */
        fun of(ocrText: String?, fallbackDate: String): ReceiptIdentity? {
            if (ocrText.isNullOrBlank()) return null
            val facts = ReceiptFactExtractor.extract(ocrText)
            val cents = facts.totalCents ?: return null
            return ReceiptIdentity(facts.isoDate ?: fallbackDate, cents, storeWords(facts.storeName))
        }

        fun storeWords(store: String?): Set<String> = store.orEmpty()
            .lowercase()
            .replace(".", "")
            .split(Regex("""[^\p{L}\p{N}]+"""))
            .filter { it.length >= 3 && it.none(Char::isDigit) && it !in legalSuffixes }
            .toSet()
    }
}
