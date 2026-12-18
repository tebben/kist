package io.github.tebben.kist.core.engine

/**
 * The stored AI text of a memory: the image caption, then the LLM summary, joined by [SEPARATOR].
 *
 * Small models often answer the summary prompt by rewording the caption ("A monitor shows a game map." ·
 * "The photo shows a game map on a monitor."). [paraphrases] catches that in any word order, so the second
 * line is dropped when it is written ([join]) and when older rows are read back ([collapse]).
 */
object AiSummaryText {

    const val SEPARATOR = " · "

    /**
     * Share of the candidate's content words that must also be in the source. Kept high: a summary that adds
     * one real fact (a name, a place, a product) to a short caption stays.
     */
    const val PARAPHRASE_COVERAGE = 0.8

    private const val MIN_CONTENT_WORD = 4
    private const val MIN_STEM = 5

    /** Words that say "this is a picture" and nothing about it, in the summary languages Kist writes. */
    private val genericWords = setOf(
        "photo", "picture", "image", "screenshot", "shows", "showing", "depicts", "there",
        "foto", "afbeelding", "beeld", "schermafbeelding", "toont", "laat", "zien", "staat", "is"
    )

    private val wordSplit = Regex("""[^\p{L}\p{N}]+""")

    /** Caption first, then the summary unless it only rewords the caption. */
    fun join(caption: String?, summary: String?): String? {
        val parts = listOfNotNull(caption?.trim()?.ifBlank { null }, summary?.trim()?.ifBlank { null })
        return collapseParts(parts).joinToString(SEPARATOR).ifBlank { null }
    }

    /** Drops any part of a stored AI text that only rewords an earlier part. */
    fun collapse(stored: String): String {
        val parts = stored.split(SEPARATOR).map(String::trim).filter(String::isNotEmpty)
        if (parts.size < 2) return stored
        return collapseParts(parts).joinToString(SEPARATOR)
    }

    private fun collapseParts(parts: List<String>): List<String> {
        val kept = mutableListOf<String>()
        parts.forEach { part -> if (kept.none { paraphrases(part, it) }) kept += part }
        return kept
    }

    /**
     * True when [candidate] says nothing beyond [source]: at least [PARAPHRASE_COVERAGE] of its content words
     * appear in [source] (same word, or a shared stem such as `element` / `elementen`), in any order, and it
     * brings no number that [source] lacks.
     */
    fun paraphrases(candidate: String, source: String?): Boolean {
        if (source.isNullOrBlank() || candidate.isBlank()) return false
        if (LlmEnrichmentParser.restatesNote(candidate, source)) return true
        if (SemanticEchoGuard.addsNumbers(candidate, source)) return false
        val words = contentWords(candidate)
        if (words.size < 2) return false
        val sourceWords = contentWords(source)
        val covered = words.count { word -> sourceWords.any { sameWord(word, it) } }
        return covered.toDouble() / words.size >= PARAPHRASE_COVERAGE
    }

    private fun contentWords(text: String): Set<String> =
        text.lowercase().split(wordSplit)
            .filter { it.length >= MIN_CONTENT_WORD && it !in genericWords }
            .toSet()

    private fun sameWord(a: String, b: String): Boolean {
        if (a == b) return true
        val (short, long) = if (a.length <= b.length) a to b else b to a
        return short.length >= MIN_STEM && long.startsWith(short)
    }
}
