package io.github.tebben.kist.core.engine

import kotlin.math.sqrt

/** Matryoshka Representation Learning (MRL) truncation and L2 re-normalization helpers. */
object EmbeddingGemmaPostProcessor {
    const val DEFAULT_DIM = 768

    /**
     * Slices [fullVector] to [targetDim] Matryoshka dimensions and re-normalizes to unit L2 length
     * so cosine similarity matches truncated representation geometry.
     */
    fun truncateAndNormalize(
        fullVector: FloatArray,
        targetDim: Int = DEFAULT_DIM
    ): FloatArray {
        require(targetDim > 0) { "targetDim must be positive" }
        val out = FloatArray(targetDim)
        val copyLen = minOf(targetDim, fullVector.size)
        var normSq = 0.0
        for (i in 0 until copyLen) {
            val v = fullVector[i]
            out[i] = v
            normSq += (v * v).toDouble()
        }
        val norm = sqrt(normSq)
        if (norm > 1e-12) {
            val inv = (1.0 / norm).toFloat()
            for (i in 0 until copyLen) {
                out[i] *= inv
            }
        }
        return out
    }
}

/**
 * Task prompts for EmbeddingGemma 2 (ADR 0016): trim the text, then prepend the task prefix.
 * `task: search result | query: ` follows Google's LiteRT-LM embedding guide and empirically widens
 * photo-vs-noise margin on-device while matching text retrieval accuracy. Images get no prompt;
 * the vision encoder places them directly in the same 768-dim space.
 */
object EmbeddingGemma2Prompts {
    const val QUERY_PREFIX = "task: search result | query: "
    const val DOCUMENT_PREFIX = "task: search result | text: "

    fun formatQuery(query: String): String = "$QUERY_PREFIX${query.trim()}"

    fun formatDocument(text: String): String = "$DOCUMENT_PREFIX${text.trim()}"

    /**
     * Keeps a document inside the model's input window without a tokenizer at hand. Cuts at a line or word break
     * near [maxChars] so the last word is never half a token. [EmbeddingDocument] puts short, high-signal parts
     * first, so what is cut is the tail of long OCR or PDF text.
     */
    fun clip(text: String, maxChars: Int): String {
        if (text.length <= maxChars) return text
        val window = text.substring(0, maxChars)
        val cut = maxOf(window.lastIndexOf('\n'), window.lastIndexOf(' '))
        return (if (cut > maxChars / 2) window.substring(0, cut) else window).trimEnd()
    }
}
