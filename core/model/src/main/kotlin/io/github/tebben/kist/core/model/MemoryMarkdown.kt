package io.github.tebben.kist.core.model

import java.time.LocalDate
import java.time.LocalTime

/**
 * Light markdown for memory text, read at display time only: the stored text is never rewritten.
 *
 * Covers what people type or paste into a note: headings, `-`/`*`/`•`/`1.` lists, `- [ ]` task lists, quotes,
 * fenced code, rules, and inline bold, italic, strike, code and links. Single line breaks are kept as line breaks
 * (notes are written line by line), and a blank line starts a new paragraph and stays as [Blank]. Plain text that never uses markdown
 * comes out as the same text, so nothing is lost when the parser has nothing to do.
 *
 * [toPlainText] is the index view: the same words without the markdown symbols, so `**` or `#` never reach
 * full-text search or the embedder. [preview] is the one-glance view for slots.
 */
object MemoryMarkdown {

    sealed interface Block
    data class Paragraph(val lines: List<String>) : Block
    data class Heading(val level: Int, val text: String) : Block
    data class Quote(val lines: List<String>) : Block
    data class Code(val text: String) : Block
    data object Rule : Block
    /** Empty lines typed between two blocks, so the space someone left stays the size they left it. */
    data class Blank(val lines: Int) : Block
    data class ListBlock(val items: List<ListItem>) : Block

    sealed interface Marker {
        data object Bullet : Marker
        data class Number(val value: Int) : Marker
        data class Task(val checked: Boolean) : Marker
    }

    data class ListItem(val marker: Marker, val depth: Int, val text: String)

    /** A run of inline text with its styles, and a link target when it is tappable. */
    data class Run(
        val text: String,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val strike: Boolean = false,
        val code: Boolean = false,
        val link: LinkTarget? = null
    )

    sealed interface LinkTarget {
        /** `https://…`, `mailto:…` or `tel:…`; opens in the matching app. */
        data class Uri(val uri: String) : LinkTarget
        /** A date (and time) mentioned in the text; hands off to the calendar app. */
        data class Date(val date: EventDate) : LinkTarget
        /** Another memory named by its code (`MEM·014`); opens it (ADR 0028). */
        data class Memory(val id: Long) : LinkTarget
    }

    private const val MAX_DEPTH = 3

    private val fence = Regex("""^\s{0,3}(```|~~~)""")
    private val heading = Regex("""^\s{0,3}(#{1,6})\s+(.*?)(\s+#+)?\s*$""")
    private val rule = Regex("""^\s{0,3}([-*_])(\s*\1){2,}\s*$""")
    private val quote = Regex("""^\s{0,3}>\s?(.*)$""")
    private val bullet = Regex("""^(\s*)([-*+•·–])\s+(.*)$""")
    private val ordered = Regex("""^(\s*)(\d{1,3})[.)]\s+(.*)$""")
    private val task = Regex("""^\[([ xX])]\s+(.*)$""")

    /** Markdown-looking characters; text without any of them skips the parser. */
    private val markdownChars = Regex("""[*_`#>\[~•·–]|^\s*([-+]|\d{1,3}[.)])\s""", RegexOption.MULTILINE)

    /** True when [text] may hold markdown (cheap pre-check for list views). */
    fun mayContainMarkdown(text: String): Boolean = markdownChars.containsMatchIn(text)

    fun parse(text: String): List<Block> {
        val blocks = mutableListOf<Block>()
        val paragraph = mutableListOf<String>()
        val quoteLines = mutableListOf<String>()
        val items = mutableListOf<ListItem>()

        fun flushParagraph() {
            if (paragraph.isNotEmpty()) blocks += Paragraph(paragraph.toList())
            paragraph.clear()
        }
        fun flushQuote() {
            if (quoteLines.isNotEmpty()) blocks += Quote(quoteLines.toList())
            quoteLines.clear()
        }
        fun flushList() {
            if (items.isNotEmpty()) blocks += ListBlock(items.toList())
            items.clear()
        }
        fun flushAll() {
            flushParagraph(); flushQuote(); flushList()
        }

        val lines = text.replace("\r\n", "\n").replace('\t', ' ').split('\n')
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val fenceMatch = fence.find(line)
            if (fenceMatch != null) {
                val marker = fenceMatch.groupValues[1]
                val code = mutableListOf<String>()
                var j = i + 1
                while (j < lines.size && !lines[j].trimStart().startsWith(marker)) code += lines[j++]
                if (j < lines.size) {
                    flushAll()
                    blocks += Code(code.joinToString("\n"))
                    i = j + 1
                    continue
                }
                // No closing fence: an ordinary line.
            }
            if (line.isBlank()) {
                flushAll()
                when (val last = blocks.lastOrNull()) {
                    null -> Unit
                    is Blank -> blocks[blocks.lastIndex] = Blank(last.lines + 1)
                    else -> blocks += Blank(1)
                }
                i++
                continue
            }
            val headingMatch = heading.find(line)
            if (headingMatch != null) {
                flushAll()
                blocks += Heading(headingMatch.groupValues[1].length, headingMatch.groupValues[2].trim())
                i++
                continue
            }
            if (rule.matches(line)) {
                flushAll()
                blocks += Rule
                i++
                continue
            }
            val quoteMatch = quote.find(line)
            if (quoteMatch != null) {
                flushParagraph(); flushList()
                quoteLines += quoteMatch.groupValues[1]
                i++
                continue
            }
            val listItem = listItemOf(line)
            if (listItem != null) {
                flushParagraph(); flushQuote()
                items += listItem
                i++
                continue
            }
            if (items.isNotEmpty() && line.startsWith("  ")) {
                // Indented continuation of the previous list item.
                val last = items.removeAt(items.lastIndex)
                items += last.copy(text = last.text + "\n" + line.trim())
                i++
                continue
            }
            flushQuote(); flushList()
            paragraph += line.trimEnd()
            i++
        }
        flushAll()
        if (blocks.lastOrNull() is Blank) blocks.removeAt(blocks.lastIndex)
        return blocks
    }

    private fun listItemOf(line: String): ListItem? {
        bullet.find(line)?.let { m ->
            val body = m.groupValues[3]
            val depth = depthOf(m.groupValues[1])
            val taskMatch = task.find(body)
            return if (taskMatch != null) {
                ListItem(Marker.Task(taskMatch.groupValues[1] != " "), depth, taskMatch.groupValues[2])
            } else {
                ListItem(Marker.Bullet, depth, body)
            }
        }
        ordered.find(line)?.let { m ->
            return ListItem(Marker.Number(m.groupValues[2].toInt()), depthOf(m.groupValues[1]), m.groupValues[3])
        }
        return null
    }

    private fun depthOf(indent: String): Int = (indent.length / 2).coerceAtMost(MAX_DEPTH)

    // ---- Inline ----------------------------------------------------------------------------------------------

    private val linkPattern = Regex("""\[([^\]\n]+)]\(\s*(<?)([^)\s>]+)>?(?:\s+"[^"]*")?\s*\)""")

    /** Inline markdown of one line or item into styled runs, without auto-detected links. */
    fun parseInline(text: String): List<Run> {
        val out = mutableListOf<Run>()
        parseInlineInto(text, Run(""), out)
        return merge(out)
    }

    private fun parseInlineInto(text: String, style: Run, out: MutableList<Run>) {
        val plain = StringBuilder()
        fun flush() {
            if (plain.isNotEmpty()) out += style.copy(text = plain.toString())
            plain.clear()
        }
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\\' && i + 1 < text.length && text[i + 1] in ESCAPABLE) {
                plain.append(text[i + 1])
                i += 2
                continue
            }
            if (c == '`') {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    flush()
                    out += style.copy(text = text.substring(i + 1, end), code = true)
                    i = end + 1
                    continue
                }
            }
            if (c == '[' && style.link == null) {
                val m = linkPattern.matchAt(text, i)
                if (m != null) {
                    val url = normalizeUrl(m.groupValues[3])
                    if (url != null) {
                        flush()
                        parseInlineInto(m.groupValues[1], style.copy(link = LinkTarget.Uri(url)), out)
                        i = m.range.last + 1
                        continue
                    }
                }
            }
            val double = if (i + 1 < text.length && text[i + 1] == c) "$c$c" else null
            if ((c == '*' || c == '_') && double != null) {
                val end = closingDelimiter(text, i, double)
                if (end != null) {
                    flush()
                    parseInlineInto(text.substring(i + 2, end), style.copy(bold = true), out)
                    i = end + 2
                    continue
                }
            }
            if (c == '~' && double != null) {
                val end = closingDelimiter(text, i, double)
                if (end != null) {
                    flush()
                    parseInlineInto(text.substring(i + 2, end), style.copy(strike = true), out)
                    i = end + 2
                    continue
                }
            }
            if ((c == '*' || c == '_') && double == null) {
                val end = closingDelimiter(text, i, c.toString())
                if (end != null) {
                    flush()
                    parseInlineInto(text.substring(i + 1, end), style.copy(italic = true), out)
                    i = end + 1
                    continue
                }
            }
            plain.append(c)
            i++
        }
        flush()
    }

    /**
     * Index of the closing [delim] for an opening one at [start], or `null`. The emphasis must hug its text
     * (`**a**`, not `** a **`), and underscores only count at word edges, so `file_name_v2` stays as typed.
     */
    private fun closingDelimiter(text: String, start: Int, delim: String): Int? {
        val open = start + delim.length
        if (open >= text.length || text[open].isWhitespace()) return null
        val underscore = delim[0] == '_'
        if (underscore && start > 0 && text[start - 1].isLetterOrDigit()) return null
        if (delim == "*" && start > 0 && text[start - 1] == '*') return null
        var j = open
        while (true) {
            val end = text.indexOf(delim, j)
            if (end < 0) return null
            val after = end + delim.length
            val tightBefore = !text[end - 1].isWhitespace()
            val singleOk = delim.length > 1 || (after >= text.length || text[after] != delim[0]) && text[end - 1] != delim[0]
            val wordEdgeOk = !underscore || after >= text.length || !text[after].isLetterOrDigit()
            if (end > open && tightBefore && singleOk && wordEdgeOk) return end
            j = end + 1
        }
    }

    private fun normalizeUrl(raw: String): String? {
        val lower = raw.lowercase()
        return when {
            lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("mailto:") ||
                lower.startsWith("tel:") || lower.startsWith("geo:") -> raw
            lower.startsWith("www.") -> "https://$raw"
            else -> null
        }
    }

    private fun merge(runs: List<Run>): List<Run> {
        val out = mutableListOf<Run>()
        for (run in runs) {
            if (run.text.isEmpty()) continue
            val last = out.lastOrNull()
            if (last != null && last.copy(text = "") == run.copy(text = "")) {
                out[out.lastIndex] = last.copy(text = last.text + run.text)
            } else {
                out += run
            }
        }
        return out
    }

    private const val ESCAPABLE = "\\`*_{}[]()#+-.!~>|"

    // ---- Plain views -----------------------------------------------------------------------------------------

    /**
     * The words of [text] without markdown symbols, one block per line: the form that goes into full-text
     * search and the embedder. Link labels stay, link targets go; bare URLs typed as text stay.
     */
    fun toPlainText(text: String): String {
        if (!mayContainMarkdown(text)) return text
        return parse(text).flatMap { block ->
            when (block) {
                is Paragraph -> block.lines.map(::plainInline)
                is Heading -> listOf(plainInline(block.text))
                is Quote -> block.lines.map(::plainInline)
                is Code -> listOf(block.text)
                Rule, is Blank -> emptyList()
                is ListBlock -> block.items.map { plainInline(it.text) }
            }
        }.joinToString("\n")
    }

    /**
     * Slot preview: plain text that still reads as a list (`· milk`, `1. Preheat`, `[x] eggs`), with headings
     * as their words and no other symbols. Lines stay lines; the slot cuts it at three.
     */
    fun preview(text: String): String {
        if (!mayContainMarkdown(text)) return text
        return parse(text).flatMap { block ->
            when (block) {
                is Paragraph -> block.lines.map(::plainInline)
                is Heading -> listOf(plainInline(block.text))
                is Quote -> block.lines.map(::plainInline)
                is Code -> block.text.lines()
                Rule, is Blank -> emptyList()
                is ListBlock -> block.items.map { item ->
                    "  ".repeat(item.depth) + markerLabel(item.marker) + " " + plainInline(item.text).replace('\n', ' ')
                }
            }
        }.joinToString("\n")
    }

    /** Monospace marker shown before a list item. */
    fun markerLabel(marker: Marker): String = when (marker) {
        Marker.Bullet -> "·"
        is Marker.Number -> "${marker.value}."
        is Marker.Task -> if (marker.checked) "[x]" else "[ ]"
    }

    private fun plainInline(text: String): String =
        if (!mayContainMarkdown(text)) text else parseInline(text).joinToString("") { it.text }

    // ---- Auto links ------------------------------------------------------------------------------------------

    private val urlPattern =
        Regex("""(?i)\b(?:https?://|www\.)[^\s<>()\[\]{}"']+[^\s<>()\[\]{}"'.,;:!?]""")
    private val emailPattern = Regex("""(?<![\w.+-])[\w.+-]+@[\w-]+(?:\.[\w-]+)*\.[a-zA-Z]{2,}(?![\w-])""")

    /** `+31 6 12345678`, `+31 (0)20 123 4567`, `06-12345678`, `020 123 4567`: international or 10-digit national. */
    private val phonePattern = Regex(
        """(?<![\w+/.,-])(?:\+\d{2,3}[ -]?(?:\(0\)[ -]?)?\d(?:[ -]?\d){7,10}|0\d(?:[ -]?\d){8})(?![\w/:-]|[.,]\d)"""
    )

    /** `MEM·014`, and what a phone keyboard makes of it: `MEM 14`, `MEM-14`, `MEM.14`. Capitals only. */
    private val memoryCodePattern = Regex("""(?<![\p{L}\d])MEM[ ·•∙.-]?(\d{1,9})(?![\p{L}\d])""")

    private const val TIME_SUFFIX = """(?:,?\s*(?:om|at|@|-)?\s*([01]?\d|2[0-3])[\:.]([0-5]\d)(?![\d.,:]))?"""
    private val isoDatePattern = Regex("""(?<![\d-])(\d{4})-(\d{2})-(\d{2})(?![\d-])$TIME_SUFFIX""")
    private val dmyDatePattern = Regex("""(?<![\d./-])(\d{1,2})([-/.])(\d{1,2})\2(\d{4})(?![\d./-])$TIME_SUFFIX""")
    private val monthDatePattern = Regex(
        """(?i)(?<![\p{L}\d])(\d{1,2})\s+(januari|january|jan|februari|february|feb|maart|march|mrt|mar|april|apr|mei|may|""" +
            """juni|june|jun|juli|july|jul|augustus|august|aug|september|sept|sep|oktober|october|okt|oct|november|nov|""" +
            """december|dec)\.?\s+(\d{4})(?!\d)$TIME_SUFFIX"""
    )

    private val months = mapOf(
        "jan" to 1, "feb" to 2, "maa" to 3, "mrt" to 3, "mar" to 3, "apr" to 4, "mei" to 5, "may" to 5,
        "jun" to 6, "jul" to 7, "aug" to 8, "sep" to 9, "okt" to 10, "oct" to 10, "nov" to 11, "dec" to 12
    )

    /**
     * Splits each plain run of [runs] on URLs, e-mail addresses, memory codes, dates and phone numbers so they can be
     * tapped.
     * Code and runs that already link are left alone.
     */
    fun linkify(runs: List<Run>, dates: Boolean = true, memories: Boolean = true): List<Run> = runs.flatMap { run ->
        if (run.code || run.link != null) listOf(run) else linkifyRun(run, dates, memories)
    }

    /** [text] as typed, with only its memory codes made tappable: titles, which show no other formatting. */
    fun memoryLinks(text: String): List<Run> {
        val run = Run(text)
        val found = memoryCodePattern.findAll(text).mapNotNull(::memoryCode).toList()
        return if (found.isEmpty()) listOf(run) else split(run, found)
    }

    private fun memoryCode(match: MatchResult): Found? =
        match.groupValues[1].toLongOrNull()?.takeIf { it > 0 }?.let { Found(match.range, LinkTarget.Memory(it)) }

    /** Inline runs of [text] with auto links: what one line or item renders as. */
    fun richLine(text: String, dates: Boolean = true, memories: Boolean = true): List<Run> =
        linkify(parseInline(text), dates, memories)

    private data class Found(val range: IntRange, val target: LinkTarget)

    private fun linkifyRun(run: Run, dates: Boolean, memories: Boolean): List<Run> {
        val text = run.text
        val found = mutableListOf<Found>()
        fun free(range: IntRange) = found.none { it.range.first <= range.last && range.first <= it.range.last }

        urlPattern.findAll(text).forEach { m -> normalizeUrl(m.value)?.let { found += Found(m.range, LinkTarget.Uri(it)) } }
        emailPattern.findAll(text).forEach { m -> if (free(m.range)) found += Found(m.range, LinkTarget.Uri("mailto:${m.value}")) }
        if (memories) memoryCodePattern.findAll(text).forEach { m -> memoryCode(m)?.let { if (free(m.range)) found += it } }
        if (dates) {
            isoDatePattern.findAll(text).forEach { m ->
                val (y, mo, d) = m.destructured
                eventDate(y, mo, d, m.groupValues[4], m.groupValues[5])?.let { if (free(m.range)) found += Found(m.range, it) }
            }
            dmyDatePattern.findAll(text).forEach { m ->
                eventDate(m.groupValues[4], m.groupValues[3], m.groupValues[1], m.groupValues[5], m.groupValues[6])
                    ?.let { if (free(m.range)) found += Found(m.range, it) }
            }
            monthDatePattern.findAll(text).forEach { m ->
                val month = months[m.groupValues[2].lowercase().take(3)]?.toString() ?: return@forEach
                eventDate(m.groupValues[3], month, m.groupValues[1], m.groupValues[4], m.groupValues[5])
                    ?.let { if (free(m.range)) found += Found(m.range, it) }
            }
        }
        phonePattern.findAll(text).forEach { m ->
            if (free(m.range)) found += Found(m.range, LinkTarget.Uri("tel:" + m.value.replace("(0)", "").filter { it == '+' || it.isDigit() }))
        }
        return if (found.isEmpty()) listOf(run) else split(run, found)
    }

    /** [run] cut at every link in [found]. */
    private fun split(run: Run, found: List<Found>): List<Run> {
        val text = run.text
        val out = mutableListOf<Run>()
        var cursor = 0
        for (f in found.sortedBy { it.range.first }) {
            if (f.range.first > cursor) out += run.copy(text = text.substring(cursor, f.range.first))
            out += run.copy(text = text.substring(f.range.first, f.range.last + 1).trimEnd(), link = f.target)
            val trailing = text.substring(f.range.first, f.range.last + 1).let { it.length - it.trimEnd().length }
            if (trailing > 0) out += run.copy(text = " ".repeat(trailing))
            cursor = f.range.last + 1
        }
        if (cursor < text.length) out += run.copy(text = text.substring(cursor))
        return out
    }

    private fun eventDate(year: String, month: String, day: String, hour: String, minute: String): LinkTarget.Date? {
        val date = runCatching { LocalDate.of(year.toInt(), month.toInt(), day.toInt()) }.getOrNull() ?: return null
        val time = if (hour.isNotEmpty()) runCatching { LocalTime.of(hour.toInt(), minute.toInt()) }.getOrNull() else null
        return LinkTarget.Date(EventDate(date, time))
    }
}
