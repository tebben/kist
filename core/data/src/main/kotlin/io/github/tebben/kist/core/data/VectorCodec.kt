package io.github.tebben.kist.core.data

import io.github.tebben.kist.core.model.VectorQuantizer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Compact symmetric int8 vector codec for SQLite BLOB persistence (ADR 0020), with transparent
 * read compatibility for legacy little-endian IEEE 754 float32 BLOBs.
 *
 * Compact wire layout (`7 + dimensions` bytes, ~4× smaller than float32):
 * - bytes `0..2`: magic + format version (`'K'`, `'Q'`, `0x01`)
 * - bytes `3..6`: little-endian IEEE 754 float32 per-vector `scale` (`maxAbs / 127f`)
 * - bytes `7..(7 + dimensions - 1)`: signed int8 components in `[-127, 127]`
 *
 * Because `7 + d = 4 * d` has no integer solution, compact int8 and legacy float32 BLOBs are
 * length-disjoint for every dimension `d >= 1`.
 */
object VectorCodec {

    private const val MAGIC_0: Byte = 'K'.code.toByte()
    private const val MAGIC_1: Byte = 'Q'.code.toByte()
    private const val FORMAT_INT8_V1: Byte = 1

    /** Header size of a compact int8 BLOB: 3-byte magic/version + 4-byte little-endian float scale. */
    const val INT8_HEADER_BYTES = 7

    /** Encodes [vector] in compact symmetric int8 format (`7 + vector.size` bytes). */
    fun toBytes(vector: FloatArray): ByteArray {
        if (vector.isEmpty()) return ByteArray(0)
        val q = VectorQuantizer.quantize(vector)
        val out = ByteArray(INT8_HEADER_BYTES + vector.size)
        out[0] = MAGIC_0
        out[1] = MAGIC_1
        out[2] = FORMAT_INT8_V1
        ByteBuffer.wrap(out, 3, Float.SIZE_BYTES)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putFloat(q.scale)
        System.arraycopy(q.bytes, 0, out, INT8_HEADER_BYTES, vector.size)
        return out
    }

    /** Encodes [vector] in legacy little-endian float32 format (`vector.size * 4` bytes). */
    fun toFloat32Bytes(vector: FloatArray): ByteArray {
        if (vector.isEmpty()) return ByteArray(0)
        val buffer = ByteBuffer.allocate(vector.size * Float.SIZE_BYTES)
            .order(ByteOrder.LITTLE_ENDIAN)
        for (v in vector) {
            buffer.putFloat(v)
        }
        return buffer.array()
    }

    /** Returns `true` if [blob] carries the compact int8 header (and matches [expectedDimensions] if >= 0). */
    fun isQuantizedInt8(blob: ByteArray, expectedDimensions: Int = -1): Boolean {
        if (blob.size < INT8_HEADER_BYTES) return false
        if (blob[0] != MAGIC_0 || blob[1] != MAGIC_1 || blob[2] != FORMAT_INT8_V1) return false
        return expectedDimensions < 0 || blob.size == INT8_HEADER_BYTES + expectedDimensions
    }

    /** Returns `true` if [blob] is a legacy float32 array of [expectedDimensions] floats. */
    fun isLegacyFloat32(blob: ByteArray, expectedDimensions: Int): Boolean =
        expectedDimensions > 0 && blob.size == expectedDimensions * Float.SIZE_BYTES

    /** Returns the vector dimension encoded in [blob], or `0` if empty or malformed. */
    fun dimensionsOf(blob: ByteArray, expectedDimensions: Int = -1): Int {
        if (blob.isEmpty()) return 0
        if (isQuantizedInt8(blob, expectedDimensions)) {
            return blob.size - INT8_HEADER_BYTES
        }
        if (blob.size % Float.SIZE_BYTES == 0) {
            val dims = blob.size / Float.SIZE_BYTES
            if (expectedDimensions < 0 || dims == expectedDimensions) return dims
        }
        return 0
    }

    /** Decodes either a compact int8 BLOB or a legacy float32 BLOB back to [FloatArray]. */
    fun fromBytes(blob: ByteArray, expectedDimensions: Int = -1): FloatArray {
        if (blob.isEmpty()) return FloatArray(0)
        if (isQuantizedInt8(blob, expectedDimensions)) {
            val scale = ByteBuffer.wrap(blob, 3, Float.SIZE_BYTES)
                .order(ByteOrder.LITTLE_ENDIAN)
                .float
            return VectorQuantizer.dequantize(
                bytes = blob,
                scale = scale,
                offset = INT8_HEADER_BYTES,
                length = blob.size - INT8_HEADER_BYTES
            )
        }
        if (blob.size % Float.SIZE_BYTES != 0) return FloatArray(0)
        val count = blob.size / Float.SIZE_BYTES
        if (expectedDimensions >= 0 && count != expectedDimensions) return FloatArray(0)
        val buffer = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(count) { buffer.getFloat() }
    }

    /**
     * Copies a compact int8 BLOB (or quantizes a legacy float32 BLOB) directly into
     * `dest[destOffset ..< destOffset + dimensions]` with zero intermediate [FloatArray] allocation,
     * returning the slice's inverse L2 norm (`0f` on zero or malformed blobs).
     */
    fun readQuantizedInto(
        blob: ByteArray,
        dimensions: Int,
        dest: ByteArray,
        destOffset: Int
    ): Float {
        if (dimensions <= 0) return 0f
        if (isQuantizedInt8(blob, dimensions)) {
            System.arraycopy(blob, INT8_HEADER_BYTES, dest, destOffset, dimensions)
            return VectorQuantizer.inverseNorm(dest, destOffset, dimensions)
        }
        if (isLegacyFloat32(blob, dimensions)) {
            return quantizeFloat32BlobInto(blob, dimensions, dest, destOffset)
        }
        dest.fill(0, destOffset, destOffset + dimensions)
        return 0f
    }

    /**
     * Converts a legacy float32 BLOB into a compact int8 BLOB for schema v11 migration, or returns
     * `null` if [blob] is already compact or does not match [dimensions].
     */
    fun compactLegacyBlob(blob: ByteArray, dimensions: Int): ByteArray? {
        if (!isLegacyFloat32(blob, dimensions)) return null
        return toBytes(fromBytes(blob, dimensions))
    }

    private fun quantizeFloat32BlobInto(
        blob: ByteArray,
        dimensions: Int,
        dest: ByteArray,
        destOffset: Int
    ): Float {
        val buf = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN)
        var maxAbs = 0f
        for (i in 0 until dimensions) {
            val v = buf.getFloat(i * Float.SIZE_BYTES)
            if (v.isFinite()) {
                val a = abs(v)
                if (a > maxAbs) maxAbs = a
            }
        }
        if (maxAbs == 0f) {
            dest.fill(0, destOffset, destOffset + dimensions)
            return 0f
        }
        val invScale = VectorQuantizer.MAX_QUANTIZED.toDouble() / maxAbs.toDouble()
        var normSq = 0L
        for (i in 0 until dimensions) {
            val v = buf.getFloat(i * Float.SIZE_BYTES)
            val q = if (v.isFinite()) {
                (v.toDouble() * invScale).roundToInt()
                    .coerceIn(-VectorQuantizer.MAX_QUANTIZED, VectorQuantizer.MAX_QUANTIZED)
            } else {
                0
            }
            dest[destOffset + i] = q.toByte()
            normSq += (q * q).toLong()
        }
        return if (normSq == 0L) 0f else (1.0 / sqrt(normSq.toDouble())).toFloat()
    }
}
