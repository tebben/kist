package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MemoryFile
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.QueryTokenizer

/** Which photo or file of a memory with several a search or question is about (ADR 0030). */
object MatchedFile {

    /** From this length on a word also counts inside a longer one, as Dutch joins them (`trein` in `treinkaartje`). */
    private const val MIN_PART_CHARS = 4
    private val word = Regex("""[\p{L}\p{N}]+""")

    /**
     * The file whose own words (what was read from it, its description, its name) hold the most of [query], else
     * [photoHit], the photo that looks most like it. Words in the user's note are about the memory as a whole and do
     * not count. `null` when nothing points at one file, or [record] has only one.
     */
    fun of(record: MemoryRecord, query: String, photoHit: Long?): MemoryFile? {
        if (record.files.size < 2) return null
        val byLooks = photoHit?.let { id -> record.files.firstOrNull { it.id == id } }
        val asked = QueryTokenizer.contentTerms(query).map(PassageExtractor::fold).distinct()
        val inNote = held(asked, record.raw.text).toSet()
        val terms = asked.filter { it !in inNote }
        if (terms.isEmpty()) return byLooks
        val scores = record.files.associateWith { file ->
            held(terms, listOfNotNull(file.reading?.ocrText, file.reading?.caption, file.name).joinToString("\n")).size
        }
        val best = scores.values.max()
        if (best == 0) return byLooks
        val matches = record.files.filter { scores[it] == best }
        return matches.singleOrNull() ?: byLooks?.takeIf { it in matches }
    }

    private fun held(terms: List<String>, text: String): List<String> {
        if (terms.isEmpty() || text.isBlank()) return emptyList()
        val folded = PassageExtractor.fold(text)
        val words = word.findAll(folded).mapTo(HashSet()) { it.value }
        return terms.filter { it in words || (it.length >= MIN_PART_CHARS && it in folded) }
    }
}
