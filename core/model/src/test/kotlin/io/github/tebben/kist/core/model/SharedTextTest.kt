package io.github.tebben.kist.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedTextTest {

    @Test
    fun `share keeps subject and body once`() {
        assertEquals("Kist docs\nhttps://example.org", SharedText.fromShare("Kist docs", "https://example.org"))
        assertEquals("Read Kist docs now", SharedText.fromShare("Kist docs", "Read Kist docs now"))
        assertEquals("Only subject", SharedText.fromShare("  Only subject ", null))
        assertEquals("Only body", SharedText.fromShare(null, " Only body\n"))
        assertEquals("", SharedText.fromShare(" ", ""))
    }

    @Test
    fun `selection is trimmed and line breaks normalised`() {
        assertEquals("line one\nline two\nline three", SharedText.fromSelection("  line one\r\nline two\rline three \n"))
        assertEquals("", SharedText.fromSelection(null))
        assertEquals("", SharedText.fromSelection("   "))
    }

    @Test
    fun `long selection is capped on a word boundary`() {
        val word = "woord "
        val long = word.repeat(SharedText.MAX_SELECTION_CHARS / word.length + 50)
        val result = SharedText.fromSelection(long)
        assertTrue(result.length <= SharedText.MAX_SELECTION_CHARS + 1)
        assertTrue(result.endsWith("woord…"))
    }

    @Test
    fun `long selection without whitespace is cut hard`() {
        val long = "x".repeat(SharedText.MAX_SELECTION_CHARS + 10)
        val result = SharedText.fromSelection(long)
        assertEquals(SharedText.MAX_SELECTION_CHARS + 1, result.length)
        assertTrue(result.endsWith("…"))
    }
}
