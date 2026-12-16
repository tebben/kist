package io.github.tebben.kist.core.engine

/**
 * Puts back the source spelling of names that a small on-device model "corrected" while writing.
 *
 * Gemma reads Dutch names like `Marleen` in an English prompt and tends to write the more common
 * English form (`Marlene`). The model is told to keep names verbatim, but that is only a request, so this
 * check runs on the reply: a capitalised answer word that never occurs in the sources and is one or two
 * letters away from a name that does is swapped for the source spelling.
 *
 * Guard rails against touching ordinary words:
 * - only words of [MIN_WORD_LENGTH]+ letters, one edit apart (two from [LONG_WORD_LENGTH] letters);
 * - the first letter must match, and inflections (one word a prefix of the other) are left alone;
 * - at least one side must look like a name: capitalised in the middle of a sentence;
 * - a tie between two different source names changes nothing.
 */
object NameSpellingGuard {

    const val MIN_WORD_LENGTH = 5
    const val LONG_WORD_LENGTH = 7

    private val wordRegex = Regex("""\p{L}+""")

    /** One word of a text, with whether it is capitalised mid-sentence (a sign it is a name). */
    private data class Word(val text: String, val range: IntRange, val midSentenceCapital: Boolean)

    private data class SourceTerm(val spelling: String, val looksLikeName: Boolean)

    /**
     * Returns [answer] with misspelt names replaced by the spelling found in [sources]
     * (the records' own text and the user's question; never model-written summaries).
     */
    fun restore(answer: String, sources: List<String?>): String {
        val vocabulary = buildVocabulary(sources.filterNotNull())
        if (vocabulary.isEmpty()) return answer

        val result = StringBuilder(answer)
        // Replace from the end so earlier ranges stay valid.
        for (word in words(answer).asReversed()) {
            val text = word.text
            if (text.length < MIN_WORD_LENGTH || !text[0].isUpperCase()) continue
            val lower = text.lowercase()
            if (lower in vocabulary) continue

            val match = closestName(lower, word.midSentenceCapital, vocabulary) ?: continue
            result.replace(word.range.first, word.range.last + 1, matchCase(match, text))
        }
        return result.toString()
    }

    private fun buildVocabulary(sources: List<String>): Map<String, SourceTerm> {
        val vocab = LinkedHashMap<String, SourceTerm>()
        for (source in sources) {
            for (word in words(source)) {
                val lower = word.text.lowercase()
                val existing = vocab[lower]
                val looksLikeName = word.midSentenceCapital || existing?.looksLikeName == true
                // Prefer a capitalised spelling of the term when the sources have one.
                val spelling = when {
                    word.text[0].isUpperCase() -> word.text
                    existing != null -> existing.spelling
                    else -> word.text
                }
                vocab[lower] = SourceTerm(spelling, looksLikeName)
            }
        }
        return vocab
    }

    private fun closestName(
        lower: String,
        answerLooksLikeName: Boolean,
        vocabulary: Map<String, SourceTerm>
    ): String? {
        val maxDistance = if (lower.length >= LONG_WORD_LENGTH) 2 else 1
        var best: SourceTerm? = null
        var bestDistance = Int.MAX_VALUE
        var tied = false
        for ((candidate, term) in vocabulary) {
            if (candidate.length < MIN_WORD_LENGTH) continue
            if (candidate[0] != lower[0]) continue
            if (!answerLooksLikeName && !term.looksLikeName) continue
            if (candidate.startsWith(lower) || lower.startsWith(candidate)) continue
            if (kotlin.math.abs(candidate.length - lower.length) > maxDistance) continue
            val distance = editDistance(lower, candidate, maxDistance)
            if (distance > maxDistance) continue
            when {
                distance < bestDistance -> {
                    best = term
                    bestDistance = distance
                    tied = false
                }
                distance == bestDistance -> tied = true
            }
        }
        return best?.takeUnless { tied }?.spelling
    }

    private fun words(text: String): List<Word> =
        wordRegex.findAll(text).map { m ->
            Word(
                text = m.value,
                range = m.range,
                midSentenceCapital = m.value[0].isUpperCase() && !m.value.isAllCaps() &&
                    !startsSentence(text, m.range.first)
            )
        }.toList()

    /** True when only whitespace, or a sentence end, precedes [index]. */
    private fun startsSentence(text: String, index: Int): Boolean {
        var i = index - 1
        while (i >= 0 && text[i].isWhitespace() && text[i] != '\n') i--
        return i < 0 || text[i] in SENTENCE_ENDS
    }

    private const val SENTENCE_ENDS = ".!?:;\n"

    private fun String.isAllCaps(): Boolean = length > 1 && all { !it.isLetter() || it.isUpperCase() }

    /** Writes [spelling] in the casing style of [original] (all caps stays all caps). */
    private fun matchCase(spelling: String, original: String): String = when {
        original.isAllCaps() -> spelling.uppercase()
        else -> spelling.replaceFirstChar { it.uppercaseChar() }
    }

    /** Optimal string alignment distance (Levenshtein plus adjacent swaps), stopping early past [limit]. */
    internal fun editDistance(a: String, b: String, limit: Int = Int.MAX_VALUE): Int {
        val rows = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) rows[i][0] = i
        for (j in 0..b.length) rows[0][j] = j
        for (i in 1..a.length) {
            var rowMin = Int.MAX_VALUE
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var d = minOf(rows[i - 1][j] + 1, rows[i][j - 1] + 1, rows[i - 1][j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    d = minOf(d, rows[i - 2][j - 2] + 1)
                }
                rows[i][j] = d
                rowMin = minOf(rowMin, d)
            }
            if (rowMin > limit) return rowMin
        }
        return rows[a.length][b.length]
    }
}
