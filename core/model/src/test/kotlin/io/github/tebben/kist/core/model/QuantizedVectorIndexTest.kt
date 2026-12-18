package io.github.tebben.kist.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.sqrt

class QuantizedVectorIndexTest {

    @Test
    fun `quantize and dequantize preserve unit, scaled, negative, sparse, zero, and tiny vectors`() {
        val unit = floatArrayOf(1f, 0f, -1f, 0f)
        val qUnit = VectorQuantizer.quantize(unit)
        val backUnit = VectorQuantizer.dequantize(qUnit.bytes, qUnit.scale)
        for (i in unit.indices) assertEquals(unit[i], backUnit[i], 0.001f)

        val scaled = floatArrayOf(3f, 4f)
        val qScaled = VectorQuantizer.quantize(scaled)
        val backScaled = VectorQuantizer.dequantize(qScaled.bytes, qScaled.scale)
        assertEquals(1f, HybridRanker.cosineSimilarity(scaled, backScaled), 0.001f)

        val zero = floatArrayOf(0f, 0f, 0f)
        val qZero = VectorQuantizer.quantize(zero)
        assertEquals(0f, qZero.scale, 0f)
        assertEquals(0f, qZero.invNorm, 0f)
        assertTrue(qZero.bytes.all { it == 0.toByte() })

        // Subnormal-adjacent values must never overflow invScale when computed in Double.
        val tiny = floatArrayOf(1e-40f, -5e-41f, 0f)
        val qTiny = VectorQuantizer.quantize(tiny)
        assertEquals(127, qTiny.bytes[0].toInt())
        assertEquals(-63, qTiny.bytes[1].toInt())
        assertEquals(0, qTiny.bytes[2].toInt())
        assertTrue(qTiny.invNorm > 0f && qTiny.invNorm.isFinite())

        // Non-finite components sanitize to zero instead of poisoning the vector.
        val dirty = floatArrayOf(Float.NaN, 1f, Float.POSITIVE_INFINITY)
        val qDirty = VectorQuantizer.quantize(dirty)
        assertEquals(0, qDirty.bytes[0].toInt())
        assertEquals(127, qDirty.bytes[1].toInt())
        assertEquals(0, qDirty.bytes[2].toInt())
        assertNull(VectorQuantizer.normalizeQuery(FloatArray(4)))
        assertNull(VectorQuantizer.normalizeQuery(floatArrayOf(Float.NaN, 1f)))
    }

    @Test
    fun `int8 cosine error stays below 0,002 and preserves ADR 0016 photo filter and top-k ranking`() {
        val rng = Random(42L)
        val dims = 768
        val count = 2_000
        val query = randomUnitVector(rng, dims)
        val builder = FlatInt8VectorSet.Builder(dims, initialCapacity = count)
        val exactFloats = Array(count) { i ->
            // Mix realistic ADR 0016-like similarities: 4 strong matches (~0,76-0,84), 8 near-margin (~0,62-0,68),
            // and 1 988 background vectors.
            val vec = when {
                i < 4 -> blendWith(query, randomUnitVector(rng, dims), targetCos = 0.84 - i * 0.025)
                i < 12 -> blendWith(query, randomUnitVector(rng, dims), targetCos = 0.65 - (i - 4) * 0.01)
                else -> randomUnitVector(rng, dims)
            }
            builder.addFloatVector(i.toLong() + 1L, vec)
            vec
        }
        val index = builder.build()

        // Measure exact vs int8 cosine error across all 2 000 vectors.
        val qNorm = VectorQuantizer.normalizeQuery(query)!!
        var maxAbsErr = 0.0
        var sumSqErr = 0.0
        for (i in 0 until count) {
            val exact = HybridRanker.cosineSimilarity(query, exactFloats[i]).toDouble()
            val base = i * dims
            var dot = 0f
            for (j in 0 until dims) dot += qNorm[j] * index.data[base + j]
            val approx = (dot * index.invNorms[i]).toDouble()
            val err = abs(exact - approx)
            if (err > maxAbsErr) maxAbsErr = err
            sumSqErr += err * err
        }
        val rmse = sqrt(sumSqErr / count)
        assertTrue("maxAbsErr=$maxAbsErr exceeded 0,002", maxAbsErr < 0.002)
        assertTrue("rmse=$rmse exceeded 0,0005", rmse < 0.0005)

        // Compare top-10 ranking and ADR 0016 PhotoHitFilter decisions.
        val exactHits = exactFloats.indices
            .map { i -> RankedHit(i.toLong() + 1L, HybridRanker.cosineSimilarity(query, exactFloats[i]).toDouble()) }
            .filter { it.score > 0.05 }
            .sortedWith(compareByDescending<RankedHit> { it.score }.thenBy { it.memoryId })
        val int8Top10 = index.scoreTopK(query, minSimilarity = 0.05f, limit = 10)
        assertEquals(exactHits.take(10).map { it.memoryId }, int8Top10.map { it.memoryId })

        val exactPhotoKeep = PhotoHitFilter.keep(exactHits.take(32)).map { it.memoryId }
        val int8PhotoKeep = PhotoHitFilter.keep(index.scoreTopK(query, minSimilarity = 0.05f, limit = 32)).map { it.memoryId }
        assertEquals(exactPhotoKeep, int8PhotoKeep)
    }

    @Test
    fun `scoreTopK respects allowedIds, minSimilarity, tie-breaking, and dimension mismatch`() {
        val builder = FlatInt8VectorSet.Builder(dimensions = 4, initialCapacity = 4)
        builder.addFloatVector(30L, floatArrayOf(1f, 0f, 0f, 0f))
        builder.addFloatVector(10L, floatArrayOf(1f, 0f, 0f, 0f)) // tie with 30 -> smaller id wins
        builder.addFloatVector(20L, floatArrayOf(0.5f, 0.5f, 0f, 0f))
        builder.addFloatVector(40L, floatArrayOf(0f, 0f, 1f, 0f)) // orthogonal -> 0
        val set = builder.build()

        val query = floatArrayOf(1f, 0f, 0f, 0f)
        val top2 = set.scoreTopK(query, minSimilarity = 0.05f, limit = 2)
        assertEquals(listOf(10L, 30L), top2.map { it.memoryId })

        val scoped = set.scoreTopK(query, minSimilarity = 0.05f, limit = 5, allowedIds = setOf(20L, 40L))
        assertEquals(listOf(20L), scoped.map { it.memoryId })

        assertTrue(set.scoreTopK(floatArrayOf(1f, 0f), minSimilarity = 0.05f, limit = 5).isEmpty())
        assertTrue(set.scoreTopK(query, minSimilarity = 0.05f, limit = 0).isEmpty())
    }

    @Test
    fun `20 000 vectors of 768 dims use ~4x less RAM and score fast`() {
        val rng = Random(7L)
        val dims = 768
        val count = 20_000
        val query = randomUnitVector(rng, dims)
        val builder = FlatInt8VectorSet.Builder(dims, initialCapacity = count)
        val plantedIds = listOf(1_234L, 9_876L, 19_999L)
        val reusable = FloatArray(dims)
        for (i in 0 until count) {
            val id = i.toLong() + 1L
            val vec = when (id) {
                1_234L -> blendWith(query, randomUnitVector(rng, dims), targetCos = 0.92)
                9_876L -> blendWith(query, randomUnitVector(rng, dims), targetCos = 0.85)
                19_999L -> blendWith(query, randomUnitVector(rng, dims), targetCos = 0.78)
                else -> fillRandomUnit(rng, reusable)
            }
            builder.addFloatVector(id, vec)
        }
        val set = builder.build()

        // Float32 payload alone would be 20 000 * (768 * 4 + 8) = 61 600 000 B (+ 20 000 array headers).
        // Flat int8 payload is 20 000 * (768 + 8 + 4) = 15 600 000 B (~3,95x smaller).
        val float32PayloadBytes = count.toLong() * (dims.toLong() * Float.SIZE_BYTES + Long.SIZE_BYTES)
        assertEquals(count.toLong() * (dims + Long.SIZE_BYTES + Float.SIZE_BYTES), set.payloadBytes)
        val ratio = float32PayloadBytes.toDouble() / set.payloadBytes.toDouble()
        assertTrue("Expected ~3,95x memory reduction, got $ratio", ratio > 3.9)

        // Warm up JIT once, then time 5 scans.
        val warmup = set.scoreTopK(query, minSimilarity = 0.05f, limit = 30)
        assertEquals(plantedIds, warmup.take(3).map { it.memoryId })

        val startNs = System.nanoTime()
        var lastHits = warmup
        repeat(5) {
            lastHits = set.scoreTopK(query, minSimilarity = 0.05f, limit = 30)
        }
        val avgMs = (System.nanoTime() - startNs) / 5_000_000.0
        assertEquals(plantedIds, lastHits.take(3).map { it.memoryId })
        assertTrue("20k x 768 int8 scan took ${avgMs} ms (limit 500 ms)", avgMs < 500.0)
    }

    private fun randomUnitVector(rng: Random, dims: Int): FloatArray =
        fillRandomUnit(rng, FloatArray(dims))

    private fun fillRandomUnit(rng: Random, out: FloatArray): FloatArray {
        var normSq = 0.0
        for (i in out.indices) {
            val v = rng.nextGaussian()
            out[i] = v.toFloat()
            normSq += v * v
        }
        val inv = (1.0 / sqrt(normSq)).toFloat()
        for (i in out.indices) out[i] *= inv
        return out
    }

    /** Produces a unit vector with cosine similarity ~= [targetCos] against unit vector [anchor]. */
    private fun blendWith(anchor: FloatArray, noise: FloatArray, targetCos: Double): FloatArray {
        val dims = anchor.size
        // Orthogonalize noise against anchor.
        var proj = 0.0
        for (i in 0 until dims) proj += anchor[i].toDouble() * noise[i].toDouble()
        val ortho = DoubleArray(dims)
        var normSq = 0.0
        for (i in 0 until dims) {
            val v = noise[i].toDouble() - proj * anchor[i].toDouble()
            ortho[i] = v
            normSq += v * v
        }
        val orthoScale = sqrt(1.0 - targetCos * targetCos) / sqrt(normSq)
        return FloatArray(dims) { i -> (targetCos * anchor[i].toDouble() + orthoScale * ortho[i]).toFloat() }
    }
}
