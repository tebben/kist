package io.github.tebben.kist.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchModeTest {

    @Test
    fun `mode key cycles mix, fts, vec and back`() {
        assertEquals(SearchMode.WORDS, SearchMode.MIX.next())
        assertEquals(SearchMode.MEANING, SearchMode.WORDS.next())
        assertEquals(SearchMode.MIX, SearchMode.MEANING.next())
        assertEquals(listOf("MIX", "FTS", "VEC"), SearchMode.entries.map { it.label })
    }
}
