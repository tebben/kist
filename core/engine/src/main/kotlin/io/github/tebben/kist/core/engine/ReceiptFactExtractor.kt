package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.EuropeanFormat
import java.time.LocalDate
import kotlin.math.abs

/** Structured metadata extracted deterministically from multi-line receipt OCR text. */
data class ReceiptFacts(
    val storeName: String?,
    val modelOrSerialNumbers: List<String>,
    val isoDate: String?,
    val totalAmount: String?,
    val warranty: String?,
    /** [totalAmount] in minor units (cents), for exact sums; `null` when no total was found. */
    val totalCents: Long? = null,
    /** Currency symbol of the total (`€`, `$`, `£`, `CHF`), or `null` when the receipt names none. */
    val currency: String? = null
) {
    /** Formats extracted receipt fields into a compact single-line summary for `structured_facts`. */
    fun toStructuredFactsLine(fallbackDate: String? = null): String? {
        val hasPrimaryField = storeName != null ||
            modelOrSerialNumbers.isNotEmpty() ||
            totalAmount != null ||
            isoDate != null ||
            warranty != null
        if (!hasPrimaryField) return null

        return listOfNotNull(
            storeName,
            modelOrSerialNumbers.take(2).joinToString(" / ").takeIf { it.isNotEmpty() },
            totalAmount,
            isoDate ?: fallbackDate,
            warranty
        ).joinToString(" · ")
    }
}

/**
 * Layout and keyword evidence that OCR text came from a purchase receipt, used by [MediaTypeDetector].
 * [score] weighs the signals; callers pick a threshold depending on where the image came from.
 */
data class ReceiptEvidence(
    /** A grand-total line (`TOTAAL`, `TOTAL`, `SUMME`, ...) with an amount on it or on the next line. */
    val hasTotal: Boolean,
    /** Lines ending in a money amount, optionally followed by a currency or a VAT-rate letter. */
    val priceLineCount: Int,
    val hasTaxLine: Boolean,
    val hasPaymentLine: Boolean,
    /** Receipt and invoice words such as `KASSABON`, `BONNR`, `RECEIPT`, `FACTUUR`, `BESTELNUMMER`. */
    val hasReceiptWord: Boolean,
    val hasDate: Boolean
) {
    val score: Int
        get() = (if (hasTotal) 3 else 0) +
            (if (priceLineCount >= 2) 2 else 0) +
            (if (priceLineCount >= 5) 1 else 0) +
            (if (hasTaxLine) 1 else 0) +
            (if (hasPaymentLine) 1 else 0) +
            (if (hasReceiptWord) 2 else 0) +
            (if (hasDate) 1 else 0)
}

/**
 * Multilingual (NL/DE/EN/FR/IT) deterministic extractor converting verbatim receipt OCR lines
 * into clean merchant names, model/serial codes, ISO 8601 dates, European-formatted totals, and warranties.
 */
object ReceiptFactExtractor {

    private val boilerplateWords = setOf(
        "RECEIPT", "KASSABON", "BON", "INVOICE", "FACTUUR", "RECHNUNG",
        "QUITTUNG", "TICKET", "DUPLICAAT", "KOPIE", "COPY", "WELCOME", "WELKOM"
    )
    private val addressHintPattern = Regex(
        """\b(\d{4}\s?[A-Z]{2}|STRAAT|WEG|LAAN|PLEIN|STRASSE|STRAßE|STR\.|STREET|AVENUE|ROAD)\b""",
        RegexOption.IGNORE_CASE
    )
    private val metadataSkipPattern = Regex(
        """(?i)(?:\b(?:BTW|VAT|KVK|IBAN|BIC|UST-?ID|STEUERNR|UID|TEL|PHONE|HTTP)\b|WWW\.|@|\.(?:NL|DE|COM|EU)\b)"""
    )
    private val priceLinePattern = Regex("""([€$£]|EUR|USD|GBP|CHF|\d+[.,]\d{2}\s*$)""", RegexOption.IGNORE_CASE)
    private val dateTimeOnlyPattern = Regex("""^[\d\s\-./:]+$""")

    private val labeledCodePattern = Regex(
        """(?i)\b(?:MODEL|TYPE|S/N|SN|SERIAL(?:\s*(?:NO|NR|NUMBER))?|SERIENUMMER|SERIENNR|ART\.?\s*NR|ARTIKELNR|E-NR|SKU|P/N|PROD\.?\s*NR)\b\.?(?:\s*[\:#-]\s*|\s+)([A-Z0-9][A-Z0-9\-/]{3,23})"""
    )
    private val standaloneCodePattern = Regex("""\b[A-Z0-9]{2,}(?:[-/][A-Z0-9]+)*\b""")
    private val dutchPostalCodePattern = Regex("""^\d{4}[A-Z]{2}$""")
    private val currencyCodePattern = Regex("""^(?:EUR|USD|GBP|CHF)\d+.*$""")
    private val vatIdPattern = Regex("""^(?:NL\d{9}B\d{2}|DE\d{9}|BE0?\d{9}|FR[A-Z0-9]{2}\d{9})$""")
    private val nonModelPrefixPattern = Regex(
        """(?i)\b(?:BTW|VAT|KVK|IBAN|BIC|BON|TRANS|REF|AUTH|AID|PAN|TERM|MERCHANT|KASSA|ORDER|FACTUUR|INVOICE|RECHNUNG|TICKET|TEL|FAX|UST|STEUER|UID|POSTCODE)\s*[\:#-]?\s*$"""
    )

    private val dateLabelPattern = Regex(
        """(?i)\b(?:DATE|DATUM|FACTUURDATUM|BESTELDATUM|RECHNUNGSDATUM|DATA|FECHA)\b"""
    )
    private val isoYmdPattern = Regex("""\b(19\d{2}|20\d{2})[-/.](\d{1,2})[-/.](\d{1,2})\b""")
    private val dmyFourPattern = Regex("""\b(\d{1,2})[-/.](\d{1,2})[-/.](19\d{2}|20\d{2})\b""")
    private val dmyTwoPattern = Regex("""\b(\d{1,2})[-/.](\d{1,2})[-/.](\d{2})\b""")
    private val dmyNamedMonthPattern = Regex("""\b(\d{1,2})\s+([A-Za-zÀ-ÿ]+)\.?\s+(19\d{2}|20\d{2})\b""")
    private val mdyNamedMonthPattern = Regex("""\b([A-Za-zÀ-ÿ]+)\.?\s+(\d{1,2}),?\s+(19\d{2}|20\d{2})\b""")

    internal val monthMap = mapOf(
        "jan" to 1, "january" to 1, "januari" to 1, "januar" to 1, "janvier" to 1, "gennaio" to 1, "gen" to 1,
        "feb" to 2, "february" to 2, "februari" to 2, "februar" to 2, "fevrier" to 2, "février" to 2, "febbraio" to 2,
        "mar" to 3, "march" to 3, "mrt" to 3, "maart" to 3, "marz" to 3, "märz" to 3, "mär" to 3, "mars" to 3, "marzo" to 3,
        "apr" to 4, "april" to 4, "avr" to 4, "avril" to 4, "aprile" to 4,
        "may" to 5, "mei" to 5, "mai" to 5, "maggio" to 5, "mag" to 5,
        "jun" to 6, "june" to 6, "juni" to 6, "juin" to 6, "giugno" to 6, "giu" to 6,
        "jul" to 7, "july" to 7, "juli" to 7, "juillet" to 7, "luglio" to 7, "lug" to 7,
        "aug" to 8, "august" to 8, "augustus" to 8, "aout" to 8, "août" to 8, "agosto" to 8, "ago" to 8,
        "sep" to 9, "sept" to 9, "september" to 9, "septembre" to 9, "settembre" to 9, "set" to 9,
        "oct" to 10, "october" to 10, "okt" to 10, "oktober" to 10, "octobre" to 10, "ottobre" to 10, "ott" to 10,
        "nov" to 11, "november" to 11, "novembre" to 11,
        "dec" to 12, "december" to 12, "dez" to 12, "dezember" to 12, "decembre" to 12, "décembre" to 12, "dicembre" to 12, "dic" to 12
    )

    private val amountPattern = Regex(
        """(?i)(?:([€$£]|EUR|USD|GBP|CHF)\s*)?(\d{1,3}(?:[.,]\d{3})*[.,]\d{2}|\d+[.,]\d{2})(?:\s*([€$£]|EUR|USD|GBP|CHF))?"""
    )
    private val excludeTotalLinePattern = Regex(
        """(?i)\b(?:SUBTOTAAL|SUBTOTAL|SUB-TOTAL|ZWISCHENSUMME|WISSELGELD|CHANGE|RÜCKGELD|TERUG|KORTING|DISCOUNT|RABATT|SAVED|POINTS|PUNTEN)\b"""
    )
    private val taxLinePattern = Regex("""(?i)\b(?:BTW|VAT|MWST|UST|TVA|IVA|TAX)\b""")
    private val tier3TotalPattern = Regex(
        """(?i)\b(?:GRAND\s+TOTAL|EINDTOTAAL|TE\s+BETALEN|GESAMTBETRAG|AMOUNT\s+DUE|A\s+PAYER|TOTAAL\s+INCL)\b"""
    )
    private val tier2TotalPattern = Regex("""(?i)\b(?:TOTAAL|TOTAL|SUMME|GESAMT|TOTALE)\b""")
    private val tier1TotalPattern = Regex("""(?i)\b(?:BEDRAG|PIN|BETAALD|PAID|CARD|IDEAL)\b""")

    private val warrantyYearsPattern = Regex(
        """(?i)\b(\d{1,2})\s*(?:Y|YR|YRS|YEAR|YEARS|JAAR|JAREN|JAHR|JAHRE|AN|ANS|ANN[ÉE]E?S?|ANNO|ANNI)\s*(?:WARRANTY|GARANTIE|GARANZIA)\b"""
    )
    private val warrantyMonthsPattern = Regex(
        """(?i)\b(\d{1,2})\s*(?:M|MO|MOS|MONTH|MONTHS|MAAND|MAANDEN|MONAT|MONATE|MOIS|MESE|MESI)\s*(?:WARRANTY|GARANTIE|GARANZIA)\b"""
    )
    private val warrantyPrefixPattern = Regex(
        """(?i)\b(?:WARRANTY|GARANTIE|GARANZIA)\s*[\:\-]?\s*(\d{1,2})\s*(?:Y|YR|YRS|YEAR|YEARS|JAAR|JAREN|JAHR|JAHRE)\b"""
    )

    private val trailingPricePattern = Regex(
        """(?i)(?:\d{1,3}(?:[.,]\d{3})*|\d+)[.,]\d{2}-?\s*(?:[€$£]|EUR|USD|GBP|CHF)?\s*[A-Z]?$"""
    )
    private val paymentPattern = Regex(
        """(?i)\b(?:PIN|BETAALD|PAID|CARD|IDEAL|MAESTRO|VISA|MASTERCARD|V\s?PAY|CONTACTLOOS|CONTACTLESS|KAART|CONTANT|CASH|WISSELGELD|CHANGE|RÜCKGELD|EC-?KARTE|KARTENZAHLUNG|CARTE|CARTA)\b"""
    )
    private val receiptWordPattern = Regex(
        """(?i)\b(?:KASSABON|BONNR|BON\s*NR|BONNUMMER|KASSA\s*\d|RECEIPT|KASSENBON|KASSENBELEG|QUITTUNG|BELEG-?NR|TICKET\s+DE\s+CAISSE|SCONTRINO|KASSIER|CASHIER|KASSIERER|FACTUUR(?:NUMMER)?|INVOICE|RECHNUNG(?:SNUMMER)?|FACTURE|FATTURA|BESTELNUMMER|ORDERNUMMER|BESTELLNUMMER|ORDER\s+(?:NO|NR|NUMBER)|ORDERBEVESTIGING|ORDER\s+CONFIRMATION)\b"""
    )

    /** Collects [ReceiptEvidence] from multi-line OCR text without extracting any facts. */
    fun receiptEvidence(ocrText: String): ReceiptEvidence {
        val lines = ocrText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val hasTotal = lines.indices.any { i ->
            val line = lines[i]
            classifyTotalTier(line) >= 2 &&
                (amountPattern.containsMatchIn(line) || lines.getOrNull(i + 1)?.let { amountPattern.containsMatchIn(it) } == true)
        }
        return ReceiptEvidence(
            hasTotal = hasTotal,
            priceLineCount = lines.count { trailingPricePattern.containsMatchIn(it) },
            hasTaxLine = lines.any { taxLinePattern.containsMatchIn(it) },
            hasPaymentLine = lines.any { paymentPattern.containsMatchIn(it) },
            hasReceiptWord = lines.any { receiptWordPattern.containsMatchIn(it) },
            hasDate = extractIsoDate(lines) != null
        )
    }

    fun extract(ocrText: String): ReceiptFacts {
        val lines = ocrText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val total = extractTotal(lines, ocrText)
        return ReceiptFacts(
            storeName = extractStoreName(lines),
            modelOrSerialNumbers = extractModelOrSerialNumbers(lines),
            isoDate = extractIsoDate(lines),
            totalAmount = total?.let { formatCurrencyAmount(it.cents, it.currencySymbol) },
            warranty = extractWarranty(ocrText),
            totalCents = total?.cents,
            currency = total?.currencySymbol
        )
    }

    fun buildReceiptStructuredFacts(ocrText: String, fallbackDate: String): String {
        extract(ocrText).toStructuredFactsLine(fallbackDate)?.let { return it }
        val snippet = ocrText.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(2)
            .joinToString(" · ")
            .take(80)
        return if (snippet.isNotEmpty()) "$snippet · $fallbackDate" else fallbackDate
    }

    private fun extractStoreName(lines: List<String>): String? {
        for (line in lines.take(6)) {
            if (line.length !in 3..48) continue
            val upper = line.uppercase()
            if (upper in boilerplateWords) continue
            if (metadataSkipPattern.containsMatchIn(line)) continue
            if (addressHintPattern.containsMatchIn(line)) continue
            if (priceLinePattern.containsMatchIn(line)) continue
            if (dateTimeOnlyPattern.matches(line)) continue

            val letters = line.count { it.isLetter() }
            val digits = line.count { it.isDigit() }
            if (letters < 2 || digits * 2 >= line.length) continue
            return line
        }
        return null
    }

    private fun extractModelOrSerialNumbers(lines: List<String>): List<String> {
        val found = linkedSetOf<String>()

        for (line in lines) {
            for (match in labeledCodePattern.findAll(line)) {
                val token = match.groupValues[1].uppercase()
                if (token.any { it.isDigit() } && !dutchPostalCodePattern.matches(token)) {
                    found += token
                }
            }
        }

        for (line in lines) {
            for (match in standaloneCodePattern.findAll(line)) {
                val token = match.value
                if (token.length !in 5..20) continue
                val prefixWindow = line.substring(0, match.range.first)
                if (nonModelPrefixPattern.containsMatchIn(prefixWindow)) continue
                if (isExcludedCodeToken(token)) continue

                val letters = token.count { it in 'A'..'Z' }
                val digits = token.count { it in '0'..'9' }
                val validMix = (letters >= 2 && digits >= 2) || (letters >= 1 && digits >= 3)
                if (validMix) {
                    found += token
                }
            }
        }

        return found.take(3)
    }

    private fun isExcludedCodeToken(token: String): Boolean {
        if (dutchPostalCodePattern.matches(token)) return true
        if (currencyCodePattern.matches(token)) return true
        if (vatIdPattern.matches(token)) return true
        if (isoYmdPattern.matches(token) || dmyFourPattern.matches(token)) return true
        return false
    }

    private fun extractIsoDate(lines: List<String>): String? {
        val labeled = mutableListOf<String>()
        val unlabeled = mutableListOf<String>()

        for (line in lines) {
            val parsed = parseDateInLine(line) ?: continue
            if (dateLabelPattern.containsMatchIn(line)) {
                labeled += parsed
            } else {
                unlabeled += parsed
            }
        }
        return labeled.firstOrNull() ?: unlabeled.firstOrNull()
    }

    /** First date in [line] as ISO `YYYY-MM-DD` (ISO, D-M-Y, and NL/DE/EN/FR/IT month names), or `null`. */
    fun parseDateInLine(line: String): String? {
        isoYmdPattern.find(line)?.let { m ->
            safeIsoDate(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
                ?.let { return it }
        }
        dmyFourPattern.find(line)?.let { m ->
            val p1 = m.groupValues[1].toInt()
            val p2 = m.groupValues[2].toInt()
            val year = m.groupValues[3].toInt()
            val candidate = if (p2 > 12 && p1 <= 12) {
                safeIsoDate(year, p1, p2)
            } else {
                safeIsoDate(year, p2, p1) ?: safeIsoDate(year, p1, p2)
            }
            if (candidate != null) return candidate
        }
        dmyNamedMonthPattern.find(line)?.let { m ->
            val day = m.groupValues[1].toInt()
            val month = monthMap[m.groupValues[2].lowercase()]
            val year = m.groupValues[3].toInt()
            if (month != null) {
                safeIsoDate(year, month, day)?.let { return it }
            }
        }
        mdyNamedMonthPattern.find(line)?.let { m ->
            val month = monthMap[m.groupValues[1].lowercase()]
            val day = m.groupValues[2].toInt()
            val year = m.groupValues[3].toInt()
            if (month != null) {
                safeIsoDate(year, month, day)?.let { return it }
            }
        }
        dmyTwoPattern.find(line)?.let { m ->
            val p1 = m.groupValues[1].toInt()
            val p2 = m.groupValues[2].toInt()
            val yy = m.groupValues[3].toInt()
            val year = if (yy <= 79) 2000 + yy else 1900 + yy
            safeIsoDate(year, p2, p1)?.let { return it }
        }
        return null
    }

    private fun safeIsoDate(year: Int, month: Int, day: Int): String? {
        if (year !in 1990..2099 || month !in 1..12 || day !in 1..31) return null
        return runCatching { LocalDate.of(year, month, day).toString() }.getOrNull()
    }

    private data class ScoredAmount(
        val tier: Int,
        val cents: Long,
        val currencySymbol: String?
    )

    private fun extractTotal(lines: List<String>, fullText: String): ScoredAmount? {
        val candidates = mutableListOf<ScoredAmount>()
        val fallbackAmounts = mutableListOf<ScoredAmount>()

        for (line in lines) {
            val matches = amountPattern.findAll(line).toList()
            if (matches.isEmpty()) continue

            val tier = classifyTotalTier(line)
            for (m in matches) {
                val cents = parseCents(m.groupValues[2]) ?: continue
                val symbol = normalizeCurrencySymbol(
                    m.groupValues[1].ifEmpty { m.groupValues[3] }
                )
                val item = ScoredAmount(tier, cents, symbol)
                if (tier > 0) {
                    candidates += item
                } else if (symbol != null && !isExcludedTotalLine(line)) {
                    fallbackAmounts += item
                }
            }
        }

        val chosen = if (candidates.isNotEmpty()) {
            val maxTier = candidates.maxOf { it.tier }
            candidates.last { it.tier == maxTier }
        } else {
            fallbackAmounts.maxByOrNull { it.cents } ?: return null
        }

        return chosen.copy(currencySymbol = chosen.currencySymbol ?: detectReceiptCurrency(fullText))
    }

    private fun classifyTotalTier(line: String): Int {
        if (isExcludedTotalLine(line)) return 0
        return when {
            tier3TotalPattern.containsMatchIn(line) -> 3
            tier2TotalPattern.containsMatchIn(line) -> 2
            tier1TotalPattern.containsMatchIn(line) -> 1
            else -> 0
        }
    }

    private fun isExcludedTotalLine(line: String): Boolean {
        if (excludeTotalLinePattern.containsMatchIn(line)) return true
        if (taxLinePattern.containsMatchIn(line)) {
            val hasExplicitTotalIncl = Regex("""(?i)\bINCL\b""").containsMatchIn(line) &&
                tier2TotalPattern.containsMatchIn(line)
            if (!hasExplicitTotalIncl) return true
        }
        return Regex("""(?i)\bEXCL\.?\b""").containsMatchIn(line)
    }

    private fun parseCents(rawNumber: String): Long? {
        if (rawNumber.length < 4) return null
        val sep = rawNumber[rawNumber.length - 3]
        if (sep != '.' && sep != ',') return null
        val intDigits = rawNumber.substring(0, rawNumber.length - 3).replace(".", "").replace(",", "")
        val fracDigits = rawNumber.substring(rawNumber.length - 2)
        val whole = intDigits.toLongOrNull() ?: return null
        val frac = fracDigits.toLongOrNull() ?: return null
        return whole * 100L + frac
    }

    private fun normalizeCurrencySymbol(raw: String): String? = when (raw.trim().uppercase()) {
        "€", "EUR" -> "€"
        "$", "USD" -> "$"
        "£", "GBP" -> "£"
        "CHF" -> "CHF"
        else -> null
    }

    private fun detectReceiptCurrency(text: String): String? = when {
        Regex("""[€]|\bEUR\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "€"
        Regex("""[$]|\bUSD\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "$"
        Regex("""[£]|\bGBP\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "£"
        Regex("""\bCHF\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "CHF"
        else -> null
    }

    /** Formats [cents] the European way: `€ 11,67`, `$ 5,00`, or `11,67` without a currency. */
    fun formatCurrencyAmount(cents: Long, currencySymbol: String?): String {
        if (currencySymbol == "€") {
            return EuropeanFormat.formatEuro(cents)
        }
        val sign = if (cents < 0) "-" else ""
        val absCents = abs(cents)
        val whole = absCents / 100
        val rem = (absCents % 100).toString().padStart(2, '0')
        return if (currencySymbol != null) {
            "$sign$currencySymbol $whole,$rem"
        } else {
            "$sign$whole,$rem"
        }
    }

    private fun extractWarranty(text: String): String? {
        warrantyYearsPattern.find(text)?.let { return "${it.groupValues[1]}Y WARRANTY" }
        warrantyPrefixPattern.find(text)?.let { return "${it.groupValues[1]}Y WARRANTY" }
        warrantyMonthsPattern.find(text)?.let { return "${it.groupValues[1]}M WARRANTY" }
        return null
    }
}
