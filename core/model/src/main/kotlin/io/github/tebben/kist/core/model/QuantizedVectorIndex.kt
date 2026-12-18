package io.github.tebben.kist.core.model

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Symmetric per-vector int8 representation of a float vector: `value[i] ≈ bytes[i] * scale`. */
class QuantizedVector(
    val scale: Float,
    val bytes: ByteArray,
    val invNorm: Float
) {
    val dimensions: Int get() = bytes.size
}

/**
 * Pure-Kotlin symmetric per-vector absmax int8 quantization and cosine utilities (ADR 0020).
 *
 * Each vector is scaled by `127 / max(|v_i|)` into signed bytes `[-127, 127]`. Zero maps to `0`
 * (important for sparse vectors and offset-free inner loops), and because cosine similarity is
 * scale-invariant, scoring only needs the quantized bytes and `1 / ||q||_2`.
 */
object VectorQuantizer {

    const val MAX_QUANTIZED = 127

    /** Quantizes [vector] into a standalone [QuantizedVector] for persistence or testing. */
    fun quantize(vector: FloatArray): QuantizedVector {
        if (vector.isEmpty()) return QuantizedVector(scale = 0f, bytes = ByteArray(0), invNorm = 0f)
        val maxAbs = maxAbsFinite(vector)
        if (maxAbs == 0f) {
            return QuantizedVector(scale = 0f, bytes = ByteArray(vector.size), invNorm = 0f)
        }
        val bytes = ByteArray(vector.size)
        val invScale = MAX_QUANTIZED.toDouble() / maxAbs.toDouble()
        var normSq = 0L
        for (i in vector.indices) {
            val v = vector[i]
            val q = if (v.isFinite()) {
                (v.toDouble() * invScale).roundToInt().coerceIn(-MAX_QUANTIZED, MAX_QUANTIZED)
            } else {
                0
            }
            bytes[i] = q.toByte()
            normSq += (q * q).toLong()
        }
        val invNorm = if (normSq == 0L) 0f else (1.0 / sqrt(normSq.toDouble())).toFloat()
        return QuantizedVector(scale = maxAbs / MAX_QUANTIZED.toFloat(), bytes = bytes, invNorm = invNorm)
    }

    /**
     * Quantizes [vector] directly into `dest[destOffset ..< destOffset + vector.size]` with zero
     * heap allocations, returning `1 / ||q||_2` (or `0f` for a zero vector).
     */
    fun quantizeInto(vector: FloatArray, dest: ByteArray, destOffset: Int): Float {
        val len = vector.size
        if (len == 0) return 0f
        val maxAbs = maxAbsFinite(vector)
        if (maxAbs == 0f) {
            dest.fill(0, destOffset, destOffset + len)
            return 0f
        }
        val invScale = MAX_QUANTIZED.toDouble() / maxAbs.toDouble()
        var normSq = 0L
        for (i in 0 until len) {
            val v = vector[i]
            val q = if (v.isFinite()) {
                (v.toDouble() * invScale).roundToInt().coerceIn(-MAX_QUANTIZED, MAX_QUANTIZED)
            } else {
                0
            }
            dest[destOffset + i] = q.toByte()
            normSq += (q * q).toLong()
        }
        return if (normSq == 0L) 0f else (1.0 / sqrt(normSq.toDouble())).toFloat()
    }

    /** Computes `1 / ||q||_2` for `bytes[offset ..< offset + length]`, or `0f` if all bytes are zero. */
    fun inverseNorm(bytes: ByteArray, offset: Int, length: Int): Float {
        var normSq = 0L
        val end = offset + length
        for (i in offset until end) {
            val q = bytes[i].toInt()
            normSq += (q * q).toLong()
        }
        return if (normSq == 0L) 0f else (1.0 / sqrt(normSq.toDouble())).toFloat()
    }

    /** Reconstructs approximate float32 values from signed int8 [bytes] and per-vector [scale]. */
    fun dequantize(
        bytes: ByteArray,
        scale: Float,
        offset: Int = 0,
        length: Int = bytes.size - offset
    ): FloatArray {
        if (length <= 0) return FloatArray(0)
        return FloatArray(length) { i -> bytes[offset + i].toInt() * scale }
    }

    /** Unit-normalizes [query] once per search, or returns `null` if empty or zero-magnitude. */
    fun normalizeQuery(query: FloatArray): FloatArray? {
        if (query.isEmpty()) return null
        var normSq = 0.0
        for (v in query) {
            if (!v.isFinite()) return null
            normSq += v.toDouble() * v.toDouble()
        }
        val norm = sqrt(normSq)
        if (norm == 0.0 || !norm.isFinite()) return null
        val inv = (1.0 / norm).toFloat()
        return FloatArray(query.size) { i -> query[i] * inv }
    }

    private fun maxAbsFinite(vector: FloatArray): Float {
        var maxAbs = 0f
        for (v in vector) {
            if (v.isFinite()) {
                val a = abs(v)
                if (a > maxAbs) maxAbs = a
            }
        }
        return maxAbs
    }
}

/**
 * Contiguous flat int8 storage for all vectors of one `(model_id, kind, dimensions)` slice (ADR 0020).
 *
 * Replaces `Array<FloatArray>` (~3 088 B + object header per 768-dim vector) with one packed [ByteArray]
 * plus parallel [ids] and precomputed [invNorms] (~780 B per 768-dim vector, ~4× smaller with zero
 * per-vector heap objects and sequential cache-line access).
 */
class FlatInt8VectorSet(
    val dimensions: Int,
    val ids: LongArray,
    val data: ByteArray,
    val invNorms: FloatArray
) {
    init {
        require(dimensions > 0) { "dimensions must be positive" }
        require(invNorms.size == ids.size) { "invNorms size must match ids size" }
        require(data.size == ids.size * dimensions) { "data size must equal count * dimensions" }
    }

    val count: Int get() = ids.size

    /** Approximate primitive payload footprint in bytes (`ids + data + invNorms`). */
    val payloadBytes: Long
        get() = ids.size.toLong() * Long.SIZE_BYTES +
            data.size.toLong() +
            invNorms.size.toLong() * Float.SIZE_BYTES

    /**
     * Exact cosine similarity between float32 [queryVector] and each quantized int8 vector, returning
     * up to [limit] hits strictly above [minSimilarity], ordered by `score DESC, memoryId ASC`.
     *
     * Uses a primitive min-heap of size `<= limit` so scanning 20 000+ vectors allocates zero
     * intermediate [RankedHit] objects.
     */
    fun scoreTopK(
        queryVector: FloatArray,
        minSimilarity: Float,
        limit: Int,
        allowedIds: Set<Long>? = null
    ): List<RankedHit> {
        if (limit <= 0 || count == 0 || queryVector.size != dimensions) return emptyList()
        val qNorm = VectorQuantizer.normalizeQuery(queryVector) ?: return emptyList()

        val heapCap = minOf(limit, count)
        val heapIds = LongArray(heapCap)
        val heapScores = FloatArray(heapCap)
        var heapSize = 0

        val dims = dimensions
        val limit4 = dims and -4
        val idsArr = ids
        val dataArr = data
        val invNormsArr = invNorms

        for (i in 0 until count) {
            val id = idsArr[i]
            if (allowedIds != null && id !in allowedIds) continue
            val invNorm = invNormsArr[i]
            if (invNorm == 0f) continue

            val base = i * dims
            var d0 = 0f
            var d1 = 0f
            var d2 = 0f
            var d3 = 0f
            var j = 0
            while (j < limit4) {
                d0 += qNorm[j] * dataArr[base + j]
                d1 += qNorm[j + 1] * dataArr[base + j + 1]
                d2 += qNorm[j + 2] * dataArr[base + j + 2]
                d3 += qNorm[j + 3] * dataArr[base + j + 3]
                j += 4
            }
            var dot = (d0 + d1) + (d2 + d3)
            while (j < dims) {
                dot += qNorm[j] * dataArr[base + j]
                j++
            }
            val sim = dot * invNorm
            if (sim <= minSimilarity) continue

            if (heapSize < heapCap) {
                heapIds[heapSize] = id
                heapScores[heapSize] = sim
                siftUp(heapIds, heapScores, heapSize)
                heapSize++
            } else if (isBetter(sim, id, heapScores[0], heapIds[0])) {
                heapIds[0] = id
                heapScores[0] = sim
                siftDown(heapIds, heapScores, heapSize, 0)
            }
        }

        if (heapSize == 0) return emptyList()
        val hits = ArrayList<RankedHit>(heapSize)
        for (i in 0 until heapSize) {
            hits += RankedHit(memoryId = heapIds[i], score = heapScores[i].toDouble())
        }
        hits.sortWith(compareByDescending<RankedHit> { it.score }.thenBy { it.memoryId })
        return hits
    }

    /**
     * Grows flat arrays geometrically; when [initialCapacity] matches the SQLite cursor count,
     * [build] hands back the arrays directly with zero resizing or copying.
     */
    class Builder(
        val dimensions: Int,
        initialCapacity: Int = 16
    ) {
        init {
            require(dimensions > 0) { "dimensions must be positive" }
        }

        private var capacity = initialCapacity.coerceAtLeast(1)
        private var size = 0
        private var ids = LongArray(capacity)
        private var data = ByteArray(capacity * dimensions)
        private var invNorms = FloatArray(capacity)

        /** Appends a float vector by quantizing directly into the backing [ByteArray]. */
        fun addFloatVector(id: Long, vector: FloatArray) {
            require(vector.size == dimensions) { "vector size ${vector.size} != $dimensions" }
            ensureCapacity(size + 1)
            val offset = size * dimensions
            ids[size] = id
            invNorms[size] = VectorQuantizer.quantizeInto(vector, data, offset)
            size++
        }

        /**
         * Reserves the next contiguous slice `dest[offset ..< offset + dimensions]` and lets [writer]
         * populate the signed int8 bytes directly, returning the slice's inverse L2 norm.
         */
        inline fun add(id: Long, writer: (dest: ByteArray, offset: Int) -> Float) {
            val index = reserveSlot(id)
            val invNorm = writer(backingData(), index * dimensions)
            commitInvNorm(index, invNorm)
        }

        @PublishedApi
        internal fun reserveSlot(id: Long): Int {
            ensureCapacity(size + 1)
            val index = size
            ids[index] = id
            return index
        }

        @PublishedApi
        internal fun backingData(): ByteArray = data

        @PublishedApi
        internal fun commitInvNorm(index: Int, invNorm: Float) {
            invNorms[index] = invNorm
            size = index + 1
        }

        fun build(): FlatInt8VectorSet {
            if (size == capacity) {
                return FlatInt8VectorSet(dimensions, ids, data, invNorms)
            }
            return FlatInt8VectorSet(
                dimensions = dimensions,
                ids = ids.copyOf(size),
                data = data.copyOf(size * dimensions),
                invNorms = invNorms.copyOf(size)
            )
        }

        private fun ensureCapacity(needed: Int) {
            if (needed <= capacity) return
            val next = maxOf(needed, capacity * 2)
            ids = ids.copyOf(next)
            data = data.copyOf(next * dimensions)
            invNorms = invNorms.copyOf(next)
            capacity = next
        }
    }

    companion object {
        /** Higher score wins; on equal score, smaller memoryId wins (matches [HybridRanker]). */
        private fun isBetter(scoreA: Float, idA: Long, scoreB: Float, idB: Long): Boolean =
            scoreA > scoreB || (scoreA == scoreB && idA < idB)

        /** Min-heap invariant: parent is WORSE than both children (root is the worst of the top-K). */
        private fun siftUp(ids: LongArray, scores: FloatArray, start: Int) {
            var idx = start
            val id = ids[idx]
            val score = scores[idx]
            while (idx > 0) {
                val parent = (idx - 1) ushr 1
                if (!isBetter(scores[parent], ids[parent], score, id)) break
                ids[idx] = ids[parent]
                scores[idx] = scores[parent]
                idx = parent
            }
            ids[idx] = id
            scores[idx] = score
        }

        private fun siftDown(ids: LongArray, scores: FloatArray, size: Int, start: Int) {
            var idx = start
            val id = ids[idx]
            val score = scores[idx]
            val half = size ushr 1
            while (idx < half) {
                var child = (idx shl 1) + 1
                val right = child + 1
                if (right < size && isBetter(scores[child], ids[child], scores[right], ids[right])) {
                    child = right
                }
                if (!isBetter(score, id, scores[child], ids[child])) break
                ids[idx] = ids[child]
                scores[idx] = scores[child]
                idx = child
            }
            ids[idx] = id
            scores[idx] = score
        }
    }
}
