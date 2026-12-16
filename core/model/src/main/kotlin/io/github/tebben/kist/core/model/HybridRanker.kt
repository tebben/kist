package io.github.tebben.kist.core.model

import kotlin.math.sqrt

/** Ranked retrieval candidate with fused or similarity score. */
data class RankedHit(
    val memoryId: Long,
    val score: Double
)

/**
 * Pure Kotlin vector similarity and Reciprocal Rank Fusion (RRF) utilities.
 * Deterministic and dependency-free for instant hybrid search over personal vaults.
 */
object HybridRanker {

    /**
     * Computes cosine similarity between [a] and [b] in `[-1f, 1f]`.
     * Returns `0f` if vectors are empty, mismatched in length, or zero-magnitude.
     */
    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || a.size != b.size) return 0f
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            val va = a[i].toDouble()
            val vb = b[i].toDouble()
            dot += va * vb
            normA += va * va
            normB += vb * vb
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom == 0.0) 0f else (dot / denom).toFloat()
    }

    /**
     * Fuses ordered lexical [ftsIds] and dense semantic [vectorHits] via
     * Reciprocal Rank Fusion (`1.0 / (k + rank)`), ordered descending by fused score.
     */
    fun fuseReciprocalRank(
        ftsIds: List<Long>,
        vectorHits: List<RankedHit>,
        k: Int = 60
    ): List<RankedHit> {
        require(k > 0) { "RRF constant k must be positive" }
        val scores = LinkedHashMap<Long, Double>()

        ftsIds.forEachIndexed { index, id ->
            val contribution = 1.0 / (k + index + 1)
            scores[id] = (scores[id] ?: 0.0) + contribution
        }

        vectorHits
            .sortedByDescending { it.score }
            .forEachIndexed { index, hit ->
                val contribution = 1.0 / (k + index + 1)
                scores[hit.memoryId] = (scores[hit.memoryId] ?: 0.0) + contribution
            }

        return scores.entries
            .map { (id, score) -> RankedHit(memoryId = id, score = score) }
            .sortedWith(compareByDescending<RankedHit> { it.score }.thenBy { it.memoryId })
    }
}

/** Shared stopword-filtered content tokenizer used by FTS4 query prep and local embeddings. */
object QueryTokenizer {
    private val splitRegex = Regex("""[^\p{L}\p{N}]+""")
    private val stopWords = setOf(
        "a", "an", "and", "are", "at", "be", "but", "by", "did", "do", "does",
        "for", "from", "had", "has", "have", "he", "her", "his", "how", "in",
        "is", "it", "its", "my", "not", "of", "on", "or", "our", "out", "she",
        "that", "the", "this", "to", "was", "we", "were", "what", "when", "where",
        "which", "who", "will", "with", "you", "your",
        // Common Dutch function words
        "de", "het", "een", "en", "van", "op", "wat", "wie", "waar", "wanneer", "mijn", "ons", "onze"
    )

    fun contentTerms(text: String, minLength: Int = 2): List<String> =
        text.lowercase()
            .split(splitRegex)
            .filter { it.length >= minLength && it !in stopWords }
}
