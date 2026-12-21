package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryMarkdown
import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.SourceCitation

/** Extracts and resolves `[MEM·XXX]` or `[#ID]` citation stamps from synthesized answers. */
object CitationParser {
    private val citationPattern = Regex("""\[(?:MEM·|#)(\d+)\]""")

    /** One bracketed or parenthesised group that names at least one `MEM` code. */
    private val citationGroup = Regex("""[\[(]([^\[\]()]*\bMEM[^\[\]()]*)[\])]""", RegexOption.IGNORE_CASE)
    private val groupCode = Regex("""(?:\bMEM\s*[·•∙.\:\-_]?\s*|#)?(\d{1,9})\b""", RegexOption.IGNORE_CASE)
    private val groupGlue = Regex("""(?:[\s,;&/+·]|\band\b|\ben\b|\bund\b)*""", RegexOption.IGNORE_CASE)
    private val bareCode = Regex("""(?<![\[(\w])MEM[·•∙](\d{1,9})\b(?!\])""")

    /**
     * Rewrites the ways a small model writes a citation (`[MEM·002, MEM·005]`, `(MEM·004)`, `[MEM.4]`, a bare
     * `MEM·004`) as separate `[MEM·XXX]` stamps. A group with any other words in it is prose and stays as it is.
     */
    fun normalize(text: String): String {
        val grouped = citationGroup.replace(text) { m ->
            val inside = m.groupValues[1]
            val ids = groupCode.findAll(inside).mapNotNull { it.groupValues[1].toLongOrNull() }.distinct().toList()
            if (ids.isEmpty() || !groupGlue.matches(groupCode.replace(inside, " "))) {
                m.value
            } else {
                ids.joinToString(" ") { "[${EuropeanFormat.formatMemoryCode(it)}]" }
            }
        }
        return bareCode.replace(grouped) { m -> "[${EuropeanFormat.formatMemoryCode(m.groupValues[1].toLong())}]" }
    }

    /** Returns ordered unique numeric memory IDs cited in [text]. */
    fun extractCitedIds(text: String): List<Long> =
        citationPattern.findAll(text)
            .mapNotNull { it.groupValues[1].toLongOrNull() }
            .distinct()
            .toList()

    /** Location of one citation stamp inside an answer, used to render it as an inline chip. */
    data class CitationSpan(val range: IntRange, val memoryId: Long)

    /** Returns every citation stamp in [text] with its character range, in reading order (duplicates kept). */
    fun findCitationSpans(text: String): List<CitationSpan> =
        citationPattern.findAll(text)
            .mapNotNull { m -> m.groupValues[1].toLongOrNull()?.let { CitationSpan(m.range, it) } }
            .toList()

    /**
     * Maps cited IDs in [answer] against [candidates], preserving answer citation order. An answer that cites
     * nothing has no sources: guessing the top search hit put unrelated memories under right and wrong answers alike.
     */
    fun resolveCitations(answer: String, candidates: List<MemoryRecord>): List<SourceCitation> {
        val byId = candidates.associateBy { it.raw.id }
        val resolved = extractCitedIds(answer)
            .mapNotNull { byId[it] }

        return resolved.map { record ->
            SourceCitation(
                memoryId = record.raw.id,
                memoryCode = record.raw.code,
                title = buildEvidenceTitle(record),
                capturedDate = record.raw.capturedDate,
                space = record.space,
                kind = record.raw.kind,
                mediaRelPath = record.raw.mediaRelPath
            )
        }
    }

    private const val MAX_TITLE_CHARS = 64

    /**
     * One line naming the source: receipt facts (store · total · date), else the user's own words, else the AI summary
     * or the text read off the media. Code, date and Space sit next to it on the card, so the title never repeats them.
     */
    internal fun buildEvidenceTitle(record: MemoryRecord): String {
        val receiptFacts = record.derived.structuredFacts
            ?.takeIf { record.mediaType == MediaType.RECEIPT && it.isNotBlank() }
        val note = MemoryMarkdown.toPlainText(record.raw.text).takeUnless { CapturePlaceholders.isPlaceholder(it) }
        val location = PlaceLabels.display(record)
        val title = listOf(
            receiptFacts,
            note,
            record.derived.summary,
            record.derived.ocrText,
            location?.let { "${record.space.name} · $it" }
        ).firstOrNull { !it.isNullOrBlank() } ?: record.raw.text
        return title.replace(WHITESPACE, " ").trim().take(MAX_TITLE_CHARS)
    }

    private val WHITESPACE = Regex("""\s+""")
}
