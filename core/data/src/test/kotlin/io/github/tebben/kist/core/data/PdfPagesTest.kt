package io.github.tebben.kist.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfPagesTest {

    @Test
    fun `only the scanned pages are read as images, and every page keeps its place`() {
        val layer = listOf("Offerte voor de badkamer, 12 regels", "", "2", "Voorwaarden en handtekening")
        assertEquals(listOf(1, 2), PdfPages.withoutText(layer))
        assertEquals(
            "Offerte voor de badkamer, 12 regels\n\nScan van de tekening\n\n2\n\nVoorwaarden en handtekening",
            PdfPages.merge(layer, mapOf(1 to "Scan van de tekening", 2 to ""))
        )
    }
}
