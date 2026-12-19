package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.DateSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DateSuggesterTest {

    private val today = LocalDate.of(2026, 12, 19)

    private fun suggest(
        text: String,
        fileName: String? = null,
        pdfCreated: LocalDate? = null,
        fileModified: LocalDate? = null
    ) = DateSuggester.suggest(text, fileName, pdfCreated, fileModified, today, today, today)

    @Test
    fun `dutch invoice date is read day-first and offers the other reading`() {
        val found = DateSuggester.findInText("Factuurdatum: 02-01-2026").single()
        assertEquals(LocalDate.of(2026, 1, 2), found.date)
        assertEquals(LocalDate.of(2026, 2, 1), found.alternate)
        assertEquals("FACTUURDATUM", found.label)
    }

    @Test
    fun `a date that can only be day-first has no alternate`() {
        val found = DateSuggester.findInText("Datum 14-03-2025").single()
        assertEquals(LocalDate.of(2025, 3, 14), found.date)
        assertNull(found.alternate)
    }

    @Test
    fun `a month-first document reads its unclear dates month-first`() {
        val found = DateSuggester.findInText("Invoice date: 01/25/2025\nShipped 02/01/2025")
        assertEquals(LocalDate.of(2025, 1, 25), found[0].date)
        assertEquals(LocalDate.of(2025, 2, 1), found[1].date)
        assertEquals(LocalDate.of(2025, 1, 2), found[1].alternate)
    }

    @Test
    fun `mixed evidence falls back to day-first`() {
        val found = DateSuggester.findInText("13/01/2025\n01/25/2025\n03/04/2025")
        assertEquals(LocalDate.of(2025, 4, 3), found[2].date)
    }

    @Test
    fun `named months in dutch german and english are exact`() {
        val found = DateSuggester.findInText("14 maart 2025\n3. März 2024\nMarch 5th, 2023\nVr 18 sep 2026")
        assertEquals(
            listOf(LocalDate.of(2025, 3, 14), LocalDate.of(2024, 3, 3), LocalDate.of(2023, 3, 5), LocalDate.of(2026, 9, 18)),
            found.map { it.date }
        )
        assertTrue(found.all { it.alternate == null })
    }

    @Test
    fun `label on the line above is used`() {
        val found = DateSuggester.findInText("Factuurdatum:\n14-03-2025").single()
        assertEquals("FACTUURDATUM", found.label)
    }

    @Test
    fun `invoice date first, then plain dates, then due dates`() {
        val text = """
            Vervaldatum: 28-03-2025
            Geleverd 10-03-2025
            Factuurdatum: 14-03-2025
        """.trimIndent()
        val dates = suggest(text).map { it.date }
        assertEquals(listOf(LocalDate.of(2025, 3, 14), LocalDate.of(2025, 3, 10), LocalDate.of(2025, 3, 28)), dates)
    }

    @Test
    fun `future dates and the current date are not offered`() {
        val dates = suggest("Datum 19-12-2026\nGeldig tot 01-06-2027\nBesteldatum 2025-11-02").map { it.date }
        assertEquals(listOf(LocalDate.of(2025, 11, 2)), dates)
    }

    @Test
    fun `file name and file dates follow text dates and are deduplicated`() {
        val result = suggest(
            text = "Factuurdatum 14-03-2025",
            fileName = "factuur_20250314_tegels.pdf",
            pdfCreated = LocalDate.of(2025, 3, 15),
            fileModified = LocalDate.of(2025, 6, 1)
        )
        assertEquals(listOf(DateSource.LABELLED, DateSource.PDF_CREATED, DateSource.FILE_MODIFIED), result.map { it.source })
    }

    @Test
    fun `file names with dates`() {
        assertEquals(LocalDate.of(2025, 3, 14), DateSuggester.findInFileName("IMG_20250314_101500.jpg"))
        assertEquals(LocalDate.of(2025, 3, 14), DateSuggester.findInFileName("factuur-2025-03-14.pdf"))
        assertEquals(LocalDate.of(2025, 3, 14), DateSuggester.findInFileName("bon 14-03-2025.pdf"))
        assertNull(DateSuggester.findInFileName("factuur-1234567.pdf"))
    }

    @Test
    fun `prices times and phone numbers are not dates`() {
        assertTrue(DateSuggester.findInText("Totaal 12,50\n10:30\nTel 020-1234567\n1.234,56").isEmpty())
    }

    @Test
    fun `pdf creation date from info dictionary hex and xmp`() {
        assertEquals(LocalDate.of(2025, 3, 14), PdfDates.creationDate("<< /Producer (x) /CreationDate (D:20250314101500+01'00') >>"))
        assertEquals(LocalDate.of(2025, 3, 14), PdfDates.creationDate("/CreationDate <443A3230323530333134>"))
        assertEquals(
            LocalDate.of(2025, 3, 14),
            PdfDates.creationDate("/CreationDate <FEFF0044003A00320030003200350030003300310034>")
        )
        assertEquals(LocalDate.of(2025, 3, 14), PdfDates.creationDate("<xmp:CreateDate>2025-03-14T10:15:00+01:00</xmp:CreateDate>"))
        assertNull(PdfDates.creationDate("%PDF-1.7 no info"))
    }
}
