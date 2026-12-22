package io.github.tebben.kist.core.engine.backup

import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.nio.ByteBuffer

/**
 * Plaintext header at the start of every `.kistbackup` file (ADR 0014). All integers are big-endian.
 *
 * ```
 * offset size  field
 *  0      8    magic "KISTBKUP"
 *  8      2    format version (1)
 * 10      1    KDF id (1 = PBKDF2-HMAC-SHA256, 2 = folder key, ADR 0031)
 * 11      4    KDF iterations (0 for a folder key)
 * 15     16    salt
 * 31      4    chunk size (plaintext bytes per AES-GCM chunk)
 * 35      7    nonce prefix
 * 42     16    key check (HMAC of the derived key; tells a wrong passphrase from a damaged file)
 * 58           AES-256-GCM chunks
 * ```
 *
 * Nothing secret is in the header, but every chunk authenticates it as associated data, so a changed
 * iteration count, salt or chunk size makes the whole file fail rather than decrypt differently.
 */
data class BackupHeader(
    val formatVersion: Int = FORMAT_VERSION,
    val kdfId: Int = BackupCrypto.KDF_PBKDF2_HMAC_SHA256,
    val iterations: Int,
    val salt: ByteArray,
    val chunkSize: Int,
    val noncePrefix: ByteArray,
    val keyCheck: ByteArray
) {
    init {
        require(salt.size == BackupCrypto.SALT_BYTES) { "salt must be ${BackupCrypto.SALT_BYTES} bytes" }
        require(noncePrefix.size == NONCE_PREFIX_BYTES) { "nonce prefix must be $NONCE_PREFIX_BYTES bytes" }
        require(keyCheck.size == BackupCrypto.KEY_CHECK_BYTES) { "key check must be ${BackupCrypto.KEY_CHECK_BYTES} bytes" }
    }

    fun toBytes(): ByteArray = ByteBuffer.allocate(SIZE)
        .put(MAGIC)
        .putShort(formatVersion.toShort())
        .put(kdfId.toByte())
        .putInt(iterations)
        .put(salt)
        .putInt(chunkSize)
        .put(noncePrefix)
        .put(keyCheck)
        .array()

    override fun equals(other: Any?): Boolean = other is BackupHeader && toBytes().contentEquals(other.toBytes())

    override fun hashCode(): Int = toBytes().contentHashCode()

    companion object {
        const val FORMAT_VERSION: Int = 1
        const val NONCE_PREFIX_BYTES: Int = 7
        const val SIZE: Int = 8 + 2 + 1 + 4 + BackupCrypto.SALT_BYTES + 4 + NONCE_PREFIX_BYTES + BackupCrypto.KEY_CHECK_BYTES

        /** 1 MiB keeps memory flat for multi-GB vaults while the 16-byte tag per chunk stays negligible. */
        const val DEFAULT_CHUNK_SIZE: Int = 1 shl 20
        const val MIN_CHUNK_SIZE: Int = 16
        const val MAX_CHUNK_SIZE: Int = 16 shl 20

        val MAGIC: ByteArray = "KISTBKUP".toByteArray(Charsets.US_ASCII)

        /**
         * Reads and validates the header. Throws [BackupException.NotABackup] for anything without the magic,
         * [BackupException.UnsupportedVersion] for a newer format, and [BackupException.Corrupt] for out-of-range
         * parameters.
         */
        fun read(input: InputStream): BackupHeader {
            val data = DataInputStream(input)
            val magic = ByteArray(MAGIC.size)
            try {
                data.readFully(magic)
            } catch (_: EOFException) {
                throw BackupException.NotABackup()
            }
            if (!magic.contentEquals(MAGIC)) throw BackupException.NotABackup()
            try {
                val version = data.readUnsignedShort()
                if (version != FORMAT_VERSION) throw BackupException.UnsupportedVersion(version)
                val kdfId = data.readUnsignedByte()
                if (kdfId != BackupCrypto.KDF_PBKDF2_HMAC_SHA256 && kdfId != BackupCrypto.KDF_FOLDER_KEY) throw BackupException.UnsupportedVersion(version)
                val iterations = data.readInt()
                val allowed = if (kdfId == BackupCrypto.KDF_FOLDER_KEY) 0..0 else BackupCrypto.MIN_ITERATIONS..BackupCrypto.MAX_ITERATIONS
                if (iterations !in allowed) {
                    throw BackupException.Corrupt("bad key-derivation settings")
                }
                val salt = ByteArray(BackupCrypto.SALT_BYTES).also { data.readFully(it) }
                val chunkSize = data.readInt()
                if (chunkSize !in MIN_CHUNK_SIZE..MAX_CHUNK_SIZE) throw BackupException.Corrupt("bad chunk size")
                val noncePrefix = ByteArray(NONCE_PREFIX_BYTES).also { data.readFully(it) }
                val keyCheck = ByteArray(BackupCrypto.KEY_CHECK_BYTES).also { data.readFully(it) }
                return BackupHeader(version, kdfId, iterations, salt, chunkSize, noncePrefix, keyCheck)
            } catch (e: EOFException) {
                throw BackupException.Corrupt("header cut short", e)
            }
        }
    }
}
