package io.github.tebben.kist.core.data

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Little-endian IEEE 754 float array codec for SQLite BLOB vector persistence. */
object VectorCodec {

    fun toBytes(vector: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(vector.size * Float.SIZE_BYTES)
            .order(ByteOrder.LITTLE_ENDIAN)
        for (v in vector) {
            buffer.putFloat(v)
        }
        return buffer.array()
    }

    fun fromBytes(blob: ByteArray): FloatArray {
        if (blob.isEmpty() || blob.size % Float.SIZE_BYTES != 0) return FloatArray(0)
        val buffer = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN)
        val count = blob.size / Float.SIZE_BYTES
        return FloatArray(count) { buffer.getFloat() }
    }
}
