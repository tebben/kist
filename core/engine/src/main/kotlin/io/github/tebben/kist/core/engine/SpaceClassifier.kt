package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.HybridRanker
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.Space

/**
 * Classifies a captured memory into one of the user's dynamic [Space]s without hardcoded keywords.
 */
interface SpaceClassifier {
    suspend fun classifySpaceId(
        text: String,
        mediaType: MediaType?,
        availableSpaces: List<Space>,
        fallbackSpaceId: Long
    ): Long
}

/** Always routes unclassified captures to [fallbackSpaceId] (Inbox). */
class InboxDefaultSpaceClassifier : SpaceClassifier {
    override suspend fun classifySpaceId(
        text: String,
        mediaType: MediaType?,
        availableSpaces: List<Space>,
        fallbackSpaceId: Long
    ): Long = fallbackSpaceId
}

/**
 * Routes captures dynamically against user-created Space names + descriptions using
 * vector cosine similarity from [embeddingEngine]. Falls back to [fallbackSpaceId] when no
 * custom Space reaches [minSimilarity] (defaults to model-calibrated thresholds: `0,65` for
 * EmbeddingGemma 2 whose cosine floor sits higher, `0,18` for the keyword-hash fallback).
 */
class EmbeddingSpaceClassifier(
    private val embeddingEngine: EmbeddingEngine,
    private val minSimilarity: Float? = null
) : SpaceClassifier {

    override suspend fun classifySpaceId(
        text: String,
        mediaType: MediaType?,
        availableSpaces: List<Space>,
        fallbackSpaceId: Long
    ): Long {
        val candidates = availableSpaces.filter { it.id != fallbackSpaceId && it.code != "INBOX" }
        if (candidates.isEmpty() || text.isBlank()) return fallbackSpaceId

        val kindContext = when (mediaType) {
            MediaType.RECEIPT -> "$text receipt"
            MediaType.TICKET -> "$text ticket"
            MediaType.RECIPE -> "$text recipe cooking food"
            else -> text
        }
        val memoryVec = embeddingEngine.embedDocument(kindContext)
        val threshold = minSimilarity ?: defaultThresholdFor(embeddingEngine.modelId)

        var bestSpaceId = fallbackSpaceId
        var bestScore = threshold
        for (space in candidates) {
            val spacePrompt = "${space.name} ${space.description}".trim()
            if (spacePrompt.isEmpty()) continue
            val spaceVec = embeddingEngine.embedDocument(spacePrompt)
            val score = HybridRanker.cosineSimilarity(memoryVec, spaceVec)
            if (score > bestScore) {
                bestScore = score
                bestSpaceId = space.id
            }
        }
        return bestSpaceId
    }

    companion object {
        const val FALLBACK_MIN_SIMILARITY = 0.18f
        const val EMBEDDING_GEMMA_2_MIN_SIMILARITY = 0.65f

        internal fun defaultThresholdFor(modelId: String): Float =
            if (modelId == ModelCatalog.EMBEDDING_GEMMA_2_ID) {
                EMBEDDING_GEMMA_2_MIN_SIMILARITY
            } else {
                FALLBACK_MIN_SIMILARITY
            }
    }
}
