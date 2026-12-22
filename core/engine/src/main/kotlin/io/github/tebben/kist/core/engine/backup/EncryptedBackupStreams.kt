package io.github.tebben.kist.core.engine.backup

import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private const val TAG_BYTES = 16
private const val TAG_BITS = TAG_BYTES * 8
private const val MAX_CHUNKS = 0xFFFFFFFFL

/**
 * 12-byte GCM nonce for chunk [index]: the file's random 7-byte prefix, the chunk counter, and a final-chunk
 * flag (the STREAM construction). The flag means a file cut at a chunk boundary fails instead of looking
 * complete; the counter means chunks cannot be reordered or repeated.
 */
internal fun chunkNonce(prefix: ByteArray, index: Long, last: Boolean): ByteArray =
    ByteBuffer.allocate(12)
        .put(prefix)
        .putInt(index.toInt())
        .put(if (last) 1 else 0)
        .array()

/**
 * Writes a Kist backup: header, then the plaintext in AES-256-GCM chunks of [BackupHeader.chunkSize] bytes.
 * Only one chunk is held in memory. [close] writes the final chunk; a stream that is never closed is not a
 * valid backup.
 */
class EncryptedBackupOutputStream private constructor(
    out: OutputStream,
    private val header: BackupHeader,
    encryptionKey: ByteArray
) : FilterOutputStream(out) {

    private val key = SecretKeySpec(encryptionKey, "AES")
    private val aad = header.toBytes()
    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    private val buffer = ByteArray(header.chunkSize)
    private var buffered = 0
    private var chunkIndex = 0L
    private var closed = false

    init {
        out.write(aad)
    }

    override fun write(b: Int) {
        write(byteArrayOf(b.toByte()), 0, 1)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        check(!closed) { "stream closed" }
        var offset = off
        var remaining = len
        while (remaining > 0) {
            // A full buffer is only sealed once more data arrives, so the last chunk is never empty
            // unless the whole backup is.
            if (buffered == buffer.size) sealChunk(last = false)
            val n = minOf(remaining, buffer.size - buffered)
            System.arraycopy(b, offset, buffer, buffered, n)
            buffered += n
            offset += n
            remaining -= n
        }
    }

    /** No-op until [close]: sealing a partial chunk early would break the fixed chunk layout. */
    override fun flush() = Unit

    override fun close() {
        if (closed) return
        closed = true
        try {
            sealChunk(last = true)
            out.flush()
        } finally {
            buffer.fill(0)
            out.close()
        }
    }

    private fun sealChunk(last: Boolean) {
        if (chunkIndex >= MAX_CHUNKS) throw IOException("backup too large")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, chunkNonce(header.noncePrefix, chunkIndex, last)))
        cipher.updateAAD(aad)
        out.write(cipher.doFinal(buffer, 0, buffered))
        chunkIndex++
        buffered = 0
    }

    companion object {
        /** Derives the key from [passphrase] (slow on purpose) and writes the header to [out]. */
        fun open(
            out: OutputStream,
            passphrase: CharArray,
            iterations: Int = BackupCrypto.DEFAULT_ITERATIONS,
            chunkSize: Int = BackupHeader.DEFAULT_CHUNK_SIZE,
            random: SecureRandom = SecureRandom()
        ): EncryptedBackupOutputStream {
            require(chunkSize in BackupHeader.MIN_CHUNK_SIZE..BackupHeader.MAX_CHUNK_SIZE) { "bad chunk size" }
            require(iterations in BackupCrypto.MIN_ITERATIONS..BackupCrypto.MAX_ITERATIONS) { "bad iteration count" }
            val salt = ByteArray(BackupCrypto.SALT_BYTES).also(random::nextBytes)
            val noncePrefix = ByteArray(BackupHeader.NONCE_PREFIX_BYTES).also(random::nextBytes)
            val keys = BackupCrypto.deriveKeys(passphrase, salt, iterations)
            val header = BackupHeader(
                iterations = iterations,
                salt = salt,
                chunkSize = chunkSize,
                noncePrefix = noncePrefix,
                keyCheck = keys.keyCheck
            )
            return try {
                EncryptedBackupOutputStream(out, header, keys.encryptionKey)
            } finally {
                keys.encryptionKey.fill(0)
            }
        }

        /** Writes one file of a folder backup under its [folderKey]; no passphrase, so a nightly run can do it. */
        fun openWithFolderKey(
            out: OutputStream,
            folderKey: ByteArray,
            context: String,
            random: SecureRandom = SecureRandom()
        ): EncryptedBackupOutputStream {
            val salt = ByteArray(BackupCrypto.SALT_BYTES).also(random::nextBytes)
            val keys = BackupCrypto.deriveFolderFileKeys(folderKey, salt, context)
            val header = BackupHeader(
                kdfId = BackupCrypto.KDF_FOLDER_KEY,
                iterations = 0,
                salt = salt,
                chunkSize = BackupHeader.DEFAULT_CHUNK_SIZE,
                noncePrefix = ByteArray(BackupHeader.NONCE_PREFIX_BYTES).also(random::nextBytes),
                keyCheck = keys.keyCheck
            )
            return try {
                EncryptedBackupOutputStream(out, header, keys.encryptionKey)
            } finally {
                keys.encryptionKey.fill(0)
            }
        }

        /** Size of the encrypted file for [plainBytes] of content, at the default chunk size. */
        fun encryptedSize(plainBytes: Long): Long {
            val chunk = BackupHeader.DEFAULT_CHUNK_SIZE.toLong()
            val chunks = maxOf(1L, (plainBytes + chunk - 1) / chunk)
            return BackupHeader.SIZE + plainBytes + chunks * TAG_BYTES
        }
    }
}

/**
 * Reads a Kist backup written by [EncryptedBackupOutputStream]. Plaintext is released one authenticated chunk
 * at a time; any tampering, truncation or trailing data throws [BackupException.Corrupt] before the bad chunk's
 * bytes are returned. Callers must still treat output as untrusted until the stream reaches its end, because
 * earlier chunks are released before later ones are checked.
 */
class EncryptedBackupInputStream private constructor(
    source: InputStream,
    val header: BackupHeader,
    encryptionKey: ByteArray
) : InputStream() {

    private val input = PushbackInputStream(source, 1)
    private val key = SecretKeySpec(encryptionKey, "AES")
    private val aad = header.toBytes()
    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    private val sealed = ByteArray(header.chunkSize + TAG_BYTES)
    private var plain = ByteArray(0)
    private var plainPos = 0
    private var chunkIndex = 0L
    private var finished = false

    /** True once the final chunk has been read and authenticated. */
    val isComplete: Boolean get() = finished && plainPos >= plain.size

    override fun read(): Int {
        val one = ByteArray(1)
        val n = read(one, 0, 1)
        return if (n == -1) -1 else one[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        while (plainPos >= plain.size) {
            if (finished) return -1
            openNextChunk()
        }
        val n = minOf(len, plain.size - plainPos)
        System.arraycopy(plain, plainPos, b, off, n)
        plainPos += n
        return n
    }

    override fun available(): Int = plain.size - plainPos

    override fun close() {
        plain.fill(0)
        input.close()
    }

    private fun openNextChunk() {
        val got = readUpTo(sealed)
        if (got < TAG_BYTES) {
            throw BackupException.Corrupt(if (chunkIndex == 0L) "no data" else "file cut short")
        }
        // A chunk is the last one exactly when the file ends right after it.
        val last = if (got < sealed.size) {
            true
        } else {
            val next = input.read()
            if (next == -1) true else {
                input.unread(next)
                false
            }
        }
        if (chunkIndex >= MAX_CHUNKS) throw BackupException.Corrupt("too many chunks")
        try {
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, chunkNonce(header.noncePrefix, chunkIndex, last)))
            cipher.updateAAD(aad)
            plain.fill(0)
            plain = cipher.doFinal(sealed, 0, got)
        } catch (e: AEADBadTagException) {
            throw BackupException.Corrupt("chunk ${chunkIndex + 1} failed its integrity check", e)
        } catch (e: GeneralSecurityException) {
            throw BackupException.Corrupt("chunk ${chunkIndex + 1} could not be decrypted", e)
        }
        plainPos = 0
        chunkIndex++
        finished = last
    }

    private fun readUpTo(target: ByteArray): Int {
        var total = 0
        while (total < target.size) {
            val n = input.read(target, total, target.size - total)
            if (n == -1) break
            total += n
        }
        return total
    }

    companion object {
        /**
         * Reads the header and checks [passphrase] against its key check. Throws
         * [BackupException.WrongPassphrase] before any decryption when the passphrase does not match.
         */
        fun open(input: InputStream, passphrase: CharArray): EncryptedBackupInputStream {
            val header = BackupHeader.read(input)
            if (header.kdfId == BackupCrypto.KDF_FOLDER_KEY) throw BackupException.PartOfFolderBackup()
            val keys = BackupCrypto.deriveKeys(passphrase, header.salt, header.iterations)
            try {
                if (!BackupCrypto.keyCheckMatches(header.keyCheck, keys.keyCheck)) throw BackupException.WrongPassphrase()
                return EncryptedBackupInputStream(input, header, keys.encryptionKey)
            } finally {
                keys.encryptionKey.fill(0)
            }
        }

        /** Opens one file of a folder backup; fails as damaged when it is not the file [context] names. */
        fun openWithFolderKey(input: InputStream, folderKey: ByteArray, context: String): EncryptedBackupInputStream {
            val header = BackupHeader.read(input)
            if (header.kdfId != BackupCrypto.KDF_FOLDER_KEY) throw BackupException.Corrupt("not part of this folder backup")
            val keys = BackupCrypto.deriveFolderFileKeys(folderKey, header.salt, context)
            try {
                if (!BackupCrypto.keyCheckMatches(header.keyCheck, keys.keyCheck)) {
                    throw BackupException.Corrupt("not part of this folder backup")
                }
                return EncryptedBackupInputStream(input, header, keys.encryptionKey)
            } finally {
                keys.encryptionKey.fill(0)
            }
        }
    }
}
