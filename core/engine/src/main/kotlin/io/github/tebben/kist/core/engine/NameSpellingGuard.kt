package io.github.tebben.kist.core.engine

import java.text.Normalizer

/**
 * Puts back the source spelling of names that a small on-device model "corrected" while writing.
 *
 * Gemma reads Dutch names like `Marieke` in an English prompt and tends to write the more common
 * English form (`Marike`). The model is told to keep names verbatim, but that is only a request, so this
 * check runs on the reply: a capitalised answer word that never occurs in the sources and is one or two
 * letters away from a name that does is swapped for the source spelling.
 *
 * Guard rails against touching ordinary words:
 * - only words of [MIN_WORD_LENGTH]+ letters, one edit apart (two from [LONG_WORD_LENGTH] letters);
 * - the first letter must match, and inflections (one word a prefix of the other) are left alone;
 * - at least one side must look like a name: capitalised in the middle of a sentence;
 * - words under [LONG_WORD_LENGTH] letters only get a missing, extra or swapped letter fixed, never a different one:
 *   `Marike` is a slip for `Marieke`, but `Marie` and `Maria` are two people;
 * - months, weekdays and place names in another language (`January`, `Berlin`) are correct words, not slips;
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

        val aligned = alignAccents(answer, sources, onlyCapitalised = true)
        val result = StringBuilder(aligned)
        // Replace from the end so earlier ranges stay valid.
        for (word in words(aligned).asReversed()) {
            val text = word.text
            if (text.length < MIN_WORD_LENGTH || !text[0].isUpperCase()) continue
            val lower = text.lowercase()
            if (lower in vocabulary || lower in CALENDAR_WORDS) continue

            val match = closestName(lower, word.midSentenceCapital, vocabulary) ?: continue
            result.replace(word.range.first, word.range.last + 1, matchCase(match, text))
        }
        return result.toString()
    }

    /**
     * Writes words of [text] that differ from a name in [sources] only by accents or case (`Volker`, `volker` for
     * `Völker`) the way the sources spell it. A small model reading "Volker" in the question does not link it to
     * "Völker" in the records (search does: FTS folds diacritics), so Ask aligns the question before prompting.
     *
     * Only names count: source words with an accent, capitalised mid-sentence, of [MIN_ACCENT_WORD_LENGTH]+
     * letters, with a single spelling. That keeps Dutch "één"/"een" and sentence-initial words alone.
     * With [onlyCapitalised], lowercase words of [text] are left alone too (used on model answers).
     */
    fun alignAccents(text: String, sources: List<String?>, onlyCapitalised: Boolean = false): String {
        val spellings = HashMap<String, MutableSet<String>>()
        for (source in sources.filterNotNull()) {
            for (word in words(source)) {
                if (!word.midSentenceCapital || word.text.length < MIN_ACCENT_WORD_LENGTH) continue
                val folded = fold(word.text)
                if (folded == word.text.lowercase()) continue
                spellings.getOrPut(folded) { linkedSetOf() } += word.text
            }
        }
        if (spellings.isEmpty()) return text

        val result = StringBuilder(text)
        for (word in words(text).asReversed()) {
            if (onlyCapitalised && !word.text[0].isUpperCase()) continue
            val spelling = spellings[fold(word.text)]?.singleOrNull() ?: continue
            if (spelling == word.text || spelling.equals(word.text, ignoreCase = true) && word.text.isAllCaps()) continue
            result.replace(word.range.first, word.range.last + 1, if (word.text.isAllCaps()) spelling.uppercase() else spelling)
        }
        return result.toString()
    }

    /** Lowercase without diacritics: `Völker` -> `volker`, `Één` -> `een`. */
    fun fold(word: String): String =
        Normalizer.normalize(word, Normalizer.Form.NFD).replace(COMBINING_MARKS, "").lowercase()

    private val COMBINING_MARKS = Regex("""\p{Mn}+""")

    const val MIN_ACCENT_WORD_LENGTH = 3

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
            if (NearbyPlaceSearch.isSamePlace(lower, candidate)) continue
            val distance = editDistance(lower, candidate, maxDistance)
            if (distance > maxDistance) continue
            if (lower.length < LONG_WORD_LENGTH && isOtherLetter(lower, candidate)) continue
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

    /** True when the words have the same letters apart from one that differs (`marie` / `maria`), not a swap. */
    private fun isOtherLetter(a: String, b: String): Boolean =
        a.length == b.length && a.indices.count { a[it] != b[it] } == 1

    private val CALENDAR_WORDS: Set<String> = ReceiptFactExtractor.monthMap.keys + EventResolver.weekdayNames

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
