package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.DateSource
import io.github.tebben.kist.core.model.DateSuggestion
import java.time.LocalDate

/**
 * Proposes dates a memory could be moved to: dates in its text (note, OCR or PDF text layer), its file name, the
 * PDF's own creation date and the file's last-modified date. Used when backfilling old receipts and documents that
 * were saved today but belong to an earlier day.
 *
 * Numeric dates are read **day-first** (`02-01-2026` is 2 January), as on Dutch and other European invoices. A
 * document is read one way throughout: when one of its dates can only be month-first (`01/25/2026`), its unclear
 * dates are read month-first too. A date that reads either way carries the other reading as
 * [DateSuggestion.alternate], so the picker can show both and the user decides.
 *
 * Only past dates are offered (a memory is moved back to when it happened); the date the memory already has is
 * left out.
 */
object DateSuggester {

    const val MAX_SUGGESTIONS = 6

    /** One date occurrence in a text, with its document-consistent reading. */
    data class Found(
        val date: LocalDate,
        val alternate: LocalDate?,
        /** Keyword that names the date (`FACTUURDATUM`), or `null` for a bare date. */
        val label: String?,
        /** True for "pay before" style labels (vervaldatum, due date): a date, but rarely the memory's day. */
        val lowLabel: Boolean = false
    )

    fun suggest(
        text: String,
        fileName: String?,
        pdfCreated: LocalDate?,
        fileModified: LocalDate?,
        /** Day the memory was saved (its original captured date). */
        savedDate: LocalDate,
        /** Date the memory shows now (the user's pick, or [savedDate]); never suggested again. */
        currentDate: LocalDate,
        today: LocalDate
    ): List<DateSuggestion> {
        val ranked = mutableListOf<Pair<Int, DateSuggestion>>()
        findInText(text).forEach { found ->
            val (rank, source) = when {
                found.label != null && !found.lowLabel -> 0 to DateSource.LABELLED
                found.lowLabel -> 3 to DateSource.TEXT
                else -> 2 to DateSource.TEXT
            }
            ranked += rank to DateSuggestion(found.date, source, found.label ?: source.label, found.alternate)
        }
        fileName?.let { findInFileName(it) }?.let { ranked += 1 to DateSuggestion(it, DateSource.FILE_NAME) }
        pdfCreated?.takeIf { it != savedDate }?.let { ranked += 4 to DateSuggestion(it, DateSource.PDF_CREATED) }
        fileModified?.takeIf { it != savedDate }?.let { ranked += 5 to DateSuggestion(it, DateSource.FILE_MODIFIED) }

        val seen = mutableSetOf<LocalDate>()
        return ranked
            .withIndex()
            .sortedWith(compareBy({ it.value.first }, { it.index }))
            .map { it.value.second }
            .map { s -> s.copy(alternate = s.alternate?.takeIf { usable(it, currentDate, today) }) }
            .filter { usable(it.date, currentDate, today) && seen.add(it.date) }
            .take(MAX_SUGGESTIONS)
    }

    private fun usable(date: LocalDate, currentDate: LocalDate, today: LocalDate): Boolean =
        date != currentDate && !date.isAfter(today) && date.year >= MIN_YEAR

    /** Every date in [text], in reading order, read day-first unless the document shows it is month-first. */
    fun findInText(text: String): List<Found> {
        val lines = text.lines()
        val perLine = lines.map { scanLine(it) }
        val numeric = perLine.flatten().filterIsInstance<Token.Numeric>()
        val monthFirst = numeric.any { it.a in 1..12 && it.b > 12 } && numeric.none { it.a > 12 && it.b in 1..12 }

        val found = mutableListOf<Found>()
        for ((index, tokens) in perLine.withIndex()) {
            if (tokens.isEmpty()) continue
            val (label, low) = labelIn(lines[index])
                ?: previousLabel(lines, perLine, index)
                ?: (null to false)
            for (token in tokens) {
                val reading = when (token) {
                    is Token.Exact -> token.date to null
                    is Token.Numeric -> token.read(monthFirst) ?: continue
                }
                found += Found(reading.first, reading.second, label, low)
            }
        }
        return found
    }

    /** A date in a file name: `2025-03-14`, `20250314` (camera and scanner names) or day-first `14-03-2025`. */
    fun findInFileName(name: String): LocalDate? {
        val base = name.substringBeforeLast('.')
        fileYmd.find(base)?.let { m ->
            date(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())?.let { return it }
        }
        fileDmy.find(base)?.let { m ->
            date(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt())?.let { return it }
        }
        return null
    }

    private sealed interface Token {
        /** ISO or named-month date: only one reading. */
        data class Exact(val date: LocalDate) : Token

        /** `a-b-year` with both parts numeric. */
        data class Numeric(val a: Int, val b: Int, val year: Int) : Token {
            fun read(monthFirst: Boolean): Pair<LocalDate, LocalDate?>? {
                val dayFirst = date(year, b, a)
                val monthFirstDate = date(year, a, b)
                return when {
                    dayFirst == null -> monthFirstDate?.let { it to null }
                    monthFirstDate == null || dayFirst == monthFirstDate -> dayFirst to null
                    monthFirst -> monthFirstDate to dayFirst
                    else -> dayFirst to monthFirstDate
                }
            }
        }
    }

    private fun scanLine(line: String): List<Token> {
        if (line.isBlank()) return emptyList()
        val taken = mutableListOf<IntRange>()
        val hits = mutableListOf<Pair<Int, Token>>()
        fun free(r: IntRange) = taken.none { it.first <= r.last && r.first <= it.last }
        fun add(r: IntRange, t: Token?) {
            if (t == null || !free(r)) return
            taken += r
            hits += r.first to t
        }
        isoPattern.findAll(line).forEach { m ->
            add(m.range, date(m.groupValues[1].toInt(), m.groupValues[3].toInt(), m.groupValues[4].toInt())?.let(Token::Exact))
        }
        namedDmyPattern.findAll(line).forEach { m ->
            val month = ReceiptFactExtractor.monthMap[m.groupValues[2].lowercase()]
            add(m.range, month?.let { date(m.groupValues[3].toInt(), it, m.groupValues[1].toInt()) }?.let(Token::Exact))
        }
        namedMdyPattern.findAll(line).forEach { m ->
            val month = ReceiptFactExtractor.monthMap[m.groupValues[1].lowercase()]
            add(m.range, month?.let { date(m.groupValues[3].toInt(), it, m.groupValues[2].toInt()) }?.let(Token::Exact))
        }
        numericFourPattern.findAll(line).forEach { m ->
            add(m.range, Token.Numeric(m.groupValues[1].toInt(), m.groupValues[3].toInt(), m.groupValues[4].toInt()))
        }
        numericTwoPattern.findAll(line).forEach { m ->
            val yy = m.groupValues[4].toInt()
            val year = if (yy <= 79) 2000 + yy else 1900 + yy
            add(m.range, Token.Numeric(m.groupValues[1].toInt(), m.groupValues[3].toInt(), year))
        }
        return hits.sortedBy { it.first }.map { it.second }
    }

    /** The label on a line of its own just above (`Factuurdatum:` then `14-03-2025`), as PDF text layers often do. */
    private fun previousLabel(lines: List<String>, perLine: List<List<Token>>, index: Int): Pair<String, Boolean>? {
        for (i in index - 1 downTo maxOf(0, index - 2)) {
            if (lines[i].isBlank()) continue
            if (perLine[i].isNotEmpty()) return null
            return labelIn(lines[i])
        }
        return null
    }

    private fun labelIn(line: String): Pair<String, Boolean>? {
        lowLabelPattern.find(line)?.let { return it.value.uppercase().replace(Regex("""\s+"""), " ") to true }
        labelPattern.find(line)?.let { return it.value.uppercase().replace(Regex("""\s+"""), " ") to false }
        return null
    }

    private fun date(year: Int, month: Int, day: Int): LocalDate? {
        if (year < MIN_YEAR || year > 2099 || month !in 1..12 || day !in 1..31) return null
        return runCatching { LocalDate.of(year, month, day) }.getOrNull()
    }

    private const val MIN_YEAR = 1990

    private val isoPattern = Regex("""(?<![\d.\-/])(19\d{2}|20\d{2})([-/.])(\d{1,2})\2(\d{1,2})(?![\d])""")
    private val numericFourPattern = Regex("""(?<![\d.\-/,])(\d{1,2})([-/.])(\d{1,2})\2(19\d{2}|20\d{2})(?!\d)""")
    private val numericTwoPattern = Regex("""(?<![\d.\-/,])(\d{1,2})([-/.])(\d{1,2})\2(\d{2})(?![\d.,\-/])""")
    private val namedDmyPattern = Regex("""(?<!\d)(\d{1,2})\.?\s+([A-Za-zÀ-ÿ]{3,10})\.?,?\s+(19\d{2}|20\d{2})(?!\d)""")
    private val namedMdyPattern = Regex("""\b([A-Za-zÀ-ÿ]{3,10})\.?\s+(\d{1,2})(?:st|nd|rd|th)?,?\s+(19\d{2}|20\d{2})(?!\d)""")

    private val fileYmd = Regex("""(?<!\d)(19\d{2}|20\d{2})[-_.]?(\d{2})[-_.]?(\d{2})(?!\d)""")
    private val fileDmy = Regex("""(?<!\d)(\d{2})[-_.](\d{2})[-_.](19\d{2}|20\d{2})(?!\d)""")

    /** Labels of the day something happened: invoice, order, purchase, delivery, ticket date. */
    private val labelPattern = Regex(
        """(?i)\b(?:factuurdatum|besteldatum|orderdatum|aankoopdatum|koopdatum|leverdatum|afleverdatum|verzenddatum|""" +
            """transactiedatum|boekingsdatum|betaaldatum|datum|invoice\s+date|order\s+date|purchase\s+date|""" +
            """date\s+of\s+purchase|delivery\s+date|issue\s+date|date|rechnungsdatum|bestelldatum|kaufdatum|""" +
            """lieferdatum|date\s+de\s+facture|data|fecha)\b"""
    )

    /** Labels of a date that is rarely the memory's own day: payment deadlines, expiry, birth dates. */
    private val lowLabelPattern = Regex(
        """(?i)\b(?:vervaldatum|uiterste\s+betaaldatum|betalen\s+voor|geldig\s+tot|houdbaar\s+tot|garantie\s+tot|""" +
            """geboortedatum|due\s+date|pay\s+by|valid\s+until|expiry\s+date|expires|f[äa]lligkeitsdatum|""" +
            """g[üu]ltig\s+bis|date\s+d'[ée]ch[ée]ance)\b"""
    )
}
