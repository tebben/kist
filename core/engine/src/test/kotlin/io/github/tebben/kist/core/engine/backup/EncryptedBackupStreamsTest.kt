package io.github.tebben.kist.core.engine.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.Random
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class EncryptedBackupStreamsTest {

    private val passphrase = "correct horse battery staple".toCharArray()

    private fun encrypt(
        plain: ByteArray,
        pass: CharArray = passphrase,
        chunkSize: Int = CHUNK
    ): ByteArray {
        val out = ByteArrayOutputStream()
        EncryptedBackupOutputStream.open(out, pass, iterations = ITERATIONS, chunkSize = chunkSize).use { it.write(plain) }
        return out.toByteArray()
    }

    private fun decrypt(file: ByteArray, pass: CharArray = passphrase): ByteArray =
        EncryptedBackupInputStream.open(ByteArrayInputStream(file), pass).use { it.readBytes() }

    private fun bytes(size: Int, seed: Long = 7): ByteArray = ByteArray(size).also { Random(seed).nextBytes(it) }

    // --- key derivation ---

    @Test
    fun `pbkdf2 matches the RFC 7914 test vector`() {
        val dk = BackupCrypto.pbkdf2HmacSha256("passwd".toByteArray(), "salt".toByteArray(), 1, 64)
        assertEquals(
            "55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc" +
                "49ca9cccf179b645991664b39d77ef317c71b845b1e30bd509112041d3a19783",
            dk.toHex()
        )
    }

    @Test
    fun `pbkdf2 matches the JDK implementation for several inputs`() {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        listOf(
            Triple("a", 1, 32),
            Triple("kist passphrase", 4096, 32),
            Triple("x".repeat(100), 1000, 48),
            Triple("p", 2, 65)
        ).forEach { (pw, iterations, length) ->
            val salt = bytes(16, seed = pw.length.toLong())
            val expected = factory.generateSecret(PBEKeySpec(pw.toCharArray(), salt, iterations, length * 8)).encoded
            assertArrayEquals(pw, expected, BackupCrypto.pbkdf2HmacSha256(pw.toByteArray(), salt, iterations, length))
        }
    }

    @Test
    fun `passphrase is NFC normalised so composed and decomposed accents match`() {
        val composed = "café op het plein".toCharArray()
        val decomposed = "café op het plein".toCharArray()
        val file = encrypt("hallo".toByteArray(), pass = composed)
        assertEquals("hallo", String(decrypt(file, pass = decomposed)))
    }

    @Test
    fun `same data and passphrase encrypt differently each time`() {
        val plain = bytes(1000)
        val a = encrypt(plain)
        val b = encrypt(plain)
        assertFalse(a.contentEquals(b))
        assertArrayEquals(decrypt(a), decrypt(b))
    }

    // --- round trips ---

    @Test
    fun `round trips every size around chunk boundaries`() {
        listOf(0, 1, CHUNK - 1, CHUNK, CHUNK + 1, 2 * CHUNK, 3 * CHUNK + 17, 50_000).forEach { size ->
            val plain = bytes(size, seed = size.toLong())
            val file = encrypt(plain)
            assertArrayEquals("size $size", plain, decrypt(file))
        }
    }

    @Test
    fun `file size is header plus one tag per chunk`() {
        val plain = bytes(3 * CHUNK + 5)
        val file = encrypt(plain)
        assertEquals(BackupHeader.SIZE + plain.size + 4 * 16, file.size)
        // An exact multiple of the chunk size does not add an empty trailing chunk.
        assertEquals(BackupHeader.SIZE + 2 * CHUNK + 2 * 16, encrypt(bytes(2 * CHUNK)).size)
    }

    @Test
    fun `byte-at-a-time writes and reads give the same result`() {
        val plain = bytes(CHUNK * 2 + 3)
        val out = ByteArrayOutputStream()
        EncryptedBackupOutputStream.open(out, passphrase, iterations = ITERATIONS, chunkSize = CHUNK).use { s ->
            plain.forEach { s.write(it.toInt()) }
        }
        val read = ByteArrayOutputStream()
        EncryptedBackupInputStream.open(ByteArrayInputStream(out.toByteArray()), passphrase).use { s ->
            while (true) {
                val b = s.read()
                if (b == -1) break
                read.write(b)
            }
            assertTrue(s.isComplete)
        }
        assertArrayEquals(plain, read.toByteArray())
    }

    @Test
    fun `default settings round trip`() {
        val out = ByteArrayOutputStream()
        EncryptedBackupOutputStream.open(out, passphrase).use { it.write("vault".toByteArray()) }
        val header = BackupHeader.read(ByteArrayInputStream(out.toByteArray()))
        assertEquals(BackupCrypto.DEFAULT_ITERATIONS, header.iterations)
        assertEquals(BackupHeader.DEFAULT_CHUNK_SIZE, header.chunkSize)
        assertEquals("vault", String(decrypt(out.toByteArray())))
    }

    @Test
    fun `header starts with the magic and version 1`() {
        val file = encrypt(bytes(10))
        assertEquals("KISTBKUP", String(file.copyOfRange(0, 8), Charsets.US_ASCII))
        assertEquals(1, ByteBuffer.wrap(file, 8, 2).short.toInt())
        assertEquals(ITERATIONS, ByteBuffer.wrap(file, 11, 4).int)
    }

    // --- refusals ---

    @Test
    fun `wrong passphrase is reported as such`() {
        val file = encrypt(bytes(100))
        assertThrows(BackupException.WrongPassphrase::class.java) { decrypt(file, "Correct horse battery staple".toCharArray()) }
        assertThrows(BackupException.WrongPassphrase::class.java) { decrypt(file, "".toCharArray()) }
    }

    @Test
    fun `random files and empty files are not backups`() {
        assertThrows(BackupException.NotABackup::class.java) { decrypt(ByteArray(0)) }
        assertThrows(BackupException.NotABackup::class.java) { decrypt("KIST".toByteArray()) }
        assertThrows(BackupException.NotABackup::class.java) { decrypt(bytes(5000)) }
        assertThrows(BackupException.NotABackup::class.java) { decrypt("PK\u0003\u0004 a zip file".toByteArray()) }
    }

    @Test
    fun `newer format version is refused with an update hint`() {
        val file = encrypt(bytes(10))
        file[9] = 2
        val e = assertThrows(BackupException.UnsupportedVersion::class.java) { decrypt(file) }
        assertTrue(e.message!!.contains("newer Kist"))
    }

    @Test
    fun `header cut short is corrupt`() {
        val file = encrypt(bytes(10)).copyOf(30)
        assertThrows(BackupException.Corrupt::class.java) { decrypt(file) }
    }

    @Test
    fun `absurd iteration count or chunk size in the header is refused before any work`() {
        val file = encrypt(bytes(10))
        ByteBuffer.wrap(file).putInt(11, Int.MAX_VALUE)
        assertThrows(BackupException.Corrupt::class.java) { decrypt(file) }
        val file2 = encrypt(bytes(10))
        ByteBuffer.wrap(file2).putInt(31, 0)
        assertThrows(BackupException.Corrupt::class.java) { decrypt(file2) }
    }

    @Test
    fun `tampered salt or iteration count reads as a wrong passphrase`() {
        val file = encrypt(bytes(10))
        file[20] = (file[20].toInt() xor 1).toByte()
        assertThrows(BackupException.WrongPassphrase::class.java) { decrypt(file) }
        val file2 = encrypt(bytes(10))
        ByteBuffer.wrap(file2).putInt(11, ITERATIONS + 1)
        assertThrows(BackupException.WrongPassphrase::class.java) { decrypt(file2) }
    }

    @Test
    fun `tampered nonce prefix or chunk size fails the integrity check`() {
        val file = encrypt(bytes(3 * CHUNK))
        file[36] = (file[36].toInt() xor 1).toByte()
        assertThrows(BackupException.Corrupt::class.java) { decrypt(file) }
        val file2 = encrypt(bytes(3 * CHUNK))
        ByteBuffer.wrap(file2).putInt(31, CHUNK * 2)
        assertThrows(BackupException.Corrupt::class.java) { decrypt(file2) }
    }

    @Test
    fun `every flipped ciphertext bit is caught`() {
        val file = encrypt(bytes(2 * CHUNK + 10))
        val rnd = Random(1)
        repeat(40) {
            val copy = file.copyOf()
            val pos = BackupHeader.SIZE + rnd.nextInt(file.size - BackupHeader.SIZE)
            copy[pos] = (copy[pos].toInt() xor (1 shl rnd.nextInt(8))).toByte()
            assertThrows(BackupException.Corrupt::class.java) { decrypt(copy) }
        }
    }

    @Test
    fun `truncation at a chunk boundary is caught`() {
        val file = encrypt(bytes(3 * CHUNK + 10))
        val sealed = CHUNK + 16
        listOf(1, 2, 3).forEach { chunks ->
            val cut = file.copyOf(BackupHeader.SIZE + chunks * sealed)
            assertThrows("cut after $chunks chunks", BackupException.Corrupt::class.java) { decrypt(cut) }
        }
        assertThrows(BackupException.Corrupt::class.java) { decrypt(file.copyOf(BackupHeader.SIZE)) }
    }

    @Test
    fun `truncation inside a chunk is caught`() {
        val file = encrypt(bytes(3 * CHUNK + 10))
        listOf(1, 15, 16, 100, file.size - BackupHeader.SIZE - 1).forEach { keep ->
            assertThrows(BackupException.Corrupt::class.java) { decrypt(file.copyOf(BackupHeader.SIZE + keep)) }
        }
    }

    @Test
    fun `trailing bytes after the final chunk are caught`() {
        val file = encrypt(bytes(CHUNK + 10))
        assertThrows(BackupException.Corrupt::class.java) { decrypt(file + byteArrayOf(0)) }
        assertThrows(BackupException.Corrupt::class.java) { decrypt(file + bytes(CHUNK + 16)) }
    }

    @Test
    fun `swapped or repeated chunks are caught`() {
        val file = encrypt(bytes(3 * CHUNK))
        val sealed = CHUNK + 16
        fun chunk(i: Int) = file.copyOfRange(BackupHeader.SIZE + i * sealed, BackupHeader.SIZE + (i + 1) * sealed)
        val header = file.copyOf(BackupHeader.SIZE)
        assertThrows(BackupException.Corrupt::class.java) { decrypt(header + chunk(1) + chunk(0) + chunk(2)) }
        assertThrows(BackupException.Corrupt::class.java) { decrypt(header + chunk(0) + chunk(0) + chunk(2)) }
    }

    @Test
    fun `chunks cannot be moved between backups with the same passphrase`() {
        val a = encrypt(bytes(2 * CHUNK, seed = 1))
        val b = encrypt(bytes(2 * CHUNK, seed = 2))
        val mixed = a.copyOf(BackupHeader.SIZE + CHUNK + 16) + b.copyOfRange(BackupHeader.SIZE + CHUNK + 16, b.size)
        assertThrows(BackupException.Corrupt::class.java) { decrypt(mixed) }
    }

    @Test
    fun `chunk nonces are unique per index and final flag`() {
        val prefix = ByteArray(7) { it.toByte() }
        val nonces = (0L until 5L).flatMap { listOf(chunkNonce(prefix, it, false), chunkNonce(prefix, it, true)) }
        assertEquals(nonces.size, nonces.map { it.toHex() }.toSet().size)
        assertNotEquals(chunkNonce(prefix, 0, false).toHex(), chunkNonce(prefix, 0, true).toHex())
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private companion object {
        const val CHUNK = 64
        const val ITERATIONS = 1_000
    }
}
