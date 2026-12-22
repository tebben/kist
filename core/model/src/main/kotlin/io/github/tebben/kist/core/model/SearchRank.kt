package io.github.tebben.kist.core.model

/**
 * Where a memory landed in a Vault search and why.
 *
 * @property position 1-based rank after Reciprocal Rank Fusion.
 * @property relevance fused RRF score scaled to `[0, 1]`, where `1.0` means first in both the
 *   keyword (FTS) and meaning (vector) lists; a hit found by only one of them tops out at `0.5`.
 * @property keywordMatch the memory matched the query words in the FTS index.
 * @property semanticScore cosine similarity from the vector index, or `null` when it was not a vector hit.
 * @property photoScore query-to-image similarity when the photo itself matched (ADR 0016), else `null`.
 * @property distanceMeters distance to the place the query named ("near Gent") when that boosted the hit, else `null`.
 * @property fileId the photo or file the query is about, when the memory has several and one stands out.
 */
data class SearchRank(
    val position: Int,
    val relevance: Double,
    val keywordMatch: Boolean,
    val semanticScore: Double?,
    val photoScore: Double? = null,
    val distanceMeters: Double? = null,
    val fileId: Long? = null
)

object SearchRanking {

    /**
     * Fuses [ftsIds] and [vectorHits] like [HybridRanker.fuseReciprocalRank] and annotates each hit
     * with its rank, normalised relevance, and which index found it. Order matches the fused order.
     * Duplicate ids (e.g. a memory indexed twice in FTS) count once, at their best position, so a
     * single memory can never collect more than one contribution per index.
     */
    fun rank(
        ftsIds: List<Long>,
        vectorHits: List<RankedHit>,
        k: Int = 60,
        /** Photo matches from a multimodal embedder; a third fused list, see [HybridRanker.fuseReciprocalRank]. */
        imageHits: List<RankedHit> = emptyList(),
        /** Memories closest first to a place named in the query, with their distance in metres. */
        nearby: List<Pair<Long, Double>> = emptyList(),
        nearbyWeight: Double = 1.0
    ): List<Pair<Long, SearchRank>> {
        val uniqueFts = ftsIds.distinct()
        val uniqueVectors = vectorHits
            .groupBy { it.memoryId }
            .map { (_, hits) -> hits.maxBy { it.score } }
        val uniqueImages = imageHits
            .groupBy { it.memoryId }
            .map { (_, hits) -> hits.maxBy { it.score } }
        val uniqueNearby = nearby.distinctBy { it.first }
        val fused = HybridRanker.fuseReciprocalRank(
            uniqueFts, uniqueVectors, k, uniqueImages,
            nearbyIds = uniqueNearby.map { it.first },
            nearbyWeight = nearbyWeight
        )
        val distanceById = uniqueNearby.toMap()
        val ftsSet = uniqueFts.toHashSet()
        val cosineById = uniqueVectors.associate { it.memoryId to it.score }
        val photoById = uniqueImages.associateBy { it.memoryId }
        val bestPossible = 2.0 / (k + 1)
        return fused.mapIndexed { index, hit ->
            hit.memoryId to SearchRank(
                position = index + 1,
                relevance = (hit.score / bestPossible).coerceIn(0.0, 1.0),
                keywordMatch = hit.memoryId in ftsSet,
                semanticScore = cosineById[hit.memoryId],
                photoScore = photoById[hit.memoryId]?.score,
                distanceMeters = distanceById[hit.memoryId],
                fileId = photoById[hit.memoryId]?.fileId
            )
        }
    }
}

/**
 * Records shown in the Vault plus the search rank of each hit.
 *
 * @property ranks empty when there is no query (newest first).
 * @property rankedByRelevance `true` when [records] are in fused relevance order, so rank numbers read top-down.
 */
data class VaultSearchResult(
    val records: List<MemoryRecord>,
    val ranks: Map<Long, SearchRank> = emptyMap(),
    val rankedByRelevance: Boolean = false
)

/** Which index Vault search uses: both fused (default), keywords only (FTS), or meaning only (vectors). */
enum class SearchMode(val label: String) {
    MIX("MIX"),
    WORDS("FTS"),
    MEANING("VEC");

    fun next(): SearchMode = entries[(ordinal + 1) % entries.size]
}
