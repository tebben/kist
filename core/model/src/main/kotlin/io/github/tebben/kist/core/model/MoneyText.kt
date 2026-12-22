package io.github.tebben.kist.core.model

/** An amount written in running text: where it stands, its value and its currency symbol. */
data class MoneyMention(val range: IntRange, val cents: Long, val currency: String)

/**
 * The one reader of amounts in the user's own words (`€ 1.299,00`, `12.50 euro`, `€ 5,-`). Titles take the figure from
 * it, and dates use it to tell a price from a time. An amount needs its currency; a bare `12.50` is not one.
 * Receipts have their own, stricter layout rules in `ReceiptFactExtractor`.
 */
object MoneyText {
    private const val SYMBOL = """€|\$|£|\bEUR\b|\bUSD\b|\bGBP\b"""
    // Groups of three behind a separator are thousands (`1.299`); two digits, or a dash, at the end are cents.
    private const val NUMBER = """(\d{1,3}(?:[.,]\d{3})+|\d{1,7})(?:[.,](\d{2}|--?|–))?(?![\d]|[.,]\d)"""

    private val pattern = Regex("""(?i)(?:($SYMBOL)\s?$NUMBER|(?<![\d.,])$NUMBER\s?(€|\beuro?s?\b|\bUSD\b|\bGBP\b))""")

    fun find(text: String): List<MoneyMention> = pattern.findAll(text).mapNotNull { m ->
        val leading = m.groupValues[1].isNotEmpty()
        val units = m.groupValues[if (leading) 2 else 4].filter(Char::isDigit).toLongOrNull() ?: return@mapNotNull null
        val cents = m.groupValues[if (leading) 3 else 5].toLongOrNull() ?: 0L
        MoneyMention(m.range, units * 100 + cents, symbolOf(m.groupValues[if (leading) 1 else 6]))
    }.toList()

    private fun symbolOf(written: String): String = when (written.uppercase()) {
        "$", "USD" -> "$"
        "£", "GBP" -> "£"
        else -> "€"
    }
}
