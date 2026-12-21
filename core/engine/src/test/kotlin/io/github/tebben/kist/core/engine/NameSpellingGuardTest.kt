package io.github.tebben.kist.core.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class NameSpellingGuardTest {

    @Test
    fun `restores a Dutch name the model anglicised`() {
        val answer = NameSpellingGuard.restore(
            "Marike's birthday is on 2026-03-14 [MEM·012].",
            listOf("When is Marieke jarig?", "Verjaardag van Marieke: 1988-03-14")
        )
        assertEquals("Marieke's birthday is on 2026-03-14 [MEM·012].", answer)
    }

    @Test
    fun `restores names mid sentence and in all caps`() {
        val sources = listOf("Koffie gedronken met Marieke en Bram in Leiden")
        assertEquals(
            "You had coffee with Marieke and Bram [MEM·003].",
            NameSpellingGuard.restore("You had coffee with Marike and Bram [MEM·003].", sources)
        )
        assertEquals("MARIEKE", NameSpellingGuard.restore("MARIKE", sources))
    }

    @Test
    fun `uses the question spelling when the note typed the name in lowercase`() {
        val answer = NameSpellingGuard.restore(
            "Marike comes on Friday [MEM·004].",
            listOf("What did I note about Marieke?", "marieke komt vrijdag eten")
        )
        assertEquals("Marieke comes on Friday [MEM·004].", answer)
    }

    @Test
    fun `leaves names and words that are in the sources alone`() {
        val sources = listOf("Dinner with Marike and Marieke at Da Michele")
        val text = "Marike and Marieke ate at Da Michele [MEM·014]."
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
    fun `leaves months, weekdays, place names in another language and other people alone`() {
        val sources = listOf("Op 8 januari met Maria naar Berlijn, terug op zondag. In oktober met Jonah.")
        listOf(
            "You went to Berlin with Maria in January.",
            "The trip in October was with Marie.",
            "Jonas was there too on Sunday."
        ).forEach { assertEquals(it, NameSpellingGuard.restore(it, sources)) }
    }

    @Test
    fun `ties between two source names change nothing`() {
        val sources = listOf("Met Marieke en Marijke naar de film")
        assertEquals("Marike went too.", NameSpellingGuard.restore("Marike went too.", sources))
    }

    @Test
    fun `edit distance counts an adjacent swap as one edit`() {
        assertEquals(1, NameSpellingGuard.editDistance("marike", "marieke"))
        assertEquals(2, NameSpellingGuard.editDistance("jansen", "janssens"))
    }
}
