package io.github.tebben.kist.core.engine

import java.io.InputStream
import java.security.MessageDigest

/** Pure-JVM SHA-256 verification and Hugging Face ETag hash normalization helpers. */
object Sha256Verifier {

    private const val STREAM_BUFFER_BYTES = 64 * 1024

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return toHex(digest)
    }

    fun sha256Hex(input: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            md.update(buffer, 0, read)
        }
        return toHex(md.digest())
    }

    /**
     * Extracts a lowercase 64-char SHA-256 hex digest from raw hashes or HTTP ETags
     * (e.g. `W/"<sha256>"` or `"<SHA256>"`). Returns `null` if [raw] is not a valid SHA-256 digest.
     */
    fun normalizeHexHash(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        var cleaned = raw.trim()
        if (cleaned.startsWith("W/", ignoreCase = true)) {
            cleaned = cleaned.substring(2).trim()
        }
        cleaned = cleaned.trim('"').trim().lowercase()
        if (cleaned.length != 64) return null
        return if (cleaned.all { it in '0'..'9' || it in 'a'..'f' }) cleaned else null
    }

    /** Constant-time SHA-256 comparison after hex normalization. */
    fun matches(actualSha256: String, expectedSha256: String): Boolean {
        val a = normalizeHexHash(actualSha256) ?: return false
        val b = normalizeHexHash(expectedSha256) ?: return false
        return MessageDigest.isEqual(
            a.toByteArray(Charsets.US_ASCII),
            b.toByteArray(Charsets.US_ASCII)
        )
    }

    fun shortFingerprint(sha256: String): String {
        val normalized = normalizeHexHash(sha256) ?: sha256.trim()
        return normalized.take(12).uppercase()
    }

    private fun toHex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (b in bytes) {
            val v = b.toInt() and 0xff
            append(HEX_CHARS[v ushr 4])
            append(HEX_CHARS[v and 0x0f])
        }
    }

    private const val HEX_CHARS = "0123456789abcdef"
}
