package io.github.tebben.kist.core.engine.backup

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.text.Normalizer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Why a backup could not be read. The message is safe to show the user. */
sealed class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class NotABackup : BackupException("This file is not a Kist backup.")
    class UnsupportedVersion(version: Int) :
        BackupException("This backup was made by a newer Kist (format $version). Update Kist first.")
    class WrongPassphrase : BackupException("Wrong passphrase. Nothing was changed.")
    class PartOfFolderBackup :
        BackupException("This file is one part of an automatic backup. Restore from its folder instead.")
    class NoFolderBackup : BackupException("There is no Kist backup in that folder.")
    class Corrupt(detail: String, cause: Throwable? = null) :
        BackupException("The backup is damaged or incomplete ($detail). Nothing was changed.", cause)
}

/** Keys derived from one passphrase + salt: the AES-256 key and a short check value stored in the header. */
class BackupKeys(val encryptionKey: ByteArray, val keyCheck: ByteArray)

/**
 * Passphrase → key derivation for Kist backups (ADR 0014).
 *
 * PBKDF2-HMAC-SHA256 is computed here over HMAC rather than through `SecretKeyFactory`, so the exact
 * password bytes (NFC-normalised UTF-8) are the same on the JVM and on every Android provider. Argon2id
 * would be stronger against GPUs but is not in the platform, and the no-new-dependencies rule wins; the
 * iteration count is stored in each file so it can be raised later without breaking old backups.
 */
object BackupCrypto {
    const val KDF_PBKDF2_HMAC_SHA256: Int = 1

    /** The file key comes from a folder backup's random key, not from a passphrase (ADR 0031). */
    const val KDF_FOLDER_KEY: Int = 2

    /** OWASP 2023 guidance for PBKDF2-HMAC-SHA256; about a second on a Pixel 7 Pro. */
    const val DEFAULT_ITERATIONS: Int = 600_000

    /** Readers refuse counts outside this range (guards against a tampered header stalling the app). */
    const val MIN_ITERATIONS: Int = 1_000
    const val MAX_ITERATIONS: Int = 10_000_000

    const val SALT_BYTES: Int = 16
    const val KEY_BYTES: Int = 32
    const val KEY_CHECK_BYTES: Int = 16

    /** Shortest passphrase the UI accepts. */
    const val MIN_PASSPHRASE_LENGTH: Int = 10

    private val ENCRYPTION_LABEL = "kist-backup v1 encryption".toByteArray(Charsets.US_ASCII)
    private val CHECK_LABEL = "kist-backup v1 key-check".toByteArray(Charsets.US_ASCII)

    private val FOLDER_ENCRYPTION_LABEL = "kist-folder v1 encryption".toByteArray(Charsets.US_ASCII)
    private val FOLDER_CHECK_LABEL = "kist-folder v1 key-check".toByteArray(Charsets.US_ASCII)

    /** Passphrase bytes as hashed: Unicode NFC, then UTF-8, so `é` typed two ways still matches. */
    fun passphraseBytes(passphrase: CharArray): ByteArray {
        val normalized = Normalizer.normalize(String(passphrase), Normalizer.Form.NFC)
        return normalized.toByteArray(Charsets.UTF_8)
    }

    fun deriveKeys(passphrase: CharArray, salt: ByteArray, iterations: Int): BackupKeys {
        val password = passphraseBytes(passphrase)
        try {
            val master = pbkdf2HmacSha256(password, salt, iterations, KEY_BYTES)
            try {
                val encryptionKey = hmacSha256(master, ENCRYPTION_LABEL)
                val keyCheck = hmacSha256(master, CHECK_LABEL).copyOf(KEY_CHECK_BYTES)
                return BackupKeys(encryptionKey, keyCheck)
            } finally {
                master.fill(0)
            }
        } finally {
            password.fill(0)
        }
    }

    /**
     * Keys of one file in a folder backup. [context] says what the file is, so a file renamed to another one's
     * name fails instead of being restored in its place.
     */
    fun deriveFolderFileKeys(folderKey: ByteArray, salt: ByteArray, context: String): BackupKeys {
        val suffix = salt + context.toByteArray(Charsets.UTF_8)
        return BackupKeys(
            encryptionKey = hmacSha256(folderKey, FOLDER_ENCRYPTION_LABEL + suffix),
            keyCheck = hmacSha256(folderKey, FOLDER_CHECK_LABEL + suffix).copyOf(KEY_CHECK_BYTES)
        )
    }

    fun keyCheckMatches(expected: ByteArray, actual: ByteArray): Boolean = MessageDigest.isEqual(expected, actual)

    /** RFC 8018 PBKDF2 with HMAC-SHA256 as the PRF. */
    fun pbkdf2HmacSha256(password: ByteArray, salt: ByteArray, iterations: Int, keyLength: Int): ByteArray {
        require(iterations >= 1) { "iterations must be >= 1" }
        require(keyLength >= 1) { "keyLength must be >= 1" }
        val mac = Mac.getInstance("HmacSHA256")
        // An empty HMAC key is valid in PBKDF2 but SecretKeySpec refuses it; HMAC pads keys with zeros anyway.
        mac.init(SecretKeySpec(if (password.isEmpty()) ByteArray(1) else password, "HmacSHA256"))
        val hLen = mac.macLength
        val blocks = (keyLength + hLen - 1) / hLen
        val out = ByteArray(keyLength)
        val u = ByteArray(hLen)
        val t = ByteArray(hLen)
        for (block in 1..blocks) {
            mac.update(salt)
            mac.update(ByteBuffer.allocate(4).putInt(block).array())
            mac.doFinal(u, 0)
            u.copyInto(t)
            for (i in 2..iterations) {
                mac.update(u)
                mac.doFinal(u, 0)
                for (j in 0 until hLen) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
            }
            val offset = (block - 1) * hLen
            t.copyInto(out, offset, 0, minOf(hLen, keyLength - offset))
        }
        u.fill(0)
        t.fill(0)
        return out
    }

    internal fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }
}
