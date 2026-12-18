package io.github.tebben.kist.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiSummaryTextTest {

    private val dutchCaption =
        "Een computermonitor toont een spelinterface met een kaart en gebruikersinterface elementen."
    private val dutchSummary =
        "De foto toont een spelinterface op een computermonitor met een kaart en gebruikersinterface elementen."

    @Test
    fun `reworded Dutch caption counts as a paraphrase`() {
        assertTrue(AiSummaryText.paraphrases(dutchSummary, dutchCaption))
    }

    @Test
    fun `reworded English caption counts as a paraphrase`() {
        assertTrue(
            AiSummaryText.paraphrases(
                "The photo shows a plate of spaghetti alle vongole served on a terrace.",
                "A plate of spaghetti alle vongole on a terrace."
            )
        )
    }

    @Test
    fun `summary that adds facts is kept`() {
        assertFalse(
            AiSummaryText.paraphrases(
                "Playing World of Warcraft on a ROG Ally with Matthijs, both level 16.",
                "A handheld console shows a game map with interface elements."
            )
        )
    }

    @Test
    fun `summary that adds a number is kept`() {
        assertFalse(
            AiSummaryText.paraphrases(
                "A game interface with a map on a monitor at level 16.",
                "A monitor shows a game interface with a map."
            )
        )
    }

    @Test
    fun `join drops a summary that rewords the caption`() {
        assertEquals(dutchCaption, AiSummaryText.join(dutchCaption, dutchSummary))
        assertEquals("Caption here. · Something else entirely new.", AiSummaryText.join("Caption here.", "Something else entirely new."))
        assertNull(AiSummaryText.join(" ", null))
    }

    @Test
    fun `collapse cleans rows stored before the check`() {
        assertEquals(dutchCaption, AiSummaryText.collapse("$dutchCaption · $dutchSummary"))
        val distinct = "A receipt from Albert Heijn. · Groceries for the weekend barbecue."
        assertEquals(distinct, AiSummaryText.collapse(distinct))
        assertEquals("Single line", AiSummaryText.collapse("Single line"))
    }
}
