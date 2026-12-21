package io.github.tebben.kist.core.model

import io.github.tebben.kist.core.model.MemoryMarkdown.Blank
import io.github.tebben.kist.core.model.MemoryMarkdown.LinkTarget
import io.github.tebben.kist.core.model.MemoryMarkdown.ListBlock
import io.github.tebben.kist.core.model.MemoryMarkdown.Marker
import io.github.tebben.kist.core.model.MemoryMarkdown.Paragraph
import io.github.tebben.kist.core.model.MemoryMarkdown.Run
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class MemoryMarkdownTest {

    @Test
    fun `plain note keeps its lines and paragraphs`() {
        val blocks = MemoryMarkdown.parse("Boodschappen\n500 g gehakt\n\nBel Marieke")
        assertEquals(listOf(Paragraph(listOf("Boodschappen", "500 g gehakt")), Blank(1), Paragraph(listOf("Bel Marieke"))), blocks)
    }

    @Test
    fun `every empty line between blocks is counted and stays out of the index`() {
        val text = "\n**Een**\n\n\n\n- twee\n \ndrie\n\n"
        val blocks = MemoryMarkdown.parse(text)
        assertEquals(listOf(3, 1), blocks.filterIsInstance<Blank>().map { it.lines })
        assertEquals(5, blocks.size)
        assertEquals("Een\ntwee\ndrie", MemoryMarkdown.toPlainText(text))
    }

    @Test
    fun `dash star bullet and numbered lines become lists`() {
        val blocks = MemoryMarkdown.parse("Ingrediënten\n- 500 g gehakt\n* 2 tenen knoflook\n• brood\n\n1. Oven op 180 °C\n2) Bak 40 min")
        assertEquals(Paragraph(listOf("Ingrediënten")), blocks[0])
        val bullets = blocks[1] as ListBlock
        assertEquals(listOf("500 g gehakt", "2 tenen knoflook", "brood"), bullets.items.map { it.text })
        assertTrue(bullets.items.all { it.marker == Marker.Bullet })
        assertEquals(Blank(1), blocks[2])
        val steps = blocks[3] as ListBlock
        assertEquals(listOf(Marker.Number(1), Marker.Number(2)), steps.items.map { it.marker })
    }

    @Test
    fun `task items nested items and continuation lines`() {
        val list = MemoryMarkdown.parse("- [ ] melk\n- [x] eieren\n  - vrije uitloop\n    liefst bio").single() as ListBlock
        assertEquals(Marker.Task(false), list.items[0].marker)
        assertEquals(Marker.Task(true), list.items[1].marker)
        assertEquals(1, list.items[2].depth)
        assertEquals("vrije uitloop\nliefst bio", list.items[2].text)
    }

    @Test
    fun `headings quotes rules and code fences`() {
        val blocks = MemoryMarkdown.parse("# Lasagne\n> van oma\n---\n```\nval x = 1\n```")
        assertEquals(MemoryMarkdown.Heading(1, "Lasagne"), blocks[0])
        assertEquals(MemoryMarkdown.Quote(listOf("van oma")), blocks[1])
        assertEquals(MemoryMarkdown.Rule, blocks[2])
        assertEquals(MemoryMarkdown.Code("val x = 1"), blocks[3])
    }

    @Test
    fun `year at line start hashtag and minus temperature stay text`() {
        val blocks = MemoryMarkdown.parse("2026. Goed jaar\n#fiets kopen\n-5 °C vannacht")
        assertEquals(listOf(Paragraph(listOf("2026. Goed jaar", "#fiets kopen", "-5 °C vannacht"))), blocks)
    }

    @Test
    fun `inline bold italic strike code and links`() {
        val runs = MemoryMarkdown.parseInline("**Code** is *4471*, ~~oud~~ `ABC-1` [site](https://ah.nl)")
        assertEquals(
            listOf(
                Run("Code", bold = true),
                Run(" is "),
                Run("4471", italic = true),
                Run(", "),
                Run("oud", strike = true),
                Run(" "),
                Run("ABC-1", code = true),
                Run(" "),
                Run("site", link = LinkTarget.Uri("https://ah.nl"))
            ),
            runs
        )
    }

    @Test
    fun `underscores inside words and lone stars are not emphasis`() {
        val text = "factuur_2026_1234.pdf kost 5 * 3 euro"
        assertEquals(listOf(Run(text)), MemoryMarkdown.parseInline(text))
    }

    @Test
    fun `plain text strips symbols but keeps words`() {
        val md = "# Lasagne\n- **500 g** gehakt\n- [x] [Allerhande](https://ah.nl/r/1)\n> `tip`: _vers_"
        assertEquals("Lasagne\n500 g gehakt\nAllerhande\ntip: vers", MemoryMarkdown.toPlainText(md))
    }

    @Test
    fun `text without markdown is returned as is`() {
        val text = "Bel Marieke om 10:00\nhttps://www.ah.nl"
        assertFalse(MemoryMarkdown.mayContainMarkdown(text))
        assertEquals(text, MemoryMarkdown.toPlainText(text))
        assertEquals(text, MemoryMarkdown.preview(text))
    }

    @Test
    fun `preview keeps list markers`() {
        assertEquals("Boodschappen\n· melk\n[x] eieren\n1. oven aan", MemoryMarkdown.preview("## Boodschappen\n- melk\n- [x] eieren\n1. oven aan"))
    }

    @Test
    fun `linkify finds urls mail phone numbers and dates`() {
        val runs = MemoryMarkdown.richLine(
            "Zie www.ah.nl/r, mail jan@example.nl of bel 06-12345678. Afspraak 2027-01-09 om 10:00 en 3 februari 2027."
        )
        val links = runs.mapNotNull { r -> r.link?.let { r.text to it } }
        assertEquals(
            listOf(
                "www.ah.nl/r" to LinkTarget.Uri("https://www.ah.nl/r"),
                "jan@example.nl" to LinkTarget.Uri("mailto:jan@example.nl"),
                "06-12345678" to LinkTarget.Uri("tel:0612345678"),
                "2027-01-09 om 10:00" to LinkTarget.Date(EventDate(LocalDate.of(2027, 1, 9), LocalTime.of(10, 0))),
                "3 februari 2027" to LinkTarget.Date(EventDate(LocalDate.of(2027, 2, 3)))
            ),
            links
        )
        assertEquals(runs.joinToString("") { it.text }.length, runs.sumOf { it.text.length })
    }

    @Test
    fun `international phone and day-month-year dates`() {
        val links = MemoryMarkdown.richLine("Tel +31 (0)20 123 4567, geldig tot 16-12-2027").mapNotNull { it.link }
        assertEquals(
            listOf(LinkTarget.Uri("tel:+31201234567"), LinkTarget.Date(EventDate(LocalDate.of(2027, 12, 16)))),
            links
        )
    }

    @Test
    fun `order numbers amounts and impossible dates are not links`() {
        val runs = MemoryMarkdown.richLine("Order 12345678901234, € 649,00, 31-02-2027, IBAN NL91ABNA0417164300")
        assertTrue(runs.none { it.link != null })
    }

    @Test
    fun `dates can be left unlinked`() {
        assertTrue(MemoryMarkdown.richLine("op 2027-01-09", dates = false).none { it.link != null })
    }

    @Test
    fun `code and explicit links are not auto linked`() {
        val runs = MemoryMarkdown.richLine("`06-12345678` [bel](tel:0612345678)")
        assertEquals(listOf(Run("06-12345678", code = true), Run(" "), Run("bel", link = LinkTarget.Uri("tel:0612345678"))), runs)
    }

    @Test
    fun `memory codes are tappable however they were typed`() {
        fun ids(text: String) = MemoryMarkdown.richLine(text).mapNotNull { (it.link as? LinkTarget.Memory)?.id }
        assertEquals(listOf(14L, 2L), ids("See MEM·014 and [MEM·002]."))
        assertEquals(listOf(14L, 14L, 14L), ids("MEM 14, MEM-14, **MEM.014**"))
        assertEquals(emptyList<Long>(), ids("REMEM·014, mem 14, MEM 14b, MEM·000, 14 MEM, `MEM·014`"))
        assertEquals(emptyList<Long>(), MemoryMarkdown.richLine("MEM·014", memories = false).mapNotNull { (it.link as? LinkTarget.Memory)?.id })
        assertEquals(
            listOf(Run("Same **as** "), Run("MEM·014", link = LinkTarget.Memory(14))),
            MemoryMarkdown.memoryLinks("Same **as** MEM·014")
        )
    }
}
