package io.github.tebben.kist.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LlmEnrichmentParserTest {

    private val spaces = setOf("HOME", "CYCLING", "TRAVEL")

    @Test
    fun `parses plain summary tags and space lines`() {
        val parsed = LlmEnrichmentParser.parseEnrichment(
            raw = """
                SUMMARY: Bought a Siemens SN65ZX49CE dishwasher at Coolblue for € 649,00.
                TAGS: dishwasher, appliances, warranty
                SPACE: HOME
            """.trimIndent(),
            allowedSpaceCodes = spaces
        )
        assertEquals("Bought a Siemens SN65ZX49CE dishwasher at Coolblue for € 649,00.", parsed.summary)
        assertEquals(listOf("#dishwasher", "#appliances", "#warranty"), parsed.tags)
        assertEquals("HOME", parsed.spaceCode)
    }

    @Test
    fun `tolerates markdown bold labels fences thinking blocks and casing`() {
        val parsed = LlmEnrichmentParser.parseEnrichment(
            raw = """
                <think>The user cycles a lot.</think>
                ```
                **Summary:** Gravel ride route near Utrecht.
                * **Tags**: #Gravel Bike; Route Planning | strava
                - space: `cycling`.
                ```
            """.trimIndent(),
            allowedSpaceCodes = spaces
        )
        assertEquals("Gravel ride route near Utrecht.", parsed.summary)
        assertEquals(listOf("#gravel-bike", "#route-planning", "#strava"), parsed.tags)
        assertEquals("CYCLING", parsed.spaceCode)
    }

    @Test
    fun `rejects hallucinated or none spaces and none summaries`() {
        val parsed = LlmEnrichmentParser.parseEnrichment(
            raw = "SUMMARY: none\nTAGS: none, x\nSPACE: GROCERIES",
            allowedSpaceCodes = spaces
        )
        assertNull(parsed.summary)
        assertEquals(emptyList<String>(), parsed.tags)
        assertNull(parsed.spaceCode)
        assertNull(LlmEnrichmentParser.matchSpaceCode("NONE", spaces))
        assertNull(LlmEnrichmentParser.matchSpaceCode("Inbox", spaces + "INBOX"))
    }

    @Test
    fun `caps tag count and keeps unicode letters`() {
        val tags = LlmEnrichmentParser.sanitizeTags("één, café, a, b1, c2, d3, e4, f5, g6")
        assertEquals(LlmEnrichmentParser.MAX_TAGS, tags.size)
        assertEquals("#één", tags[0])
        assertEquals("#café", tags[1])
    }

    @Test
    fun `cleans echoed answer labels and control tokens`() {
        assertEquals(
            "Mom was born on 1964-05-12 [MEM·008].",
            LlmEnrichmentParser.cleanModelText("<start_of_turn>model\n**Answer:** Mom was born on 1964-05-12 [MEM·008].<end_of_turn>")
        )
    }

    @Test
    fun `caption takes first meaningful line and strips labels`() {
        assertEquals(
            "A wood-fired oven pizzeria in Napoli at night.",
            LlmEnrichmentParser.cleanCaption("\n\nCaption: A wood-fired oven pizzeria in Napoli at night.\nExtra line")
        )
        assertNull(LlmEnrichmentParser.cleanCaption("   \n  "))
    }

    @Test
    fun `summary and caption lose stray markdown`() {
        val parsed = LlmEnrichmentParser.parseEnrichment("SUMMARY: Receipt from **Albert Heijn** for `€ 42,18`.\nTAGS: food", emptySet())
        assertEquals("Receipt from Albert Heijn for € 42,18.", parsed.summary)
        assertEquals("A red bike.", LlmEnrichmentParser.cleanCaption("A _red_ bike."))
    }
}
