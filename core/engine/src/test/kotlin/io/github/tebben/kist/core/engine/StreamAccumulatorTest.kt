package io.github.tebben.kist.core.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class StreamAccumulatorTest {

    private fun join(vararg chunks: String): String =
        StringBuilder().also { sb -> chunks.forEach { StreamAccumulator.append(sb, it) } }.toString()

    @Test
    fun `deltas are concatenated`() {
        assertEquals("Je tandarts is dinsdag.", join("Je ", "tandarts ", "is ", "dinsdag."))
    }

    @Test
    fun `cumulative chunks are not doubled`() {
        assertEquals("Je tandarts is dinsdag.", join("Je", "Je tandarts", "Je tandarts is dinsdag."))
    }

    @Test
    fun `empty chunks are ignored`() {
        assertEquals("ok", join("", "ok", ""))
    }
}
