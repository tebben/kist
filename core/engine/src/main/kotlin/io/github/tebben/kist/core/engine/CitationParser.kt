package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryMarkdown
import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.SourceCitation

/** Extracts and resolves `[MEM·XXX]` or `[#ID]` citation stamps from synthesized answers. */
object CitationParser {
    private val citationPattern = Regex("""\[(?:MEM·|#)(\d+)\]""")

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

    /** Maps cited IDs in [answer] against [candidates], preserving answer citation order. */
    fun resolveCitations(answer: String, candidates: List<MemoryRecord>): List<SourceCitation> {
        val byId = candidates.associateBy { it.raw.id }
        val resolved = extractCitedIds(answer)
            .mapNotNull { byId[it] }
            .ifEmpty { candidates.take(1) }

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
