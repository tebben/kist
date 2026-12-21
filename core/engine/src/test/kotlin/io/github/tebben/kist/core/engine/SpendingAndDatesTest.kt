package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.RankedHit
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.core.model.Space
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class SpendingAndDatesTest {

    private val today = LocalDate.of(2026, 12, 16)
    private val inbox = Space(1L, "INBOX", "Inbox", colorHex = 0xFF62605AL)

    private fun receipt(id: Long, store: String, total: String, date: String) = MemoryRecord(
        raw = RawMemory(
            id = id,
            code = "MEM·%03d".format(id),
            kind = MemoryKind.IMAGE,
            rawText = "Captured image",
            mediaRelPath = "media/r$id.jpg",
            capturedAtIso = "${date}T12:00:00",
            capturedDate = date,
            capturedTime = "12:00",
            exifLocation = null
        ),
        derived = DerivedEnrichment(
            memoryId = id,
            spaceId = inbox.id,
            ocrText = "$store\nKASSABON\nMELK 1,19\nBROOD 2,49\nTOTAAL $total\nPIN $total\n$date",
            summary = null,
            structuredFacts = null,
            tags = emptyList(),
            pipelineVersion = 2,
            modelId = "test",
            status = EnrichmentStatus.OCR_INDEXED,
            mediaType = MediaType.RECEIPT
        ),
        space = inbox
    )

    private val receipts = listOf(
        receipt(1, "ALBERT HEIJN 1234", "11,67", "2026-11-02"),
        receipt(2, "ALBERT HEIJN 1234", "23,40", "2026-11-20"),
        receipt(3, "JUMBO DEN HAAG", "8,15", "2026-11-21"),
        receipt(4, "ALBERT HEIJN 1234", "5,00", "2026-12-01")
    )

    private fun spends() = receipts.mapNotNull(SpendingAnalyzer::fromRecord)

    @Test
    fun `sums every receipt of a store in a named month`() {
        val q = SpendingAnalyzer.parse("Hoeveel heb ik in november bij Albert Heijn uitgegeven?", today)!!
        val summary = SpendingAnalyzer.summarize(q, spends())!!
        assertEquals(listOf(1L, 2L), summary.receipts.map { it.record.raw.id })
        assertEquals(mapOf<String?, Long>(null to 3_507L), summary.totals)
        assertEquals("ALBERT HEIJN 1234", summary.storeLabel)
        assertTrue(SpendingAnalyzer.hintLines(summary).first().contains("35,07"))
    }

    @Test
    fun `last month without a store sums all stores`() {
        val q = SpendingAnalyzer.parse("How much did I spend last month?", today)!!
        assertEquals("2026-11", q.period!!.label)
        val summary = SpendingAnalyzer.summarize(q, spends())!!
        assertEquals(3, summary.receipts.size)
        assertEquals(4_322L, summary.totals.values.single())
    }

    @Test
    fun `unscoped price questions fall through to normal retrieval`() {
        assertNull(SpendingAnalyzer.parse("Wanneer heb ik de vaatwasser gekocht?", today))
        val q = SpendingAnalyzer.parse("How much did the dishwasher cost?", today)
        assertTrue(q == null || SpendingAnalyzer.summarize(q, spends()) == null)
    }

    private fun summary(question: String, from: List<MemoryRecord> = receipts) =
        SpendingAnalyzer.parse(question, today)?.let { SpendingAnalyzer.summarize(it, from.mapNotNull(SpendingAnalyzer::fromRecord)) }

    @Test
    fun `a named store without receipts never sums the other stores`() {
        for (q in listOf("Hoeveel heb ik in november bij de Lidl uitgegeven?", "How much did I spend at Lidl in November?")) {
            val s = summary(q)!!
            assertTrue(q, s.receipts.isEmpty())
            assertTrue(SpendingAnalyzer.hintLines(s).single().contains("no receipts found at Lidl in 2026-11"))
        }
        assertEquals(listOf(1L, 2L), summary("Hoeveel heb ik in november bij AH uitgegeven?")!!.receipts.map { it.record.raw.id })
    }

    @Test
    fun `amounts that are not money go to normal retrieval`() {
        listOf(
            "Hoeveel kilometer heb ik deze maand gelopen?", "Hoeveel foto's heb ik deze maand gemaakt?",
            "How much coffee did we drink this year?", "Hoeveel heb ik deze maand geslapen?"
        ).forEach { assertNull(it, summary(it)) }
    }

    @Test
    fun `a topic narrows the sum or leaves it to normal retrieval`() {
        val groceries = receipts[0].copy(raw = receipts[0].raw.copy(rawText = "Boodschappen"))
        val vault = listOf(groceries) + receipts.drop(1)
        val s = summary("Hoeveel heb ik in november uitgegeven aan boodschappen?", vault)!!
        assertEquals(listOf(1L), s.receipts.map { it.record.raw.id })
        assertTrue(SpendingAnalyzer.hintLines(s).first().contains("mentioning \"boodschappen\""))
        assertNull(summary("How much did I pay for the dishwasher in November?", vault))
        assertEquals(3, summary("Hoeveel heb ik in november in totaal betaald?", vault)!!.receipts.size)
    }

    @Test
    fun `month without a year is the latest past occurrence`() {
        assertEquals("2026-03", SpendingAnalyzer.parsePeriod("uitgaven in maart", today)!!.label)
        val january = LocalDate.of(2027, 1, 10)
        assertEquals("2026-12", SpendingAnalyzer.parsePeriod("spent in december", january)!!.label)
        assertEquals("2025", SpendingAnalyzer.parsePeriod("hoeveel in 2025", today)!!.label)
    }

    @Test
    fun `ask pipeline answers with the exact sum and cites receipts beyond top-k`() = runBlocking {
        val source = object : MemorySearchSource {
            override suspend fun searchFtsIds(query: String, spaceId: Long?, limit: Int) = listOf(3L)
            override suspend fun scoreAllVectors(queryVector: FloatArray, spaceId: Long?, limit: Int) =
                emptyList<RankedHit>()
            override suspend fun getRecordsByIds(ids: List<Long>) = receipts.filter { it.raw.id in ids }
            override suspend fun listReceipts(spaceId: Long?) = receipts
        }
        val silentLlm = object : LlmEngine {
            override val modelId = "silent"
            override val isReady = true
            override suspend fun generate(prompt: String, maxTokens: Int) = ""
            override suspend fun describeImage(imagePath: String, prompt: String) = ""
            override suspend fun unload() = Unit
        }
        val pipeline = HybridRecallPipeline(source, LocalHeuristicEmbeddingEngine(), silentLlm)

        val result = pipeline.ask("Hoeveel heb ik vorige maand bij Albert Heijn uitgegeven?", today, topK = 1)

        assertTrue(result.answer, result.answer.startsWith("35,07 across 2 receipts at ALBERT HEIJN 1234 in 2026-11"))
        assertEquals(setOf("MEM·001", "MEM·002"), result.citations.map { it.memoryCode }.toSet())
    }

    @Test
    fun `event dates pair a date with a time on the same line`() {
        val text = "Afspraak tandarts 09-01-2027 om 10:30\nGeldig vanaf 1 januari 2027\nTotaal 11,67"
        assertEquals(
            listOf(EventDate(LocalDate.of(2027, 1, 9), LocalTime.of(10, 30)), EventDate(LocalDate.of(2027, 1, 1))),
            EventDateExtractor.extract(text)
        )
        val upcoming = EventDate.upcoming(EventDateExtractor.extract(text) + EventDate(LocalDate.of(2026, 1, 1)), today)
        assertEquals(LocalDate.of(2027, 1, 1), upcoming.first().date)
        assertEquals("2027-01-09T10:30", upcoming[1].token)
        assertEquals(upcoming[1], EventDate.parse(upcoming[1].token))
    }

    @Test
    fun `paper receipt and emailed PDF of one purchase share an identity`() {
        val paper = ReceiptIdentity.of("COOLBLUE\nKASSABON\nTOTAAL 749,00\n28-11-2026", "2026-11-28")
        val pdf = ReceiptIdentity.of("Coolblue B.V.\nFactuur\nTotaal incl. btw 749,00\nFactuurdatum 28-11-2026", "2026-11-30")
        assertNotNull(paper)
        assertTrue(paper!!.matches(pdf!!))
        val other = ReceiptIdentity.of("MediaMarkt\nTOTAAL 749,00\n28-11-2026", "2026-11-28")!!
        assertFalse(paper.matches(other))
    }
}
