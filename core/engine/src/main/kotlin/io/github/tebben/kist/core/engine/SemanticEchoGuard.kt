package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.HybridRanker
import kotlin.coroutines.cancellation.CancellationException

/**
 * Meaning-based echo check: drops an AI summary that only restates the user's note, also when the model
 * translated it (note "Verjaardag van Marleen bij oma", summary "Marleen's birthday at grandma's").
 * [LlmEnrichmentParser.restatesNote] catches same-language word echoes; this catches the rest by comparing
 * EmbeddingGemma vectors of the summary and the note.
 *
 * [embed] must return a vector from a *semantic* model, or `null` when only the keyword-hash fallback is
 * available: hash vectors measure word overlap, not meaning, and would miss translations or flag paraphrases.
 */
class SemanticEchoGuard(
    private val embed: suspend (String) -> FloatArray?,
    private val threshold: Float = THRESHOLD
) {

    /** True when [summary] says nothing beyond [note] in meaning. */
    suspend fun restates(summary: String, note: String?): Boolean {
        val source = note?.trim().orEmpty()
        if (summary.isBlank() || source.isEmpty()) return false
        // A summary that brings a number the note lacks (amount, date, code) adds a fact; keep it.
        if (addsNumbers(summary, source)) return false
        // Never let the check cost the summary: any embedding failure keeps it.
        val summaryVector = safeEmbed(summary) ?: return false
        val noteVector = safeEmbed(source) ?: return false
        if (summaryVector.size != noteVector.size) return false
        return HybridRanker.cosineSimilarity(summaryVector, noteVector) >= threshold
    }

    private suspend fun safeEmbed(text: String): FloatArray? =
        try {
            embed(text)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    companion object {
        /**
         * Cosine similarity at or above which the summary counts as a restatement. Kept high on purpose:
         * a wrongly dropped summary loses information, a kept echo only costs a line. Direct translations
         * of one short sentence usually score above this with EmbeddingGemma; a summary that adds the
         * attachment's content scores lower. Tune here after checking real pairs on the phone.
         */
        const val THRESHOLD = 0.88f

        private val number = Regex("""\d+(?:[.,]\d+)*""")

        internal fun addsNumbers(summary: String, note: String): Boolean {
            val noteNumbers = number.findAll(note).map { normalize(it.value) }.toSet()
            return number.findAll(summary).any { normalize(it.value) !in noteNumbers }
        }

        private fun normalize(value: String): String = value.replace(',', '.').trimEnd('.')
    }
}
