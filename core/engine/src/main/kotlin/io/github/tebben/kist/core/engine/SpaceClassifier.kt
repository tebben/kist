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
 * custom Space reaches [minSimilarity].
 */
class EmbeddingSpaceClassifier(
    private val embeddingEngine: EmbeddingEngine,
    private val minSimilarity: Float = 0.18f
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

        var bestSpaceId = fallbackSpaceId
        var bestScore = minSimilarity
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
}
