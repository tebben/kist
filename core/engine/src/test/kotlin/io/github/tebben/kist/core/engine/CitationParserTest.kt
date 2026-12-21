package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.core.model.Space
import org.junit.Assert.assertEquals
import org.junit.Test

class CitationParserTest {

    private val travelSpace = Space(id = 10L, code = "TRAVEL", name = "Travel & Food", colorHex = 0xFFE84C1EL)

    @Test
    fun `extracts ordered unique memory citations and maps to candidate cards`() {
        val candidates = listOf(
            sampleRecord(14, "MEM·014", "Da Michele · Napoli, IT"),
            sampleRecord(8, "MEM·008", "mom_dob: 1964-05-12")
        )
        val answer = "You had spaghetti alle vongole at Da Michele [MEM·014] after checking [MEM·008] and [MEM·014]."

        assertEquals(listOf(14L, 8L), CitationParser.extractCitedIds(answer))
        val resolved = CitationParser.resolveCitations(answer, candidates)
        assertEquals(listOf("MEM·014", "MEM·008"), resolved.map { it.memoryCode })
    }

    @Test
    fun `source title is the note itself, receipt facts only for receipts`() {
        val note = sampleRecord(2, "MEM·002", facts = null, rawText = "# Lasagne\n\n_4 personen_, oven op 180")
        assertEquals("Lasagne 4 personen, oven op 180", CitationParser.buildEvidenceTitle(note))

        val photo = sampleRecord(3, "MEM·003", facts = null, rawText = "Captured photo", ocr = "MENU\nDA MICHELE")
        assertEquals("MENU DA MICHELE", CitationParser.buildEvidenceTitle(photo))

        val receipt = sampleRecord(
            4, "MEM·004", facts = "Albert Heijn · € 23,47 · 2026-12-16",
            rawText = "Captured receipt", kind = MemoryKind.RECEIPT
        )
        assertEquals("Albert Heijn · € 23,47 · 2026-12-16", CitationParser.buildEvidenceTitle(receipt))
    }

    private fun sampleRecord(
        id: Long,
        code: String,
        facts: String?,
        rawText: String = "Sample memory $id",
        ocr: String? = null,
        kind: MemoryKind = MemoryKind.FACT
    ): MemoryRecord = MemoryRecord(
        raw = RawMemory(
            id = id,
            code = code,
            kind = kind,
            rawText = rawText,
            mediaRelPath = null,
            capturedAtIso = "2026-07-14T20:15:00",
            capturedDate = "2026-07-14",
            capturedTime = "20:15",
            exifLocation = null
        ),
        derived = DerivedEnrichment(
            memoryId = id,
            spaceId = travelSpace.id,
            ocrText = ocr,
            summary = null,
            structuredFacts = facts,
            tags = emptyList(),
            pipelineVersion = 1,
            modelId = "test",
            status = EnrichmentStatus.INDEXED
        ),
        space = travelSpace
    )

    @Test
    fun `normalizes the citation forms small models write and leaves prose alone`() {
        mapOf(
            "Met Lotte [MEM·002, MEM·005]." to "Met Lotte [MEM·002] [MEM·005].",
            "Zie [MEM·002, 005] en [MEM·7 en MEM·8]." to "Zie [MEM·002] [MEM·005] en [MEM·007] [MEM·008].",
            "Bij Lidl (MEM·004)." to "Bij Lidl [MEM·004].",
            "See [MEM.004], [MEM 5] and [MEM004]." to "See [MEM·004], [MEM·005] and [MEM·004].",
            "Volgens MEM·004 was het 14,48." to "Volgens [MEM·004] was het 14,48.",
            "Al goed [MEM·014]" to "Al goed [MEM·014]"
        ).forEach { (written, expected) -> assertEquals(expected, CitationParser.normalize(written)) }
        listOf("Bon (uit MEM·004 van maart 2026)", "Code (4471) en [notitie]", "The memory (14 March)").forEach {
            val out = CitationParser.normalize(it)
            assertEquals(it.replace("MEM·004", "[MEM·004]"), out)
        }
    }

    @Test
    fun `an answer without citations has no sources`() {
        val candidates = listOf(sampleRecord(14, "MEM·014", null))
        assertEquals(emptyList<Any>(), CitationParser.resolveCitations("Your notes don't say when it expires.", candidates))
    }

    @Test
    fun `finds citation spans with ranges including repeated stamps`() {
        val text = "Da Michele [MEM·014], vongole [#14] and Lukas [MEM·005]."
        val spans = CitationParser.findCitationSpans(text)
        assertEquals(listOf(14L, 14L, 5L), spans.map { it.memoryId })
        assertEquals("[MEM·014]", text.substring(spans[0].range))
        assertEquals("[#14]", text.substring(spans[1].range))
        assertEquals("[MEM·005]", text.substring(spans[2].range))
    }
}
