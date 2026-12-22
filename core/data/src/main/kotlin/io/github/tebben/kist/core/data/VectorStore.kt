package io.github.tebben.kist.core.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import io.github.tebben.kist.core.engine.EmbeddingEngine
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.FlatInt8VectorSet
import io.github.tebben.kist.core.model.RankedHit
import io.github.tebben.kist.core.model.VectorCoverage
import io.github.tebben.kist.core.model.VectorKind

/**
 * Search vectors per model (ADR 0016) in compact int8 BLOBs (ADR 0020), plus the in-memory caches that keep search
 * from decoding them on every query. [changeStamp] is the repository's write counter: a cache filled at one stamp is
 * reused until any write moves it on. Callers handle threading and transactions.
 */
internal class VectorStore(
    private val dbHelper: KistDatabaseHelper,
    private val embeddingEngine: EmbeddingEngine,
    private val changeStamp: () -> Long
) {

    /**
     * Recent query embeddings by "model|query". Every committed write refreshes an open Vault search (and its map),
     * which re-embedded the same words through EmbeddingGemma 2 on the CPU each time while photos were processing.
     */
    private val queryVectorCache = object : LinkedHashMap<String, FloatArray>(QUERY_VECTOR_CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray>?): Boolean =
            size > QUERY_VECTOR_CACHE_SIZE
    }

    /** [fileId] is the photo an [VectorKind.IMAGE] vector is of; a memory has one text vector, under [NO_FILE]. */
    fun write(db: SQLiteDatabase, memoryId: Long, modelId: String, kind: VectorKind, vector: FloatArray, fileId: Long = NO_FILE) {
        db.replaceOrThrow(KistDatabaseHelper.VECTOR_TABLE, null, ContentValues().apply {
            put("memory_id", memoryId)
            put("model_id", modelId)
            put("kind", kind.name)
            put("file_id", fileId)
            put("dimensions", vector.size)
            put("vector_blob", VectorCodec.toBytes(vector))
        })
        // The stand-in answered for the real model: its older vector is of words that may have changed, so without it
        // the memory counts as missing one and is embedded again.
        val expected = embeddingEngine.indexModelId
        if (kind == VectorKind.TEXT && modelId != expected) {
            db.delete(KistDatabaseHelper.VECTOR_TABLE, "memory_id = ? AND model_id = ? AND kind = ?", arrayOf(memoryId.toString(), expected, kind.name))
        }
    }

    /**
     * Whether [memoryId] has a usable vector from [modelId], [dimensions] wide. A row of another width does not count:
     * earlier versions could store the stand-in's vector under the real model's name. An empty one does: it marks an
     * image nothing can be made of.
     */
    fun has(memoryId: Long, modelId: String, dimensions: Int, kind: VectorKind, fileId: Long = NO_FILE): Boolean =
        dbHelper.readableDatabase.rawQuery(
            "SELECT 1 FROM ${KistDatabaseHelper.VECTOR_TABLE} WHERE memory_id = ? AND model_id = ? AND kind = ? AND file_id = ? AND dimensions IN (0, $dimensions)",
            arrayOf(memoryId.toString(), modelId, kind.name, fileId.toString())
        ).use { it.moveToFirst() }

    /** The stored vector, or `null` when [memoryId] has none from [modelId]. */
    fun read(memoryId: Long, modelId: String, kind: VectorKind): FloatArray? =
        dbHelper.readableDatabase.rawQuery(
            "SELECT dimensions, vector_blob FROM ${KistDatabaseHelper.VECTOR_TABLE} WHERE memory_id = ? AND model_id = ? AND kind = ?",
            arrayOf(memoryId.toString(), modelId, kind.name)
        ).use { c -> if (c.moveToFirst()) VectorCodec.fromBytes(c.getBlob(1), c.getInt(0)).takeIf { it.isNotEmpty() } else null }

    /** Memories that still need a vector from the active model: text for all, image for photos when it reads images. */
    fun staleIds(modelId: String, dimensions: Int, withImages: Boolean): List<Long> {
        val sql = buildString {
            append("SELECT r.id FROM raw_memories r JOIN derived_enrichments d ON d.memory_id = r.id ")
            append("WHERE d.status != ? AND (NOT EXISTS (SELECT 1 FROM ${KistDatabaseHelper.VECTOR_TABLE} v ")
            append("WHERE v.memory_id = r.id AND v.model_id = ? AND v.kind = 'TEXT' AND v.dimensions IN (0, $dimensions))")
            if (withImages) {
                append(" OR EXISTS (SELECT 1 FROM memory_files f WHERE f.memory_id = r.id AND f.kind = 'IMAGE' AND NOT EXISTS (")
                append("SELECT 1 FROM ${KistDatabaseHelper.VECTOR_TABLE} v WHERE v.memory_id = r.id AND v.model_id = ? ")
                append("AND v.kind = 'IMAGE' AND v.file_id = f.id AND v.dimensions IN (0, $dimensions)))")
            }
            append(") ORDER BY r.id DESC")
        }
        val args = if (withImages) {
            arrayOf(EnrichmentStatus.PENDING.name, modelId, modelId)
        } else {
            arrayOf(EnrichmentStatus.PENDING.name, modelId)
        }
        return dbHelper.readableDatabase.rawQuery(sql, args).use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0)) }
        }
    }

    /** How many memories have text and image vectors from [modelId]. */
    fun coverage(modelId: String): VectorCoverage =
        dbHelper.readableDatabase.rawQuery(
            """
            SELECT SUM(kind = 'TEXT'), COUNT(DISTINCT CASE WHEN kind = 'IMAGE' THEN memory_id END) FROM ${KistDatabaseHelper.VECTOR_TABLE} WHERE model_id = ? AND dimensions > 0
            """.trimIndent(),
            arrayOf(modelId)
        ).use { c -> if (c.moveToFirst()) VectorCoverage(c.getInt(0), c.getInt(1)) else VectorCoverage(0, 0) }

    /**
     * Cosine of [queryVector] against every [kind] vector of [modelId], best first. The caller makes sure
     * [queryVector] comes from the same model; vectors of another width score 0 and drop out. A memory with several
     * photos counts once, with its best one.
     */
    fun score(
        modelId: String,
        kind: VectorKind,
        queryVector: FloatArray,
        spaceId: Long?,
        limit: Int
    ): List<RankedHit> {
        if (limit <= 0 || queryVector.isEmpty()) return emptyList()
        val vectors = cachedVectors(modelId, kind)
        val bucket = vectors.forDimensions(queryVector.size) ?: return emptyList()
        val memoryOf = vectors.memoryOf
        val inSpace = spaceId?.let(::memoryIdsInSpace)?.let { ids -> if (kind == VectorKind.IMAGE) memoryOf.filterValues { it in ids }.keys else ids }
        // Extra photos of one memory could otherwise fill the places of others.
        val extraPhotos = vectors.extraPhotos(queryVector.size)
        val hits = bucket.scoreTopK(
            queryVector = queryVector,
            minSimilarity = MIN_VECTOR_SIMILARITY,
            limit = (limit.toLong() + extraPhotos).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            allowedIds = inSpace
        )
        if (kind != VectorKind.IMAGE) return hits
        return hits.mapNotNull { hit -> memoryOf[hit.memoryId]?.let { RankedHit(it, hit.score, fileId = hit.memoryId) } }
            .distinctBy { it.memoryId }
            .take(limit)
    }

    /**
     * The query vector for [query], reused while the same model is warm. A cold model reports the fallback id, so
     * the first call after an eviction embeds again and the result is stored under the model that made it.
     */
    suspend fun embedQueryCached(query: String): FloatArray {
        synchronized(queryVectorCache) { queryVectorCache["${embeddingEngine.modelId}|$query"] }?.let { return it }
        val vector = embeddingEngine.embedQueryTagged(query)
        synchronized(queryVectorCache) { queryVectorCache["${vector.modelId}|$query"] = vector.values }
        return vector.values
    }

    /** Drops the in-memory caches; called when Android reports memory pressure. */
    fun trimCaches() {
        synchronized(vectorCache) { vectorCache.clear() }
        synchronized(queryVectorCache) { queryVectorCache.clear() }
    }

    /**
     * Every [kind] vector of [modelId], kept in flat contiguous int8 arrays (ADR 0020) until the next write
     * ([changeStamp] moved on). Grouped by dimension so stray widths never mix and drop out cleanly.
     */
    private class VectorSet(
        val stamp: Long,
        private val buckets: List<FlatInt8VectorSet>,
        /** Image vectors go by the id of their photo; this is the memory each photo is in. Empty for text. */
        val memoryOf: Map<Long, Long>
    ) {
        fun forDimensions(dimensions: Int): FlatInt8VectorSet? =
            buckets.firstOrNull { it.dimensions == dimensions }

        private val extras = buckets.associate { it.dimensions to if (memoryOf.isEmpty()) 0 else it.count - it.ids.mapTo(HashSet()) { id -> memoryOf[id] }.size }

        /** How many vectors are second and later photos of a memory that already has one. */
        fun extraPhotos(dimensions: Int): Int = extras[dimensions] ?: 0
    }

    private val vectorCache = HashMap<String, VectorSet>()

    /**
     * Search used to read and decode every vector BLOB on each query, twice with photo search and again for
     * the map. The compact int8 set is now loaded once directly into flat contiguous memory (~780 B per
     * 768-dim vector, ~4× smaller than `Array<FloatArray>`) and reused until any write bumps the stamp;
     * the stamp is read before the query, so a write that lands mid-read only causes one extra reload.
     */
    private fun cachedVectors(modelId: String, kind: VectorKind): VectorSet {
        val key = "$modelId|${kind.name}"
        val stamp = changeStamp()
        synchronized(vectorCache) { vectorCache[key] }?.let { if (it.stamp == stamp) return it }
        val memoryOf = HashMap<Long, Long>()
        val builders = LinkedHashMap<Int, FlatInt8VectorSet.Builder>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT memory_id, dimensions, vector_blob, file_id FROM ${KistDatabaseHelper.VECTOR_TABLE} WHERE model_id = ? AND kind = ?",
            arrayOf(modelId, kind.name)
        ).use { c ->
            val expectedCount = c.count.coerceAtLeast(0)
            while (c.moveToNext()) {
                val id = c.getLong(if (kind == VectorKind.IMAGE) 3 else 0)
                val declaredDims = c.getInt(1).takeIf { it > 0 } ?: -1
                val blob = c.getBlob(2)
                val dims = VectorCodec.dimensionsOf(blob, declaredDims)
                if (dims <= 0) continue
                val builder = builders.getOrPut(dims) {
                    val initialCapacity = if (builders.isEmpty()) expectedCount.coerceAtLeast(16) else 16
                    FlatInt8VectorSet.Builder(dims, initialCapacity = initialCapacity)
                }
                if (kind == VectorKind.IMAGE) memoryOf[id] = c.getLong(0)
                builder.add(id) { dest, offset ->
                    VectorCodec.readQuantizedInto(blob, dims, dest, offset)
                }
            }
        }
        val set = VectorSet(stamp, builders.values.map { it.build() }, memoryOf)
        synchronized(vectorCache) { vectorCache[key] = set }
        return set
    }

    private fun memoryIdsInSpace(spaceId: Long): Set<Long> = dbHelper.readableDatabase.rawQuery(
        "SELECT memory_id FROM derived_enrichments WHERE space_id = ?",
        arrayOf(spaceId.toString())
    ).use { c -> buildSet { while (c.moveToNext()) add(c.getLong(0)) } }

    companion object {
        /** `file_id` of a vector that is about the whole memory. */
        const val NO_FILE = 0L

        private const val MIN_VECTOR_SIMILARITY = 0.05f
        private const val QUERY_VECTOR_CACHE_SIZE = 16
    }
}
