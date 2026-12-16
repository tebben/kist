package io.github.tebben.kist.ui.engine

import io.github.tebben.kist.core.data.KistRepository
import io.github.tebben.kist.core.engine.EmbeddingEngine
import io.github.tebben.kist.core.engine.ModelCatalog
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.PhotoHitFilter
import io.github.tebben.kist.core.model.RankedHit
import io.github.tebben.kist.core.model.VectorCoverage
import io.github.tebben.kist.core.model.VectorKind

/** One memory in a compare column. [kept] is false for a photo hit [PhotoHitFilter] would drop from search. */
data class CompareHit(
    val memoryId: Long,
    val title: String,
    val score: Double,
    val kept: Boolean = true
)

/** What one embedding model finds for the query, from its own stored vectors only. */
data class CompareColumn(
    val modelId: String,
    val displayName: String,
    val coverage: VectorCoverage,
    val textHits: List<CompareHit>,
    val photoHits: List<CompareHit>,
    val queryMs: Long,
    /** Why this column is empty: not installed, failed to load, or no vectors yet. */
    val note: String? = null
)

/**
 * Kist Dev search compare (ADR 0016): embeds one query with every installed embedding model and ranks each model's
 * own stored vectors, without changing the selected model. Shows only the meaning side; word search (FTS) is the
 * same for both. Raw scores are shown on purpose, so the photo threshold can be tuned on real photos.
 */
class SearchCompare(
    private val repository: KistRepository,
    private val engines: Map<String, EmbeddingEngine>,
    private val withSideLoaded: suspend (String, suspend () -> FloatArray) -> FloatArray?
) {

    suspend fun run(query: String, topK: Int = TOP_K): List<CompareColumn> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        return engines.map { (modelId, engine) -> column(modelId, engine, trimmed, topK) }
    }

    private suspend fun column(modelId: String, engine: EmbeddingEngine, query: String, topK: Int): CompareColumn {
        val name = ModelCatalog.findById(modelId)?.displayName ?: modelId
        val coverage = repository.vectorCoverage(modelId)
        val startMs = System.currentTimeMillis()
        val queryVector = runCatching { withSideLoaded(modelId) { engine.embedQuery(query) } }.getOrNull()
        val queryMs = System.currentTimeMillis() - startMs
        if (queryVector == null) {
            return CompareColumn(modelId, name, coverage, emptyList(), emptyList(), queryMs, note = "NOT INSTALLED OR FAILED TO LOAD")
        }
        val text = repository.scoreVectors(modelId, VectorKind.TEXT, queryVector, spaceId = null, limit = topK)
        val photos = if (engine.supportsImages) {
            repository.scoreVectors(modelId, VectorKind.IMAGE, queryVector, spaceId = null, limit = topK)
        } else {
            emptyList()
        }
        val kept = PhotoHitFilter.keep(photos).map { it.memoryId }.toSet()
        val records = repository.getRecordsByIds((text + photos).map { it.memoryId }.distinct())
            .associateBy { it.raw.id }
        fun toHits(hits: List<RankedHit>, photo: Boolean) = hits.mapNotNull { hit ->
            records[hit.memoryId]?.let { CompareHit(hit.memoryId, titleOf(it), hit.score, kept = !photo || hit.memoryId in kept) }
        }
        val note = if (coverage.textVectors == 0) "NO VECTORS YET · SELECT IT AND UPDATE SEARCH VECTORS" else null
        return CompareColumn(modelId, name, coverage, toHits(text, false), toHits(photos, true), queryMs, note)
    }

    private fun titleOf(record: MemoryRecord): String {
        val text = record.raw.text.takeUnless { CapturePlaceholders.isPlaceholder(it) }
            ?: record.derived.summary
            ?: record.raw.mediaName
            ?: record.raw.text
        return "${record.raw.code} · ${text.lineSequence().first().take(TITLE_CHARS)}"
    }

    companion object {
        const val TOP_K = 6
        private const val TITLE_CHARS = 56
    }
}
