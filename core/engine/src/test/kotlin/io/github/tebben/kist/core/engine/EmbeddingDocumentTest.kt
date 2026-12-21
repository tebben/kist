package io.github.tebben.kist.core.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class EmbeddingDocumentTest {

    @Test
    fun `typed note is embedded once even when the summary or caption repeats it`() {
        val text = EmbeddingDocument.build(
            EmbeddingDocument.Parts(
                note = "Dinner in Napoli",
                caption = "A plate of spaghetti alle vongole on a terrace.",
                aiSummary = "Dinner in Napoli.",
                tags = listOf("#pasta", "#napoli"),
                location = "NAPOLI, IT"
            )
        )

        assertEquals(1, Regex("(?i)dinner in napoli").findAll(text).count())
        assertEquals(
            "Dinner in Napoli\nA plate of spaghetti alle vongole on a terrace.\n#pasta #napoli\nNAPOLI, IT",
            text
        )
    }

    @Test
    fun `short fields come before long OCR text so the token window keeps them`() {
        val text = EmbeddingDocument.build(
            EmbeddingDocument.Parts(
                note = "Warranty",
                fileName = "bon.jpg",
                receiptFacts = "Coolblue · 2026-07-14 · € 349,00",
                tags = listOf("#receipt"),
                ocrText = "COOLBLUE B.V. ".repeat(200)
            )
        )

        val lines = text.lines()
        assertEquals(listOf("Warranty", "bon.jpg", "Coolblue · 2026-07-14 · € 349,00", "#receipt"), lines.dropLast(1))
        assertEquals(true, lines.last().startsWith("COOLBLUE B.V."))
    }

    @Test
    fun `blank and missing parts are skipped`() {
        assertEquals("Note", EmbeddingDocument.build(EmbeddingDocument.Parts(note = "Note", caption = " ", ocrText = null)))
    }

    @Test
    fun `markdown symbols are dropped before embedding`() {
        val text = EmbeddingDocument.build(
            EmbeddingDocument.Parts(
                note = "## Boodschappen\n- [x] **melk**\n- [ ] [brood](https://ah.nl)",
                aiSummary = "A **grocery** list."
            )
        )
        assertEquals("Boodschappen\nmelk\nbrood\nA grocery list.", text)
    }

    @Test
    fun `a placeholder is left out unless there is nothing else`() {
        assertEquals("IMG_1.jpg\nA red bike", EmbeddingDocument.build(EmbeddingDocument.Parts("Captured image", fileName = "IMG_1.jpg", caption = "A red bike")))
        assertEquals("Captured image", EmbeddingDocument.build(EmbeddingDocument.Parts("Captured image")))
    }
}
