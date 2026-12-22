package io.github.tebben.kist.core.model

import kotlin.math.sqrt

/** Ranked retrieval candidate with fused or similarity score. */
data class RankedHit(
    val memoryId: Long,
    val score: Double,
    /** The photo that scored, for a hit on a photo's own vector. */
    val fileId: Long? = null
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
     *
     * [imageHits] (ADR 0016) are text-to-photo similarities from a multimodal embedder. They count as a third list
     * by rank only: their cosines run lower than text-to-text ones, so mixing them into [vectorHits] by score
     * would bury every photo.
     *
     * [nearbyIds] are memories closest first to a place the query named ("near Den Haag"). They add a fourth list,
     * scaled by [nearbyWeight]: a boost for memories that also match on words or meaning, never a filter.
     *
     * [periodIds] are memories from the day or period the query named ("5 december"), most relevant first: a fifth
     * list, scaled by [periodWeight], and a boost like the nearby one.
     */
    fun fuseReciprocalRank(
        ftsIds: List<Long>,
        vectorHits: List<RankedHit>,
        k: Int = 60,
        imageHits: List<RankedHit> = emptyList(),
        nearbyIds: List<Long> = emptyList(),
        nearbyWeight: Double = 1.0,
        periodIds: List<Long> = emptyList(),
        periodWeight: Double = 1.0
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

        imageHits
            .sortedByDescending { it.score }
            .forEachIndexed { index, hit ->
                val contribution = 1.0 / (k + index + 1)
                scores[hit.memoryId] = (scores[hit.memoryId] ?: 0.0) + contribution
            }

        nearbyIds.forEachIndexed { index, id ->
            val contribution = nearbyWeight / (k + index + 1)
            scores[id] = (scores[id] ?: 0.0) + contribution
        }

        periodIds.forEachIndexed { index, id ->
            val contribution = periodWeight / (k + index + 1)
            scores[id] = (scores[id] ?: 0.0) + contribution
        }

        return scores.entries
            .map { (id, score) -> RankedHit(memoryId = id, score = score) }
            .sortedWith(compareByDescending<RankedHit> { it.score }.thenBy { it.memoryId })
    }
}

/** What a stored vector was made from (ADR 0016): the memory's text, or its image pixels. */
enum class VectorKind { TEXT, IMAGE }

/** Memories with a text vector, and photos with an image vector, from one embedding model. */
data class VectorCoverage(val textVectors: Int, val imageVectors: Int)

/**
 * Picks the photo hits worth fusing (ADR 0016). Every image has *some* similarity to any query, so the top of the
 * list is only kept when it is above [minScore], and the rest only while they stay within [margin] of the best:
 * a query that matches one photo well does not drag in every photo that is vaguely close.
 *
 * Calibrated on Pixel hardware with EmbeddingGemma 2 (`task: search result | query: `): unrelated queries top out
 * around ~0,61, wrong photos average ~0,60, and true photo matches average ~0,76.
 */
object PhotoHitFilter {
    const val MIN_SCORE = 0.66
    const val MARGIN = 0.06
    const val MAX_HITS = 8

    fun keep(
        hits: List<RankedHit>,
        minScore: Double = MIN_SCORE,
        margin: Double = MARGIN,
        maxHits: Int = MAX_HITS
    ): List<RankedHit> {
        val sorted = hits.sortedByDescending { it.score }
        val best = sorted.firstOrNull()?.score ?: return emptyList()
        if (best < minScore) return emptyList()
        return sorted.takeWhile { it.score >= minScore && it.score >= best - margin }.take(maxHits)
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
        "am", "been", "being", "could", "should", "would", "me", "him", "them", "they", "their", "there", "these", "those", "then",
        "than", "if", "so", "much", "many", "about", "into", "any",
        // Common Dutch function words. Not here: words that are also
        // a name ("Ben") or an English content word ("door", "want").
        "de", "het", "een", "en", "van", "op", "wat", "wie", "waar", "wanneer", "mijn", "ons", "onze",
        "ik", "je", "jij", "jou", "jouw", "jullie", "wij", "ze", "zij", "hij", "hem", "haar", "hun", "mij", "er",
        "heb", "hebt", "hebben", "heeft", "hadden", "bent", "zijn", "waren", "word", "wordt", "worden", "werd", "werden",
        "kan", "kun", "kunt", "kunnen", "moet", "moest", "moeten", "ga", "gaat", "gaan", "ging", "gingen", "doen", "gedaan",
        "met", "voor", "naar", "bij", "aan", "uit", "om", "over", "tot", "te", "niet", "geen", "ook", "nog", "al", "maar", "dan",
        "dat", "dit", "die", "deze", "als", "toen", "of", "iets", "allemaal",
        "hoe", "hoeveel", "welk", "welke", "waarom"
    )

    fun contentTerms(text: String, minLength: Int = 2): List<String> =
        text.lowercase()
            .split(splitRegex)
            .filter { it.length >= minLength && it !in stopWords }
}
