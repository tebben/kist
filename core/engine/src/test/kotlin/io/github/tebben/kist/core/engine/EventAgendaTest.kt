package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.core.model.Space
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class EventAgendaTest {

    private val today = LocalDate.of(2026, 12, 19) // Saturday
    private val home = Space(1L, "HOME", "Home", colorHex = 0xFF2E6F4EL)

    private fun note(id: Long, text: String, saved: String = "2026-12-17") = MemoryRecord(
        raw = RawMemory(
            id = id,
            code = "MEM·%03d".format(id),
            kind = MemoryKind.FACT,
            rawText = text,
            mediaRelPath = null,
            capturedAtIso = "${saved}T10:00:00",
            capturedDate = saved,
            capturedTime = "10:00",
            exifLocation = null
        ),
        derived = DerivedEnrichment(
            memoryId = id,
            spaceId = home.id,
            ocrText = null,
            summary = null,
            structuredFacts = null,
            tags = emptyList(),
            pipelineVersion = 1,
            modelId = "test",
            status = EnrichmentStatus.OCR_INDEXED,
            eventDates = EventDateExtractor.extract(text)
        ),
        space = home
    )

    @Test
    fun `past above today, then tomorrow, next week and months`() {
        val rows = EventAgenda.resolveAll(
            listOf(
                note(1, "Tandarts controle 2026-11-12 10:00"),
                note(2, "zaterdag verjaardag oma"),
                note(3, "Concert 2026-12-20 20:00"),
                note(4, "Call Marieke about Sunday dinner"),
                note(5, "Treinreis 2026-12-22 16:10"),
                note(6, "Festival 15 t/m 17 januari")
            ),
            today
        )
        val sections = EventAgenda.sections(rows, today)
        assertEquals(listOf("NOV 2026", "TODAY", "TOMORROW", "NEXT WEEK", "JAN 2027"), sections.map { it.title })
        // All-day before timed within a day.
        assertEquals(listOf(4L, 3L), sections[2].rows.map { it.record.raw.id })
    }

    @Test
    fun `an empty today bar stays to mark now`() {
        val sections = EventAgenda.sections(EventAgenda.resolveAll(listOf(note(1, "Concert 2027-01-09 20:00")), today), today)
        assertEquals(listOf("TODAY", "JAN 2027"), sections.map { it.title })
    }

    @Test
    fun `two memories of the same event fold into one row`() {
        val rows = EventAgenda.resolveAll(
            listOf(note(1, "Concert Lucas Meijer 2026-12-21 20:00"), note(2, "Tickets Lucas Meijer Paard 2026-12-21 20:00")),
            today
        )
        assertEquals(1, rows.size)
        assertEquals(2, rows.single().copies)
    }
}
