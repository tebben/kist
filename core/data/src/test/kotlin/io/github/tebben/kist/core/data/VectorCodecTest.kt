package io.github.tebben.kist.core.data

import io.github.tebben.kist.core.model.HybridRanker
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.sqrt

class VectorCodecTest {

    @Test
    fun `compact int8 BLOBs are 7 + dimensions bytes and round-trip across even and odd widths`() {
        val rng = Random(123L)
        for (dims in listOf(1, 2, 3, 5, 9, 256, 768)) {
            val vec = unitVector(rng, dims)
            val compact = VectorCodec.toBytes(vec)
            assertEquals(VectorCodec.INT8_HEADER_BYTES + dims, compact.size)
            assertTrue(VectorCodec.isQuantizedInt8(compact))
            assertTrue(VectorCodec.isQuantizedInt8(compact, dims))
            assertFalse(VectorCodec.isLegacyFloat32(compact, dims))
            assertEquals(dims, VectorCodec.dimensionsOf(compact))
            assertEquals(dims, VectorCodec.dimensionsOf(compact, dims))

            val decoded = VectorCodec.fromBytes(compact)
            assertEquals(dims, decoded.size)
            assertEquals(1f, HybridRanker.cosineSimilarity(vec, decoded), 0.002f)
        }
    }

    @Test
    fun `legacy float32 BLOBs remain readable and compactLegacyBlob converts them idempotently`() {
        val rng = Random(456L)
        val vec = unitVector(rng, 768)
        val legacy = VectorCodec.toFloat32Bytes(vec)
        assertEquals(768 * Float.SIZE_BYTES, legacy.size)
        assertTrue(VectorCodec.isLegacyFloat32(legacy, 768))
        assertFalse(VectorCodec.isQuantizedInt8(legacy, 768))
        assertEquals(768, VectorCodec.dimensionsOf(legacy, 768))
        assertArrayEquals(vec, VectorCodec.fromBytes(legacy, 768), 0f)

        val compacted = VectorCodec.compactLegacyBlob(legacy, 768)
        assertNotNull(compacted)
        assertEquals(VectorCodec.INT8_HEADER_BYTES + 768, compacted!!.size)
        assertEquals(1f, HybridRanker.cosineSimilarity(vec, VectorCodec.fromBytes(compacted, 768)), 0.002f)

        // Running compactLegacyBlob on an already-compact BLOB is a no-op.
        assertNull(VectorCodec.compactLegacyBlob(compacted, 768))
    }

    @Test
    fun `readQuantizedInto yields identical bytes and invNorm for compact and legacy BLOBs`() {
        val rng = Random(789L)
        val vec = unitVector(rng, 768)
        val compact = VectorCodec.toBytes(vec)
        val legacy = VectorCodec.toFloat32Bytes(vec)

        val fromCompact = ByteArray(768)
        val fromLegacy = ByteArray(768)
        val invCompact = VectorCodec.readQuantizedInto(compact, 768, fromCompact, 0)
        val invLegacy = VectorCodec.readQuantizedInto(legacy, 768, fromLegacy, 0)

        assertArrayEquals(fromCompact, fromLegacy)
        assertEquals(invCompact, invLegacy, 1e-6f)
        assertTrue(invCompact > 0f)
    }

    @Test
    fun `empty and malformed blobs degrade cleanly`() {
        assertEquals(0, VectorCodec.toBytes(FloatArray(0)).size)
        assertEquals(0, VectorCodec.fromBytes(ByteArray(0)).size)
        assertEquals(0, VectorCodec.dimensionsOf(ByteArray(0)))
        assertEquals(0, VectorCodec.dimensionsOf(byteArrayOf(0x00), expectedDimensions = 2))
        assertNull(VectorCodec.compactLegacyBlob(byteArrayOf(0x00), dimensions = 2))

        val dest = ByteArray(4) { 9 }
        assertEquals(0f, VectorCodec.readQuantizedInto(byteArrayOf(0x00), 4, dest, 0), 0f)
        assertArrayEquals(ByteArray(4), dest)
    }

    private fun unitVector(rng: Random, dims: Int): FloatArray {
        val v = FloatArray(dims) { rng.nextGaussian().toFloat() }
        var normSq = 0.0
        for (x in v) normSq += x.toDouble() * x.toDouble()
        val inv = (1.0 / sqrt(normSq)).toFloat()
        for (i in v.indices) v[i] *= inv
        return v
    }
}
