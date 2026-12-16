package io.github.tebben.kist.core.engine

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

    private fun buildEvidenceTitle(record: MemoryRecord): String {
        val facts = record.derived.structuredFacts?.takeIf { it.isNotBlank() }
        val location = PlaceLabels.display(record)
        return when {
            facts != null -> facts
            location != null -> "${record.space.name} · $location"
            else -> record.raw.text.take(48)
        }
    }
}
