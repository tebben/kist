package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.RankedHit
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.core.model.Space
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class GroundedSynthesisTest {

    private val today = LocalDate.of(2026, 12, 16)
    private val travel = Space(3L, "TRAVEL", "Travel", colorHex = 0xFF2E6F4EL)

    private fun record(
        id: Long,
        rawText: String,
        status: EnrichmentStatus,
        summary: String? = null,
        ocr: String? = null,
        editedText: String? = null
    ) = MemoryRecord(
        raw = RawMemory(
            id = id,
            code = "MEM·%03d".format(id),
            kind = MemoryKind.PHOTO,
            rawText = rawText,
            mediaRelPath = null,
            capturedAtIso = "2026-07-14T20:15:00",
            capturedDate = "2026-07-14",
            capturedTime = "20:15",
            exifLocation = "NAPOLI, IT",
            editedText = editedText
        ),
        derived = DerivedEnrichment(
            memoryId = id,
            spaceId = travel.id,
            ocrText = ocr,
            summary = summary,
            structuredFacts = null,
            tags = emptyList(),
            pipelineVersion = 1,
            modelId = "test",
            status = status
        ),
        space = travel
    )

    @Test
    fun `prompt includes AI summaries only for LLM-enriched records and caps OCR`() {
        val captioned = record(14, "Captured photo", EnrichmentStatus.LLM_INDEXED, summary = "Spaghetti alle vongole at Da Michele.")
        val deterministic = record(15, "Ferry ticket", EnrichmentStatus.OCR_INDEXED, summary = "Ferry ticket · OCR: ...", ocr = "A\n".repeat(2_000))

        val prompt = GroundedPromptBuilder.buildPrompt("What did we eat?", today, listOf(captioned, deterministic))

        assertTrue(prompt.contains("AI summary: Spaghetti alle vongole at Da Michele."))
        assertFalse(prompt.contains("AI summary: Ferry ticket"))
        val ocrLine = prompt.lines().single { it.startsWith("OCR: ") }
        val ocrValue = ocrLine.removePrefix("OCR: ")
        assertTrue(
            "expected OCR length near ${GroundedPromptBuilder.MAX_OCR_CHARS_PER_RECORD}, got ${ocrValue.length}",
            ocrValue.length in (GroundedPromptBuilder.MAX_OCR_CHARS_PER_RECORD - 40)..GroundedPromptBuilder.MAX_OCR_CHARS_PER_RECORD
        )
    }

    @Test
    fun `prompt grounds on the user edit instead of the original capture`() {
        val edited = record(14, "Dinner at Da Mchele", EnrichmentStatus.INDEXED, editedText = "Dinner at Da Michele, Napoli")

        val prompt = GroundedPromptBuilder.buildPrompt("Where did we eat?", today, listOf(edited))

        assertTrue(prompt.contains("Raw: Dinner at Da Michele, Napoli"))
        assertFalse(prompt.contains("Da Mchele"))
    }

    @Test
    fun `ask cleans model output and falls back to extractive answer when blank`() = runBlocking {
        val rec = record(14, "Dinner at Da Michele, Napoli", EnrichmentStatus.INDEXED)
        val source = object : MemorySearchSource {
            override suspend fun searchFtsIds(query: String, spaceId: Long?, limit: Int) = listOf(14L)
            override suspend fun scoreAllVectors(queryVector: FloatArray, spaceId: Long?, limit: Int) =
                listOf(RankedHit(14L, 0.9))
            override suspend fun getRecordsByIds(ids: List<Long>) = listOf(rec)
        }
        var reply = "<think>check archive</think>**Answer:** You ate at Da Michele [MEM·014]."
        val llm = object : LlmEngine {
            override val modelId = ModelCatalog.GEMMA_4_E4B_ID
            override val isReady = true
            override suspend fun generate(prompt: String, maxTokens: Int) = reply
            override suspend fun describeImage(imagePath: String, prompt: String) = ""
            override suspend fun unload() = Unit
        }
        val pipeline = HybridRecallPipeline(source, LocalHeuristicEmbeddingEngine(), llm)

        val clean = pipeline.ask("Where did we eat in Napoli?", today)
        assertEquals("You ate at Da Michele [MEM·014].", clean.answer)
        assertEquals(ModelCatalog.GEMMA_4_E4B_ID, clean.usedModelId)
        assertEquals(14L, clean.citations.single().memoryId)

        reply = "<think>nothing useful</think>"
        val fallback = pipeline.ask("Where did we eat in Napoli?", today)
        assertTrue(fallback.answer.contains("Da Michele"))
        assertTrue(fallback.answer.endsWith("[MEM·014]"))
    }

    @Test
    fun `ask streams cleaned partial answers before the final one`() = runBlocking {
        val rec = record(14, "Dinner at Da Michele, Napoli", EnrichmentStatus.INDEXED)
        val source = object : MemorySearchSource {
            override suspend fun searchFtsIds(query: String, spaceId: Long?, limit: Int) = listOf(14L)
            override suspend fun scoreAllVectors(queryVector: FloatArray, spaceId: Long?, limit: Int) =
                listOf(RankedHit(14L, 0.9))
            override suspend fun getRecordsByIds(ids: List<Long>) = listOf(rec)
        }
        var plainGenerateCalls = 0
        val llm = object : LlmEngine {
            override val modelId = ModelCatalog.GEMMA_4_E2B_ID
            override val isReady = true
            override suspend fun generate(prompt: String, maxTokens: Int): String {
                plainGenerateCalls++
                return ""
            }
            override suspend fun generateInteractive(
                prompt: String,
                maxTokens: Int,
                imagePaths: List<String>,
                systemPrompt: String?,
                onPartial: (String) -> Unit
            ): String {
                val sb = StringBuilder()
                listOf("**Answer:** You ate ", "at Da Michele ", "[MEM·014].").forEach {
                    StreamAccumulator.append(sb, it)
                    onPartial(sb.toString())
                }
                return sb.toString()
            }
            override suspend fun describeImage(imagePath: String, prompt: String) = ""
            override suspend fun unload() = Unit
        }
        val partials = mutableListOf<String>()

        val result = HybridRecallPipeline(source, LocalHeuristicEmbeddingEngine(), llm)
            .ask("Where did we eat in Napoli?", today, onPartialAnswer = { partials += it })

        assertEquals(listOf("You ate", "You ate at Da Michele", "You ate at Da Michele [MEM·014]."), partials)
        assertEquals("You ate at Da Michele [MEM·014].", result.answer)
        assertEquals(0, plainGenerateCalls)
    }

    @Test
    fun `ask reports retrieving, loading and generating stages for a cold model`() = runBlocking {
        val rec = record(14, "Dinner at Da Michele, Napoli", EnrichmentStatus.INDEXED)
        val source = object : MemorySearchSource {
            override suspend fun searchFtsIds(query: String, spaceId: Long?, limit: Int) = listOf(14L)
            override suspend fun scoreAllVectors(queryVector: FloatArray, spaceId: Long?, limit: Int) =
                listOf(RankedHit(14L, 0.9))
            override suspend fun getRecordsByIds(ids: List<Long>) = listOf(rec)
        }
        var loaded = false
        var warmUps = 0
        val llm = object : LlmEngine {
            override val modelId get() = if (loaded) ModelCatalog.GEMMA_4_E2B_ID else "extractive-local-stub"
            override val targetModelId = ModelCatalog.GEMMA_4_E2B_ID
            override val isReady = true
            override val isWarm get() = loaded
            override suspend fun warmUp() { warmUps++; loaded = true }
            override suspend fun generate(prompt: String, maxTokens: Int) = "Da Michele [MEM·014]."
            override suspend fun describeImage(imagePath: String, prompt: String) = ""
            override suspend fun unload() = Unit
        }
        val pipeline = HybridRecallPipeline(source, LocalHeuristicEmbeddingEngine(), llm)

        val cold = mutableListOf<AskProgress>()
        pipeline.ask("Where did we eat?", today, onProgress = { cold += it })
        assertEquals(
            listOf(
                AskProgress.Retrieving,
                AskProgress.LoadingModel(ModelCatalog.GEMMA_4_E2B_ID),
                AskProgress.Generating(ModelCatalog.GEMMA_4_E2B_ID)
            ),
            cold
        )

        val warm = mutableListOf<AskProgress>()
        pipeline.ask("Where did we eat?", today, onProgress = { warm += it })
        assertEquals(listOf(AskProgress.Retrieving, AskProgress.Generating(ModelCatalog.GEMMA_4_E2B_ID)), warm)
        assertEquals(1, warmUps)
    }

    @Test
    fun `ask keeps the archive spelling of names the model changed`() = runBlocking {
        val rec = record(12, "Etentje met Marieke bij Da Michele", EnrichmentStatus.LLM_INDEXED, summary = "Dinner with Marike.")
        val source = object : MemorySearchSource {
            override suspend fun searchFtsIds(query: String, spaceId: Long?, limit: Int) = listOf(12L)
            override suspend fun scoreAllVectors(queryVector: FloatArray, spaceId: Long?, limit: Int) =
                listOf(RankedHit(12L, 0.9))
            override suspend fun getRecordsByIds(ids: List<Long>) = listOf(rec)
        }
        val llm = object : LlmEngine {
            override val modelId = ModelCatalog.GEMMA_4_E4B_ID
            override val isReady = true
            override suspend fun generate(prompt: String, maxTokens: Int) =
                "You had dinner with Marike at Da Michele [MEM·012]."
            override suspend fun describeImage(imagePath: String, prompt: String) = ""
            override suspend fun unload() = Unit
        }
        val pipeline = HybridRecallPipeline(source, LocalHeuristicEmbeddingEngine(), llm)

        val result = pipeline.ask("Where did I eat with Marieke?", today)

        assertEquals("You had dinner with Marieke at Da Michele [MEM·012].", result.answer)
        assertTrue(GroundedPromptBuilder.systemPrompt().contains(GroundedPromptBuilder.NAME_RULE))
    }

    @Test
    fun `today line spells out the weekday and adds the local time when given`() {
        assertEquals("Today: 2026-12-16 (Wednesday)", GroundedPromptBuilder.todayLine(today))
        assertEquals("Today: 2026-12-19 (Saturday), 08:05", GroundedPromptBuilder.todayLine(LocalDate.of(2026, 12, 19), LocalTime.of(8, 5, 42)))

        val prompt = GroundedPromptBuilder.buildPrompt("q", today, emptyList(), now = LocalTime.of(20, 20))
        assertTrue(prompt.lines().contains("Today: 2026-12-16 (Wednesday), 20:20"))
    }

    @Test
    fun `refusal answers stay uncited and an uncited answer gets no guessed source`() = runBlocking {
        val rec = record(14, "Het concert is in Den Haag", EnrichmentStatus.INDEXED)
        val source = object : MemorySearchSource {
            override suspend fun searchFtsIds(query: String, spaceId: Long?, limit: Int) = listOf(14L)
            override suspend fun scoreAllVectors(queryVector: FloatArray, spaceId: Long?, limit: Int) =
                listOf(RankedHit(14L, 0.9))
            override suspend fun getRecordsByIds(ids: List<Long>) = listOf(rec)
        }
        var reply = ""
        val llm = object : LlmEngine {
            override val modelId = ModelCatalog.GEMMA_4_E2B_ID
            override val isReady = true
            override suspend fun generate(prompt: String, maxTokens: Int) = reply
            override suspend fun describeImage(imagePath: String, prompt: String) = ""
            override suspend fun unload() = Unit
        }
        val pipeline = HybridRecallPipeline(source, LocalHeuristicEmbeddingEngine(), llm)

        for (refusal in listOf(
            "I don't know.",
            "I couldn't find that in your archive.",
            "Dat staat niet in je archief.",
            "Ik kan geen informatie vinden.",
            "Onbekend."
        )) {
            reply = refusal
            val result = pipeline.ask("Wanneer verloopt mijn paspoort?", today)
            assertTrue("Refusal '$refusal' should not gain fake citation: ${result.answer}", "[MEM·" !in result.answer)
            assertTrue("Refusal '$refusal' should have no citations", result.citations.isEmpty())
        }

        for (factualNegation in listOf(
            "Het concert is niet in Leiden maar in Den Haag.",
            "Je hebt geen gaatjes volgens de tandarts.",
            "There is no delivery fee."
        )) {
            reply = factualNegation
            val result = pipeline.ask("Waar is het concert?", today)
            assertEquals("no source is added that the model did not name", factualNegation, result.answer)
            assertTrue(result.citations.isEmpty())
        }

        reply = "Het concert is in Den Haag (MEM·014)."
        val looselyCited = pipeline.ask("Waar is het concert?", today)
        assertEquals("Het concert is in Den Haag [MEM·014].", looselyCited.answer)
        assertEquals(14L, looselyCited.citations.single().memoryId)

        reply = "I couldn't find a warranty expiration date in that record [MEM·014]."
        val citedRefusal = pipeline.ask("When does the warranty expire?", today)
        assertEquals(14L, citedRefusal.citations.single().memoryId)
    }

    @Test
    fun `system prompt frames the role without tying it to one language`() {
        val system = GroundedPromptBuilder.systemPrompt()
        assertTrue(system.startsWith(GroundedPromptBuilder.ROLE))
        assertTrue(system.contains("second person"))
        GroundedPromptBuilder.ANSWER_RULES.forEach { assertTrue(system.contains(it)) }
        assertFalse(system.contains("1-2 concise sentences"))
        // Language-specific words stay out: the rules must hold for notes in any language.
        listOf("jullie", "wij", "ik", "je", "van tevoren").forEach { word ->
            assertFalse("system prompt names \"$word\"", Regex("""\b${Regex.escape(word)}\b""").containsMatchIn(system))
        }
        // The user turn carries data only.
        val user = GroundedPromptBuilder.buildPrompt("q", today, emptyList())
        assertFalse(user.contains(GroundedPromptBuilder.NAME_RULE))
    }

    @Test
    fun `user turn asks the question before and after the archive`() {
        val prompt = GroundedPromptBuilder.buildPrompt("Where did we eat?", today, listOf(record(14, "Dinner", EnrichmentStatus.INDEXED)))
        val archiveAt = prompt.indexOf("Archive:")
        assertTrue(prompt.indexOf("Question: Where did we eat?") in 0 until archiveAt)
        assertTrue(prompt.trimEnd().endsWith("${GroundedPromptBuilder.CLOSING_REMINDER}\nQuestion: Where did we eat?"))
    }

    @Test
    fun `a plain note shown in full drops its summary so the whole note is read`() {
        val noteText = "Concert in the small hall, not busy and fun. The support act was fine. " +
            "Before that we had dinner at the food hall with a voucher: bread, gyoza and croquettes to share."
        val note = record(20, noteText, EnrichmentStatus.LLM_INDEXED, summary = "Concert in the small hall.").let {
            it.copy(raw = it.raw.copy(kind = MemoryKind.FACT))
        }
        val shortNote = record(21, "Concert", EnrichmentStatus.LLM_INDEXED, summary = "A concert ticket.")
        val prompt = GroundedPromptBuilder.buildPrompt("What did we do?", today, listOf(note, shortNote))
        assertTrue(prompt.contains("Raw: $noteText"))
        assertFalse(prompt.contains("AI summary: Concert in the small hall."))
        assertTrue(prompt.contains("AI summary: A concert ticket."))
    }

    @Test
    fun `prompt stays inside the context budget with many long records`() {
        val long = (1..5).map { id ->
            record(id.toLong(), "Long note $id " + "word ".repeat(600), EnrichmentStatus.LLM_INDEXED, summary = "Summary $id", ocr = "text ".repeat(800))
        }
        val history = (1..3).map { ConversationTurn("Question $it " + "x".repeat(200), "Answer $it " + "y".repeat(400)) }
        val prompt = GroundedPromptBuilder.buildPrompt("What happened?", today, long, history = history)
        val total = prompt.length + GroundedPromptBuilder.systemPrompt().length
        assertTrue("prompt is $total chars", total <= GroundedPromptBuilder.PROMPT_CHAR_BUDGET)
        assertTrue(prompt.contains("[MEM·001]"))
        assertTrue(prompt.trimEnd().endsWith("Question: What happened?"))
    }
}
