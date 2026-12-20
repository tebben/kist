package io.github.tebben.kist.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PassageExtractorTest {

    @Test
    fun `short text passes through untouched and respects flattenNewlines`() {
        val note = "Line one\n- bullet A\n- bullet B"
        assertEquals(note, PassageExtractor.extract(note, "bullet", maxChars = 200, flattenNewlines = false))
        assertEquals(
            "Line one - bullet A - bullet B",
            PassageExtractor.extract(note, "bullet", maxChars = 200, flattenNewlines = true)
        )
    }

    @Test
    fun `multi-page document selects deep clause over leading boilerplate`() {
        val page1 = "Algemene leveringsvoorwaarden en inleiding. ".repeat(35)
        val page2 = "Montage op het dak dient plaats te vinden volgens NEN voorschriften. ".repeat(20)
        val clause = "Artikel 7 - Garantie omvormer: de fabrieksgarantie op modelcode SP-90421 bedraagt 12 jaar."
        val page3 = "\n\n$clause\n\n" + "Overige slotbepalingen en geschillenregeling. ".repeat(20)
        val fullDoc = page1 + "\n\n" + page2 + page3
        assertTrue(fullDoc.length > 2_500)

        val excerpt = PassageExtractor.extract(
            text = fullDoc,
            query = "garantie omvormer SP-90421",
            maxChars = 600,
            flattenNewlines = true
        )
        assertTrue("Expected excerpt length <= 600, got ${excerpt.length}", excerpt.length <= 600)
        assertTrue("Expected deep clause in excerpt: $excerpt", excerpt.contains("SP-90421"))
        assertTrue("Expected warranty duration in excerpt: $excerpt", excerpt.contains("12 jaar"))
        assertFalse("Should not start with boilerplate only", excerpt.startsWith("Algemene leveringsvoorwaarden"))
    }

    @Test
    fun `accent-folded query matches accented passage`() {
        val padding = "Introductie en programma overzicht van het festivalterrein. ".repeat(35)
        val doc = "$padding\n\nHoofdact op zaterdag is Völker in de grote tent met pastéis kraam daarnaast."
        val excerpt = PassageExtractor.extract(doc, "Volker pasteis", maxChars = 500, flattenNewlines = true)
        assertTrue(excerpt.contains("Völker"))
        assertTrue(excerpt.contains("pastéis"))
        assertTrue(excerpt.length <= 500)
    }

    @Test
    fun `non-adjacent matching passages are joined in document order with ellipsis`() {
        val hit1 = "Alpha section: warranty serial code ZX-101 covers the frame."
        val filler = "Unrelated background paragraph describing routine storage and packaging. ".repeat(35)
        val hit2 = "Omega section: warranty serial code ZX-101 requires annual checkup."
        val doc = "$hit1\n\n$filler\n\n$hit2"

        val excerpt = PassageExtractor.extract(doc, "warranty ZX-101", maxChars = 1_100, flattenNewlines = true)
        assertTrue("Expected ellipsis joiner in: $excerpt", excerpt.contains(PassageExtractor.ELLIPSIS_JOINER))
        val firstPos = excerpt.indexOf("Alpha section")
        val secondPos = excerpt.indexOf("Omega section")
        assertTrue(firstPos in 0 until secondPos)
        assertTrue(excerpt.length <= 1_100)
    }

    @Test
    fun `zero-match query falls back cleanly to leading window`() {
        val doc = "First important sentence about gardening tools and soil. " +
            "Additional text about sheds and watering cans. ".repeat(40)
        val excerpt = PassageExtractor.extract(doc, "quantum physics spaceship", maxChars = 400, flattenNewlines = true)
        assertTrue(excerpt.startsWith("First important sentence"))
        assertTrue(excerpt.length in 350..400)
    }
}
