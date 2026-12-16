package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.HybridRanker
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.QueryTokenizer
import io.github.tebben.kist.core.model.RankedHit
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.core.model.Space
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CanonicalRecallEvalTest {

    private val embedder = LocalHeuristicEmbeddingEngine()
    private val today = LocalDate.of(2026, 12, 16)

    @Test
    fun `canonical personal memory queries retrieve and cite exact sources`() = runBlocking {
        val records = canonicalVault()
        val vectors = records.associate { it.raw.id to embedder.embedDocument(searchableText(it)) }
        val searchSource = InMemorySearchSource(records, vectors)
        val pipeline = HybridRecallPipeline(searchSource, embedder, StubLlmEngine())

        val napoli = pipeline.ask("What pasta dish did we eat in Napoli and at what restaurant?", today)
        assertTrue(napoli.answer.contains("vongole", ignoreCase = true))
        assertTrue(napoli.answer.contains("Da Michele"))
        assertEquals(14L, napoli.citations.first().memoryId)

        val dishwasher = pipeline.ask("When did we buy our dishwasher and what type and model is it?", today)
        assertTrue(dishwasher.answer.contains("SN65ZX49CE"))
        assertTrue(dishwasher.answer.contains("2026-03-14"))
        assertEquals(11L, dishwasher.citations.first().memoryId)

        val birthday = pipeline.ask("When is my mom's birthday and what will be her age?", today)
        assertTrue(birthday.usedDateMath)
        assertTrue(birthday.answer.contains("1964-05-12"))
        assertTrue(birthday.answer.contains("63"))
        assertEquals(8L, birthday.citations.first().memoryId)

        val vacation = pipeline.ask("Who was talking about Matera to visit on our next vacation?", today)
        assertTrue(vacation.answer.contains("Lukas"))
        assertEquals(5L, vacation.citations.first().memoryId)
    }

    @Test
    fun `follow-up question keeps the previous memory and sends recent turns to the model`() = runBlocking {
        val records = canonicalVault()
        val vectors = records.associate { it.raw.id to embedder.embedDocument(searchableText(it)) }
        val prompts = mutableListOf<String>()
        val recording = object : LlmEngine by StubLlmEngine() {
            override suspend fun generate(prompt: String, maxTokens: Int): String {
                prompts += prompt
                return StubLlmEngine().generate(prompt, maxTokens)
            }

            override suspend fun generateInteractive(prompt: String, maxTokens: Int, onPartial: (String) -> Unit) =
                generate(prompt, maxTokens).also(onPartial)
        }
        val pipeline = HybridRecallPipeline(InMemorySearchSource(records, vectors), embedder, recording)

        val first = pipeline.ask("When did we buy our dishwasher and what type and model is it?", today)
        assertEquals(11L, first.citations.first().memoryId)
        assertTrue(GroundedPromptBuilder.CONVERSATION_HEADER !in prompts.last())

        val history = listOf(ConversationTurn(first.question, first.answer, first.citations.map { it.memoryId }))
        val followUp = pipeline.ask("And where was that?", today, history = history)
        assertEquals(11L, followUp.citations.first().memoryId)
        val prompt = prompts.last()
        assertTrue(prompt.contains(GroundedPromptBuilder.CONVERSATION_HEADER))
        assertTrue(prompt.contains("User: When did we buy our dishwasher"))
        assertTrue(prompt.contains(GroundedPromptBuilder.NAME_RULE))
        assertTrue(prompt.trimEnd().endsWith("Question: And where was that?\nAnswer:"))

        // A new topic in the same conversation is searched on its own words.
        val vacation = pipeline.ask("Who was talking about Matera to visit on our next vacation?", today, history = history)
        assertEquals(5L, vacation.citations.first().memoryId)
    }

    @Test
    fun `receipt ocr structured facts support hybrid recall citation and details`() = runBlocking {
        val rawOcr = """
            COOLBLUE B.V.
            Weena 664
            Datum: 14-03-2026
            SIEMENS SN65ZX49CE Dishwasher
            TOTAAL EUR 649,00
            2 jaar garantie
        """.trimIndent()
        val structured = ReceiptFactExtractor.buildReceiptStructuredFacts(rawOcr, "2026-12-16")
        val ocrRecord = record(
            id = 21L,
            kind = MemoryKind.RECEIPT,
            space = homeSpace,
            rawText = "Captured receipt",
            date = "2026-12-16",
            time = "10:00",
            ocr = rawOcr,
            facts = structured,
            tags = listOf("#receipt", "#home")
        )
        val records = canonicalVault().filter { it.raw.id != 11L } + ocrRecord
        val vectors = records.associate { it.raw.id to embedder.embedDocument(searchableText(it)) }
        val pipeline = HybridRecallPipeline(InMemorySearchSource(records, vectors), embedder, StubLlmEngine())

        val result = pipeline.ask("When did we buy our dishwasher and what model is it?", today)
        assertTrue(result.answer.contains("SN65ZX49CE"))
        assertTrue(result.answer.contains("2026-03-14"))
        assertTrue(result.answer.contains("€ 649,00") || result.answer.contains("649,00"))
        assertEquals(21L, result.citations.first().memoryId)
    }

    private fun searchableText(r: MemoryRecord): String = listOfNotNull(
        r.raw.rawText,
        r.derived.ocrText,
        r.derived.summary,
        r.derived.structuredFacts,
        r.derived.tags.joinToString(" "),
        r.raw.exifLocation
    ).joinToString(" ")

    private val travelSpace = Space(1L, "TRAVEL", "Travel & Food", colorHex = 0xFFE84C1EL)
    private val homeSpace = Space(2L, "HOME", "Home & Gear", colorHex = 0xFF2B5B84L)
    private val familySpace = Space(3L, "FAMILY", "Family", colorHex = 0xFF2E6F4EL)
    private val ideasSpace = Space(4L, "IDEAS", "Ideas", colorHex = 0xFFB58318L)

    private fun canonicalVault(): List<MemoryRecord> = listOf(
        record(
            id = 14L,
            kind = MemoryKind.PHOTO,
            space = travelSpace,
            rawText = "Ate at Da Michele in Napoli — had the spaghetti alle vongole, easily the best pasta of the trip.",
            date = "2026-07-14",
            time = "20:15",
            location = "NAPOLI, IT",
            facts = "Da Michele · Napoli, IT · spaghetti alle vongole",
            tags = listOf("#napoli", "#pasta", "#dinner")
        ),
        record(
            id = 11L,
            kind = MemoryKind.RECEIPT,
            space = homeSpace,
            rawText = "Dishwasher receipt from Coolblue.",
            date = "2026-03-14",
            time = "14:30",
            ocr = "COOLBLUE · SIEMENS SN65ZX49CE · EUR 649,00 · 2026-03-14 · 2Y WARRANTY",
            facts = "Siemens SN65ZX49CE · € 649,00 · Coolblue",
            tags = listOf("#dishwasher", "#receipt", "#warranty")
        ),
        record(
            id = 8L,
            kind = MemoryKind.FACT,
            space = familySpace,
            rawText = "Mom was born on 1964-05-12. Dad was born on 1961-11-03.",
            date = "2026-02-08",
            time = "09:12",
            facts = "mom_dob: 1964-05-12 · dad_dob: 1961-11-03",
            tags = listOf("#family", "#birthdays")
        ),
        record(
            id = 5L,
            kind = MemoryKind.FACT,
            space = ideasSpace,
            rawText = "Lukas recommended visiting Matera and Puglia on our next summer trip.",
            date = "2026-06-21",
            time = "18:45",
            facts = "Lukas · Matera & Puglia vacation tip",
            tags = listOf("#vacation", "#italy", "#lukas")
        )
    )

    private fun record(
        id: Long,
        kind: MemoryKind,
        space: Space,
        rawText: String,
        date: String,
        time: String,
        location: String? = null,
        ocr: String? = null,
        facts: String? = null,
        tags: List<String> = emptyList()
    ): MemoryRecord = MemoryRecord(
        raw = RawMemory(
            id = id,
            code = "MEM·${id.toString().padStart(3, '0')}",
            kind = kind,
            rawText = rawText,
            mediaRelPath = null,
            capturedAtIso = "${date}T${time}:00",
            capturedDate = date,
            capturedTime = time,
            exifLocation = location
        ),
        derived = DerivedEnrichment(
            memoryId = id,
            spaceId = space.id,
            ocrText = ocr,
            summary = null,
            structuredFacts = facts,
            tags = tags,
            pipelineVersion = 1,
            modelId = "test",
            status = if (ocr != null) EnrichmentStatus.OCR_INDEXED else EnrichmentStatus.INDEXED
        ),
        space = space
    )

    private inner class InMemorySearchSource(
        private val records: List<MemoryRecord>,
        private val vectors: Map<Long, FloatArray>
    ) : MemorySearchSource {

        override suspend fun searchFtsIds(query: String, spaceId: Long?, limit: Int): List<Long> {
            val terms = QueryTokenizer.contentTerms(query, minLength = 2).distinct()
            return records
                .filter { spaceId == null || it.space.id == spaceId }
                .map { rec ->
                    val hay = searchableText(rec).lowercase()
                    rec.raw.id to terms.count { it in hay }
                }
                .filter { it.second > 0 }
                .sortedByDescending { it.second }
                .take(limit)
                .map { it.first }
        }

        override suspend fun scoreAllVectors(
            queryVector: FloatArray,
            spaceId: Long?,
            limit: Int
        ): List<RankedHit> = records
            .filter { spaceId == null || it.space.id == spaceId }
            .map { rec ->
                RankedHit(
                    memoryId = rec.raw.id,
                    score = HybridRanker.cosineSimilarity(queryVector, vectors.getValue(rec.raw.id)).toDouble()
                )
            }
            .sortedByDescending { it.score }
            .take(limit)

        override suspend fun getRecordsByIds(ids: List<Long>): List<MemoryRecord> =
            records.filter { it.raw.id in ids }
    }
}
