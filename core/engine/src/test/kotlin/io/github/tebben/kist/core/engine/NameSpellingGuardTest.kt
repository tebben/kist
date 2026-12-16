package io.github.tebben.kist.core.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class NameSpellingGuardTest {

    @Test
    fun `restores a Dutch name the model anglicised`() {
        val answer = NameSpellingGuard.restore(
            "Marlene's birthday is on 2026-03-14 [MEM·012].",
            listOf("When is Marleen jarig?", "Verjaardag van Marleen: 1988-03-14")
        )
        assertEquals("Marleen's birthday is on 2026-03-14 [MEM·012].", answer)
    }

    @Test
    fun `restores names mid sentence and in all caps`() {
        val sources = listOf("Koffie gedronken met Marleen en Joost in Utrecht")
        assertEquals(
            "You had coffee with Marleen and Joost [MEM·003].",
            NameSpellingGuard.restore("You had coffee with Marlene and Joost [MEM·003].", sources)
        )
        assertEquals("MARLEEN", NameSpellingGuard.restore("MARLENE", sources))
    }

    @Test
    fun `uses the question spelling when the note typed the name in lowercase`() {
        val answer = NameSpellingGuard.restore(
            "Marlene comes on Friday [MEM·004].",
            listOf("What did I note about Marleen?", "marleen komt vrijdag eten")
        )
        assertEquals("Marleen comes on Friday [MEM·004].", answer)
    }

    @Test
    fun `leaves names and words that are in the sources alone`() {
        val sources = listOf("Dinner with Marlene and Marleen at Da Michele")
        val text = "Marlene and Marleen ate at Da Michele [MEM·014]."
        assertEquals(text, NameSpellingGuard.restore(text, sources))
    }

    @Test
    fun `does not touch ordinary words, inflections or short words`() {
        val sources = listOf("Diner met Thea. Op dinsdagen naar de Markten in Gouda.")
        listOf(
            "Dinner was with Thea [MEM·001].", // sentence-initial common word vs sentence-initial Dutch word
            "Then you went to Gouda [MEM·001].", // too short to correct
            "On Tuesdays you visit the Markt [MEM·001]." // prefix of a source word: inflection, not a typo
        ).forEach { assertEquals(it, NameSpellingGuard.restore(it, sources)) }
    }

    @Test
    fun `ties between two source names change nothing`() {
        val sources = listOf("Met Marleen en Marline naar de film")
        assertEquals("Marlene went too.", NameSpellingGuard.restore("Marlene went too.", sources))
    }

    @Test
    fun `edit distance counts an adjacent swap as one edit`() {
        assertEquals(1, NameSpellingGuard.editDistance("marlene", "marleen"))
        assertEquals(2, NameSpellingGuard.editDistance("jansen", "janssens"))
    }
}
