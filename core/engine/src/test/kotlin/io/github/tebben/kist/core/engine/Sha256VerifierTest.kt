package io.github.tebben.kist.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class Sha256VerifierTest {

    @Test
    fun `matches standard NIST SHA-256 test vectors`() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            Sha256Verifier.sha256Hex(ByteArray(0))
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            Sha256Verifier.sha256Hex("abc".toByteArray(Charsets.UTF_8))
        )
    }

    @Test
    fun `streams large inputs identically to byte arrays`() {
        val payload = ByteArray(150_000) { (it % 251).toByte() }
        val expected = Sha256Verifier.sha256Hex(payload)
        val streamed = Sha256Verifier.sha256Hex(ByteArrayInputStream(payload))
        assertEquals(expected, streamed)
    }

    @Test
    fun `normalizes hugging face ETag headers and rejects non-sha256 values`() {
        val abcHash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertEquals(abcHash, Sha256Verifier.normalizeHexHash("\"${abcHash.uppercase()}\""))
        assertEquals(abcHash, Sha256Verifier.normalizeHexHash("W/\"$abcHash\""))
        assertNull(Sha256Verifier.normalizeHexHash(null))
        assertNull(Sha256Verifier.normalizeHexHash("\"a94a8fe5ccb19ba61c4c0873d391e987982fbbd3\"")) // 40-char SHA-1
        assertNull(Sha256Verifier.normalizeHexHash("zzzz"))
    }

    @Test
    fun `matches hashes in constant time and formats 12-char fingerprint`() {
        val abcHash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertTrue(Sha256Verifier.matches(abcHash, "\"${abcHash.uppercase()}\""))
        assertFalse(Sha256Verifier.matches(abcHash, "0".repeat(64)))
        assertEquals("BA7816BF8F01", Sha256Verifier.shortFingerprint(abcHash))
    }
}
