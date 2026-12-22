package io.github.tebben.kist.core.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import io.github.tebben.kist.core.engine.EmbeddingEngine
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.FlatInt8VectorSet
import io.github.tebben.kist.core.model.MemoryKind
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

    fun write(db: SQLiteDatabase, memoryId: Long, modelId: String, kind: VectorKind, vector: FloatArray) {
        db.replaceOrThrow(KistDatabaseHelper.VECTOR_TABLE, null, ContentValues().apply {
            put("memory_id", memoryId)
            put("model_id", modelId)
            put("kind", kind.name)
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
    fun has(memoryId: Long, modelId: String, dimensions: Int, kind: VectorKind): Boolean =
        dbHelper.readableDatabase.rawQuery(
            "SELECT 1 FROM ${KistDatabaseHelper.VECTOR_TABLE} WHERE memory_id = ? AND model_id = ? AND kind = ? AND dimensions IN (0, $dimensions)",
            arrayOf(memoryId.toString(), modelId, kind.name)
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
                append(" OR (r.kind IN ($IMAGE_KINDS_SQL) AND r.media_rel_path IS NOT NULL AND NOT EXISTS (")
                append("SELECT 1 FROM ${KistDatabaseHelper.VECTOR_TABLE} v ")
                append("WHERE v.memory_id = r.id AND v.model_id = ? AND v.kind = 'IMAGE' AND v.dimensions IN (0, $dimensions)))")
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
            SELECT SUM(kind = 'TEXT'), SUM(kind = 'IMAGE') FROM ${KistDatabaseHelper.VECTOR_TABLE} WHERE model_id = ? AND dimensions > 0
            """.trimIndent(),
            arrayOf(modelId)
        ).use { c -> if (c.moveToFirst()) VectorCoverage(c.getInt(0), c.getInt(1)) else VectorCoverage(0, 0) }

    /**
     * Cosine of [queryVector] against every [kind] vector of [modelId], best first. The caller makes sure
     * [queryVector] comes from the same model; vectors of another width score 0 and drop out.
     */
    fun score(
        modelId: String,
        kind: VectorKind,
        queryVector: FloatArray,
        spaceId: Long?,
        limit: Int
    ): List<RankedHit> {
        if (limit <= 0 || queryVector.isEmpty()) return emptyList()
        val bucket = cachedVectors(modelId, kind).forDimensions(queryVector.size) ?: return emptyList()
        val inSpace = spaceId?.let(::memoryIdsInSpace)
        return bucket.scoreTopK(
            queryVector = queryVector,
            minSimilarity = MIN_VECTOR_SIMILARITY,
            limit = limit,
            allowedIds = inSpace
        )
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
    private class VectorSet(val stamp: Long, private val buckets: List<FlatInt8VectorSet>) {
        fun forDimensions(dimensions: Int): FlatInt8VectorSet? =
            buckets.firstOrNull { it.dimensions == dimensions }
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
        val builders = LinkedHashMap<Int, FlatInt8VectorSet.Builder>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT memory_id, dimensions, vector_blob FROM ${KistDatabaseHelper.VECTOR_TABLE} WHERE model_id = ? AND kind = ?",
            arrayOf(modelId, kind.name)
        ).use { c ->
            val expectedCount = c.count.coerceAtLeast(0)
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val declaredDims = c.getInt(1).takeIf { it > 0 } ?: -1
                val blob = c.getBlob(2)
                val dims = VectorCodec.dimensionsOf(blob, declaredDims)
                if (dims <= 0) continue
                val builder = builders.getOrPut(dims) {
                    val initialCapacity = if (builders.isEmpty()) expectedCount.coerceAtLeast(16) else 16
                    FlatInt8VectorSet.Builder(dims, initialCapacity = initialCapacity)
                }
                builder.add(id) { dest, offset ->
                    VectorCodec.readQuantizedInto(blob, dims, dest, offset)
                }
            }
        }
        val set = VectorSet(stamp, builders.values.map { it.build() })
        synchronized(vectorCache) { vectorCache[key] = set }
        return set
    }

    private fun memoryIdsInSpace(spaceId: Long): Set<Long> = dbHelper.readableDatabase.rawQuery(
        "SELECT memory_id FROM derived_enrichments WHERE space_id = ?",
        arrayOf(spaceId.toString())
    ).use { c -> buildSet { while (c.moveToNext()) add(c.getLong(0)) } }

    companion object {
        /** Kinds that hold a photo or picture, so they get OCR and (with a model that reads images) an image vector. */
        val IMAGE_KINDS = setOf(MemoryKind.IMAGE, MemoryKind.PHOTO, MemoryKind.RECEIPT)
        private val IMAGE_KINDS_SQL = IMAGE_KINDS.joinToString(",") { "'${it.name}'" }
        private const val MIN_VECTOR_SIMILARITY = 0.05f
        private const val QUERY_VECTOR_CACHE_SIZE = 16
    }
}
