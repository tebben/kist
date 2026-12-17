package io.github.tebben.kist.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SlotPreviewTest {

    @Test
    fun `short notes read the same as before`() {
        assertEquals("Boodschappen\n· melk\n· eieren", slotPreview("# Boodschappen\n- melk\n- eieren"))
    }

    @Test
    fun `a long note is only read from its start`() {
        val longNote = (1..5_000).joinToString("\n") { "regel $it met wat tekst" }
        val preview = slotPreview(longNote)
        assertTrue(preview.startsWith("regel 1 met wat tekst\nregel 2"))
        assertTrue(preview.length <= 1_200)
        assertTrue(preview.lines().size <= 24)
    }
}
