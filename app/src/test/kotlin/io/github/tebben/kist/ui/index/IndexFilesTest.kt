package io.github.tebben.kist.ui.index

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IndexFilesTest {

    @Test
    fun `counts name photos and files apart`() {
        assertEquals("5 photos", countWords(5, 0))
        assertEquals("1 photo · 1 file", countWords(1, 1))
        assertEquals("2 files", countWords(0, 2))
    }

    @Test
    fun `picking more keeps the first twenty, each once`() {
        assertEquals(listOf(1, 2, 3) to 0, withinLimit(listOf(1, 2), listOf(2, 3)))
        val (kept, left) = withinLimit((1..18).toList(), (18..23).toList())
        assertEquals((1..20).toList(), kept)
        assertEquals(3, left)
        assertNull(overLimitWords(0))
        assertEquals("A memory holds 20 photos and files. The other 3 were left out.", overLimitWords(left))
    }

    @Test
    fun `a moved photo takes the place it is dropped on`() {
        assertEquals(listOf("b", "c", "a", "d"), listOf("a", "b", "c", "d").moved(0, 2))
        assertEquals(listOf("d", "a", "b", "c"), listOf("a", "b", "c", "d").moved(3, 0))
    }
}
