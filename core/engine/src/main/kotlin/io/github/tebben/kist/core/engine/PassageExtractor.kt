package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.QueryTokenizer
import java.text.Normalizer

/**
 * Selects query-centered overlapping passage windows from long documents or notes so clauses,
 * warranty terms, or itinerary details beyond the leading characters stay visible inside Ask's
 * bounded prompt budget.
 */
object PassageExtractor {

    const val TARGET_CHUNK_CHARS = 450
    const val OVERLAP_CHARS = 80
    const val ELLIPSIS_JOINER = " … "

    private const val ADJACENT_MERGE_GAP = 16
    private const val WORD_BOUNDARY_LOOKAHEAD = 25
    private const val LEADING_BOUNDARY_SLACK = 40
    private const val COMBINING_MARKS_PATTERN = """\p{Mn}+"""

    private val combiningMarks = Regex(COMBINING_MARKS_PATTERN)
    private val whitespaceRegex = Regex("""\s+""")
    private val wordRegex = Regex("""[\p{L}\p{N}]+""")
    private val codeTokenRegex = Regex("""[\p{L}\d]+(?:[-/.][\p{L}\d]+)*""")
    private val timeTokenRegex = Regex("""\b\d{1,2}:\d{2}\b""")

    private data class Chunk(
        val index: Int,
        val start: Int,
        val end: Int,
        val text: String
    )

    private data class ScoredChunk(
        val chunk: Chunk,
        val score: Double
    )

    /**
     * Returns [text] untouched (optionally flattened to single spaces) when it fits within [maxChars],
     * otherwise returns the highest-scoring overlapping chunk(s) matching [query] in document order
     * (joined with ` … ` when non-adjacent). Falls back to a clean leading window when nothing matches.
     */
    fun extract(
        text: String,
        query: String,
        maxChars: Int,
        flattenNewlines: Boolean = true
    ): String {
        if (maxChars <= 0) return ""
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        if (flattenNewlines) {
            val flat = flatten(normalized)
            if (flat.length <= maxChars) return flat
        } else {
            val trimmed = normalized.trim()
            if (trimmed.length <= maxChars) return trimmed
        }

        val source = normalized.trim()
        if (source.isEmpty()) return ""

        val chunks = splitChunks(source)
        val contentTerms = QueryTokenizer.contentTerms(query, minLength = 2).map(::fold).distinct()
        val codeTokens = extractCodeTokens(query)

        val scored = chunks.mapNotNull { chunk ->
            val score = scoreChunk(chunk.text, contentTerms, codeTokens)
            if (score > 0.0) ScoredChunk(chunk, score) else null
        }.sortedWith(compareByDescending<ScoredChunk> { it.score }.thenBy { it.chunk.index })

        if (scored.isEmpty()) {
            val fallbackText = if (flattenNewlines) flatten(source) else source
            return trimCleanly(fallbackText, maxChars)
        }

        val chosen = mutableListOf<Chunk>()
        for (candidate in scored) {
            if (chosen.isEmpty()) {
                val renderedSingle = renderSelection(source, listOf(candidate.chunk), flattenNewlines)
                if (renderedSingle.length <= maxChars) {
                    chosen += candidate.chunk
                } else {
                    return sliceAroundMatch(
                        text = if (flattenNewlines) flatten(candidate.chunk.text) else candidate.chunk.text.trim(),
                        contentTerms = contentTerms,
                        codeTokens = codeTokens,
                        maxChars = maxChars
                    )
                }
            } else {
                val rendered = renderSelection(source, chosen + candidate.chunk, flattenNewlines)
                if (rendered.length <= maxChars) {
                    chosen += candidate.chunk
                }
            }
        }

        return renderSelection(source, chosen, flattenNewlines)
    }

    private fun splitChunks(source: String): List<Chunk> {
        val len = source.length
        val chunks = mutableListOf<Chunk>()
        var start = 0
        var index = 0
        while (start < len) {
            val rawEnd = minOf(start + TARGET_CHUNK_CHARS, len)
            val end = if (rawEnd < len) findBestEnd(source, start, rawEnd) else len
            val slice = source.substring(start, end)
            if (slice.isNotBlank()) {
                chunks += Chunk(index = index++, start = start, end = end, text = slice)
            }
            if (end >= len) break
            var nextStart = (end - OVERLAP_CHARS).coerceAtLeast(start + 1)
            if (nextStart > start && nextStart < len && !source[nextStart - 1].isWhitespace()) {
                val limit = minOf(nextStart + WORD_BOUNDARY_LOOKAHEAD, end)
                var cursor = nextStart
                while (cursor < limit && !source[cursor].isWhitespace()) cursor++
                while (cursor < end && source[cursor].isWhitespace()) cursor++
                if (cursor in (start + 1) until end) {
                    nextStart = cursor
                }
            }
            start = nextStart.coerceAtLeast(start + 1)
        }
        return chunks
    }

    private fun findBestEnd(source: String, start: Int, rawEnd: Int): Int {
        val minEnd = start + (TARGET_CHUNK_CHARS * 2 / 3)
        val searchWindow = source.substring(minEnd, rawEnd)

        val para = searchWindow.lastIndexOf("\n\n")
        if (para >= 0) return minEnd + para

        val newline = searchWindow.lastIndexOf('\n')
        if (newline >= 0) return minEnd + newline

        val sentenceEnd = listOf(". ", "! ", "? ")
            .map { searchWindow.lastIndexOf(it) }
            .maxOrNull() ?: -1
        if (sentenceEnd >= 0) return minEnd + sentenceEnd + 1

        val space = searchWindow.lastIndexOf(' ')
        if (space >= 0) return minEnd + space

        return rawEnd
    }

    private fun scoreChunk(
        chunkText: String,
        contentTerms: List<String>,
        codeTokens: List<String>
    ): Double {
        if (contentTerms.isEmpty() && codeTokens.isEmpty()) return 0.0
        val folded = fold(chunkText)
        val wordCounts = HashMap<String, Int>()
        for (match in wordRegex.findAll(folded)) {
            val w = match.value
            wordCounts[w] = (wordCounts[w] ?: 0) + 1
        }

        var score = 0.0
        var distinctMatched = 0
        for (term in contentTerms) {
            val exactCount = wordCounts[term] ?: 0
            if (exactCount > 0) {
                score += 3.0 + 0.5 * (minOf(exactCount, 3) - 1)
                distinctMatched++
            } else if (term.length >= 4 && term in folded) {
                score += 1.8
                distinctMatched++
            }
        }
        for (code in codeTokens) {
            if (code in folded) {
                score += 4.0
            }
        }
        if (distinctMatched >= 2) {
            score += distinctMatched * 1.5
        }
        return score
    }

    private fun renderSelection(
        source: String,
        selected: List<Chunk>,
        flattenNewlines: Boolean
    ): String {
        val sorted = selected.sortedBy { it.start }
        val merged = mutableListOf<IntRange>()
        for (chunk in sorted) {
            val prev = merged.lastOrNull()
            if (prev != null && chunk.start <= prev.last + ADJACENT_MERGE_GAP) {
                merged[merged.lastIndex] = prev.first..maxOf(prev.last, chunk.end)
            } else {
                merged += chunk.start..chunk.end
            }
        }
        return merged.mapNotNull { range ->
            val rawSlice = source.substring(range.first, range.last)
            val formatted = if (flattenNewlines) flatten(rawSlice) else rawSlice.trim()
            formatted.takeIf { it.isNotEmpty() }
        }.joinToString(ELLIPSIS_JOINER)
    }

    private fun sliceAroundMatch(
        text: String,
        contentTerms: List<String>,
        codeTokens: List<String>,
        maxChars: Int
    ): String {
        if (text.length <= maxChars) return text
        val folded = fold(text)
        val firstHit = (codeTokens + contentTerms)
            .mapNotNull { token -> folded.indexOf(token).takeIf { it >= 0 } }
            .minOrNull() ?: 0
        val roughStart = (firstHit - maxChars / 3).coerceIn(0, (text.length - maxChars).coerceAtLeast(0))
        val start = if (roughStart > 0) {
            val ws = text.indexOf(' ', roughStart)
            if (ws in roughStart until minOf(roughStart + 24, text.length - maxChars)) ws + 1 else roughStart
        } else {
            0
        }
        val slice = text.substring(start, minOf(start + maxChars, text.length))
        return trimCleanly(slice, maxChars)
    }

    private fun trimCleanly(text: String, maxChars: Int): String {
        if (text.length <= maxChars) return text
        val minCut = (maxChars - LEADING_BOUNDARY_SLACK).coerceAtLeast(1)
        var cut = -1
        for (i in maxChars downTo minCut) {
            if (i < text.length && text[i].isWhitespace()) {
                cut = i
                break
            }
        }
        val raw = if (cut > 0) text.substring(0, cut) else text.substring(0, maxChars)
        return raw.trimEnd().take(maxChars)
    }

    private fun extractCodeTokens(query: String): List<String> {
        val codes = codeTokenRegex.findAll(query)
            .map { fold(it.value) }
            .filter { it.length >= 2 && it.any(Char::isDigit) }
        val times = timeTokenRegex.findAll(query).map { it.value }
        return (codes + times).distinct().toList()
    }

    private fun flatten(text: String): String =
        whitespaceRegex.replace(text, " ").trim()

    internal fun fold(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(combiningMarks, "")
            .replace('ø', 'o')
            .replace("ß", "ss")
}
