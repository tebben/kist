package io.github.tebben.kist.core.engine

import kotlin.math.sqrt

/** Task-specific prompt prefixes required by EmbeddingGemma 300M retrieval training. */
object EmbeddingGemmaPrompts {
    const val QUERY_PREFIX = "task: search result | query: "
    const val DOCUMENT_PREFIX = "title: none | text: "

    fun formatQuery(query: String): String = "$QUERY_PREFIX${query.trim()}"

    fun formatDocument(text: String, title: String? = null): String {
        val cleanTitle = title?.trim()
        val cleanText = text.trim()
        return if (!cleanTitle.isNullOrEmpty()) {
            "title: $cleanTitle | text: $cleanText"
        } else {
            "$DOCUMENT_PREFIX$cleanText"
        }
    }
}

/** Matryoshka Representation Learning (MRL) truncation, L2 re-normalization, and pooling helpers. */
object EmbeddingGemmaPostProcessor {
    const val MATRYOSHKA_DIM = 256

    /**
     * Slices [fullVector] to [targetDim] Matryoshka dimensions and re-normalizes to unit L2 length
     * so cosine similarity matches truncated representation geometry.
     */
    fun truncateAndNormalize(
        fullVector: FloatArray,
        targetDim: Int = MATRYOSHKA_DIM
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

    /** Fallback mean-pooling across active tokens (`attentionMask[i] != 0L`). */
    fun meanPool(
        tokenEmbeddings: Array<FloatArray>,
        attentionMask: LongArray
    ): FloatArray {
        val hiddenDim = tokenEmbeddings.firstOrNull()?.size ?: return FloatArray(0)
        val sum = DoubleArray(hiddenDim)
        var activeCount = 0
        val limit = minOf(tokenEmbeddings.size, attentionMask.size)
        for (i in 0 until limit) {
            if (attentionMask[i] == 0L) continue
            val row = tokenEmbeddings[i]
            if (row.size < hiddenDim) continue
            for (d in 0 until hiddenDim) {
                sum[d] += row[d].toDouble()
            }
            activeCount++
        }
        if (activeCount == 0) return FloatArray(hiddenDim)
        val denom = activeCount.toDouble()
        return FloatArray(hiddenDim) { d -> (sum[d] / denom).toFloat() }
    }
}

/**
 * Task prompts for EmbeddingGemma 2 (ADR 0016), from Google's LiteRT-LM embedding guide: trim the text, then
 * prepend the task. They differ from version 1, so the two models' prompts must never be mixed. Images get no
 * prompt; the vision encoder places them in the same space as these texts.
 */
object EmbeddingGemma2Prompts {
    const val QUERY_PREFIX = "task: search query | text: "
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
