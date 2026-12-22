package io.github.tebben.kist.ui.index

import io.github.tebben.kist.core.engine.EventDateExtractor
import io.github.tebben.kist.core.engine.EventResolver
import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.core.model.Space
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class EntryTextTest {

    private val today = LocalDate.of(2026, 12, 19)

    private fun record(id: Long, text: String, ocr: String? = null, type: MediaType? = null) = MemoryRecord(
        raw = RawMemory(id, "MEM·$id", if (ocr == null) MemoryKind.FACT else MemoryKind.IMAGE, text, null, "2026-12-17T12:00:00", "2026-12-17", "12:00", null),
        derived = DerivedEnrichment(
            memoryId = id, spaceId = 1, ocrText = ocr, summary = null, structuredFacts = null, tags = emptyList(), pipelineVersion = 1,
            modelId = "test", status = EnrichmentStatus.OCR_INDEXED, mediaType = type, eventDates = EventDateExtractor.extract(text)
        ),
        space = Space(1, "INBOX", "Inbox", colorHex = 0xFF62605AL)
    )

    @Test
    fun `an amount with thousands is lifted out whole`() {
        val sofa = record(1, "Bank € 1.299,00 bij Loods 5")
        assertEquals("€ 1299,00", noteAmount(sofa))
        assertEquals("Bank bij Loods 5", rowText(sofa, null, noteAmount(sofa)).title)
    }

    @Test
    fun `what follows the date on the first line is kept`() {
        val dentist = record(1, "Tandarts 2026-12-23, dr. Kuipers\nPas meenemen")
        val shown = rowText(dentist, EventResolver.resolve(dentist, today), null)
        assertEquals("Tandarts", shown.title)
        assertEquals("dr. Kuipers", shown.afterDate)
    }

    @Test
    fun `finding a word does not trip over letters that grow in lower case`() {
        val note = record(1, "Titel\n" + "İ".repeat(60) + " zoekwoord")
        assertNotNull(matchReason(note, EntryText("Titel", null, false), listOf("zoekwoord")))
    }

    @Test
    fun `a receipt saved twice is summed once`() {
        val receipts = listOf(1L, 2L).map {
            val receipt = record(it, "Captured image", "ALBERT HEIJN 1234\nKASSABON\nMELK 1,19\nTOTAAL 1.011,67\nPIN 1.011,67\n2026-12-01", MediaType.RECEIPT)
            receipt.copy(derived = receipt.derived.copy(structuredFacts = "ALBERT HEIJN · € 1011,67"))
        }
        assertEquals(listOf("EUR" to 101_167L), receiptSums(receipts))
    }

    @Test
    fun `the next event is found among everything`() {
        val memories = listOf(record(1, "Vakantie 2027-07-01"), record(2, "Tandarts 2026-12-23"), record(3, "Concert 2026-12-01"))
        assertEquals(2L, nextEventIn(memories, today)?.raw?.id)
        assertNull(nextEventIn(memories.takeLast(1), today))
    }

    @Test
    fun `times are read the way people type them`() {
        listOf("9", "9.00", "09:00", "900").forEach { assertEquals(it, LocalTime.of(9, 0), parseTimeField(it)) }
        listOf("25:00", "9:75", "half tien").forEach { assertNull(it, parseTimeField(it)) }
    }
}
