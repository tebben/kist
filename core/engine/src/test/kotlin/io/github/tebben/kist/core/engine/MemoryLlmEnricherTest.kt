package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.Space
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryLlmEnricherTest {

    private val travel = Space(3L, "TRAVEL", "Travel", "Trips, restaurants abroad, hotels", 0xFF2E6F4EL)
    private val home = Space(2L, "HOME", "Home & Gear", "Appliances, warranties", 0xFF2B5B84L)

    private class ScriptedLlm(
        private val imageReply: String =
            "CAPTION: A plate of spaghetti alle vongole on a terrace.\nTAGS: pasta, napoli\nSPACE: TRAVEL",
        private val reply: String = "SUMMARY: Dinner at Da Michele in Napoli.\nTAGS: pasta, napoli\nSPACE: TRAVEL",
        private val fail: Boolean = false,
        private val imageReplies: List<String> = emptyList()
    ) : LlmEngine {
        override val modelId: String = ModelCatalog.GEMMA_4_E2B_ID
        override val isReady: Boolean = true
        val prompts = mutableListOf<String>()
        var imageCalls = 0
        val imagePrompts = mutableListOf<String>()
        val imageBudgets = mutableListOf<Int>()

        override suspend fun generate(prompt: String, maxTokens: Int): String {
            if (fail) throw IllegalStateException("native failure")
            prompts += prompt
            return reply
        }

        override suspend fun describeImage(imagePath: String, prompt: String): String =
            error("enrichment must pass an output budget")

        override suspend fun describeImage(imagePath: String, prompt: String, maxTokens: Int): String {
            if (fail) throw IllegalStateException("native failure")
            imageCalls++
            imagePrompts += prompt
            imageBudgets += maxTokens
            return imageReplies.getOrNull(imageCalls - 1) ?: imageReply
        }

        override suspend fun unload() = Unit
    }

    private fun input(kind: MemoryKind, imagePath: String? = null, spaces: List<Space> = listOf(travel, home)) =
        LlmEnrichmentInput(
            kind = kind,
            rawText = "Dinner in Napoli",
            capturedDate = "2026-07-14",
            ocrText = null,
            structuredFacts = null,
            exifLocation = "NAPOLI, IT",
            imagePath = imagePath,
            candidateSpaces = spaces
        )

    @Test
    fun `photo takes one vision pass for caption, tags and space and no text pass`() = runBlocking {
        val llm = ScriptedLlm()
        val enricher = MemoryLlmEnricher(acquireEngine = { llm }, isEngineAvailable = { true })

        val result = enricher.enrich(input(MemoryKind.PHOTO, imagePath = "/vault/media/p.jpg"))!!

        assertEquals(1, llm.imageCalls)
        assertEquals(0, llm.prompts.size)
        assertEquals(listOf(192), llm.imageBudgets)
        val prompt = llm.imagePrompts.single()
        assertTrue(prompt.contains("CAPTION: " + LlmEnrichmentPrompts.PHOTO_CAPTION_PROMPT))
        assertTrue(prompt.contains("- TRAVEL: Travel — Trips, restaurants abroad, hotels"))
        assertTrue(prompt.contains("User's note (already saved, do not repeat it in the CAPTION): Dinner in Napoli"))
        assertTrue(prompt.contains("Location: NAPOLI, IT"))
        assertEquals("A plate of spaghetti alle vongole on a terrace.", result.caption)
        assertNull(result.summary)
        assertEquals(listOf("#pasta", "#napoli"), result.tags)
        assertEquals("TRAVEL", result.spaceCode)
        assertEquals(ModelCatalog.GEMMA_4_E2B_ID, result.modelId)
    }

    @Test
    fun `unlabelled vision reply still yields a caption`() = runBlocking {
        val llm = ScriptedLlm(imageReply = "**A plate of pasta on a terrace.**\nTAGS: pasta\nSPACE: NONE")
        val result = MemoryLlmEnricher(acquireEngine = { llm }, isEngineAvailable = { true })
            .enrich(input(MemoryKind.PHOTO, imagePath = "/vault/media/p.jpg"))!!

        assertEquals("A plate of pasta on a terrace.", result.caption)
        assertEquals(listOf("#pasta"), result.tags)
        assertNull(result.spaceCode)
    }

    @Test
    fun `caption in the wrong language gets one retry`() = runBlocking {
        val dutch = "CAPTION: Een bord spaghetti met vongole op een terras aan de haven van de stad.\nTAGS: pasta"
        val english = "CAPTION: A plate of spaghetti with clams on a terrace by the harbour of the city.\nTAGS: pasta"
        val llm = ScriptedLlm(imageReplies = listOf(dutch, english))
        val enricher = MemoryLlmEnricher(
            acquireEngine = { llm },
            isEngineAvailable = { true },
            summaryLanguage = { SummaryLanguage.Fixed(SummaryLanguages.ENGLISH) }
        )

        val result = enricher.enrich(input(MemoryKind.PHOTO, imagePath = "/vault/media/p.jpg"))!!

        assertEquals(2, llm.imageCalls)
        assertTrue(llm.imagePrompts.last().contains(SummaryLanguagePrompts.imageRetryInstruction(SummaryLanguages.ENGLISH)))
        assertEquals("A plate of spaghetti with clams on a terrace by the harbour of the city.", result.caption)
    }

    @Test
    fun `empty vision reply is a failure on this memory`() = runBlocking {
        val llm = ScriptedLlm(imageReply = "TAGS:\nSPACE: NONE")
        val outcome = MemoryLlmEnricher(acquireEngine = { llm }, isEngineAvailable = { true })
            .enrichOutcome(input(MemoryKind.PHOTO, imagePath = "/vault/media/p.jpg"))
        assertEquals(LlmEnrichmentOutcome.Failed("AI gave no usable text"), outcome)
    }

    @Test
    fun `fact pass skips captioning and omits space list when routing is disabled`() = runBlocking {
        val llm = ScriptedLlm()
        val enricher = MemoryLlmEnricher(acquireEngine = { llm }, isEngineAvailable = { true }, routeSpaces = false)

        val result = enricher.enrich(input(MemoryKind.FACT, imagePath = "/vault/media/p.jpg"))!!

        assertEquals(0, llm.imageCalls)
        assertFalse(llm.prompts.single().contains("Spaces:"))
        assertNull(result.caption)
        assertNull(result.spaceCode)
    }

    @Test
    fun `returns null without a real engine or on runtime failure`() = runBlocking {
        assertNull(MemoryLlmEnricher(acquireEngine = { null }, isEngineAvailable = { false }).enrich(input(MemoryKind.FACT)))
        val failing = ScriptedLlm(fail = true)
        assertNull(MemoryLlmEnricher(acquireEngine = { failing }, isEngineAvailable = { true }).enrich(input(MemoryKind.FACT)))
    }

    @Test
    fun `outcome tells a missing model apart from a failure on this memory`() = runBlocking {
        val none = MemoryLlmEnricher(acquireEngine = { null }, isEngineAvailable = { false }).enrichOutcome(input(MemoryKind.FACT))
        assertEquals(LlmEnrichmentOutcome.Unavailable, none)
        val failing = ScriptedLlm(fail = true)
        val crashed = MemoryLlmEnricher(acquireEngine = { failing }, isEngineAvailable = { true }).enrichOutcome(input(MemoryKind.FACT))
        assertEquals(LlmEnrichmentOutcome.Failed("native failure"), crashed)
        val empty = ScriptedLlm(reply = "I cannot help with that.")
        val unusable = MemoryLlmEnricher(acquireEngine = { empty }, isEngineAvailable = { true }).enrichOutcome(input(MemoryKind.FACT))
        assertTrue(unusable is LlmEnrichmentOutcome.Failed)
        val ok = MemoryLlmEnricher(acquireEngine = { ScriptedLlm() }, isEngineAvailable = { true }).enrichOutcome(input(MemoryKind.FACT))
        assertTrue(ok is LlmEnrichmentOutcome.Enriched)
    }

    @Test
    fun `returns null when the model output is unusable`() = runBlocking {
        val llm = ScriptedLlm(reply = "I cannot help with that.")
        assertNull(MemoryLlmEnricher(acquireEngine = { llm }, isEngineAvailable = { true }).enrich(input(MemoryKind.FACT)))
    }

    @Test
    fun `prompt truncates long OCR text`() {
        val longOcr = "X".repeat(LlmEnrichmentPrompts.MAX_OCR_CHARS + 500)
        val prompt = LlmEnrichmentPrompts.buildEnrichmentPrompt(input(MemoryKind.RECEIPT).copy(ocrText = longOcr))
        val ocrLine = prompt.lines().single { it.startsWith("OCR: ") }
        assertEquals(LlmEnrichmentPrompts.MAX_OCR_CHARS, ocrLine.removePrefix("OCR: ").length)
    }

    @Test
    fun `screenshot prompt carries OCR text and the screenshot caption rule`() = runBlocking {
        val llm = ScriptedLlm(imageReply = "CAPTION: WhatsApp chat with Anna planning a Saturday market visit at 10:00.\nTAGS: market")
        val enricher = MemoryLlmEnricher(acquireEngine = { llm }, isEngineAvailable = { true })

        val screenshot = input(MemoryKind.IMAGE, imagePath = "/vault/media/s.png")
            .copy(mediaType = MediaType.SCREENSHOT, ocrText = "Anna\nOm 10:00 bij de fontein")
        val result = enricher.enrich(screenshot)!!

        val visionPrompt = llm.imagePrompts.single()
        assertTrue(visionPrompt.contains("CAPTION: " + LlmEnrichmentPrompts.SCREENSHOT_CAPTION_PROMPT))
        assertTrue(visionPrompt.contains("Context (screenshot, 2026-07-14):"))
        assertTrue(visionPrompt.contains("Om 10:00 bij de fontein"))
        assertEquals("WhatsApp chat with Anna planning a Saturday market visit at 10:00.", result.caption)
        assertNull(result.summary)
    }

    @Test
    fun `detected receipt skips captioning`() = runBlocking {
        val llm = ScriptedLlm()
        val enricher = MemoryLlmEnricher(acquireEngine = { llm }, isEngineAvailable = { true })

        val receipt = input(MemoryKind.IMAGE, imagePath = "/vault/media/r.jpg").copy(mediaType = MediaType.RECEIPT)
        val result = enricher.enrich(receipt)!!

        assertEquals(0, llm.imageCalls)
        assertNull(result.caption)
    }

    @Test
    fun `photo prompt never carries OCR text and receipts get no vision prompt`() {
        val photo = input(MemoryKind.PHOTO, imagePath = "/p.jpg").copy(ocrText = "Kalverstraat")
        assertFalse(LlmEnrichmentPrompts.buildImageEnrichmentPrompt(photo, MediaType.PHOTO)!!.contains("Kalverstraat"))
        assertNull(LlmEnrichmentPrompts.buildImageEnrichmentPrompt(photo.copy(ocrText = "TOTAAL 11,67"), MediaType.RECEIPT))
    }

    @Test
    fun `receipt with a typed note asks for what the attachment adds without repeating the note`() {
        val prompt = LlmEnrichmentPrompts.buildEnrichmentPrompt(input(MemoryKind.RECEIPT))

        assertTrue(prompt.contains(LlmEnrichmentPrompts.ATTACHMENT_SUMMARY_RULE))
        assertTrue(prompt.contains("User's note (context only): Dinner in Napoli"))
    }

    @Test
    fun `plain note keeps the plain summary rule`() {
        val prompt = LlmEnrichmentPrompts.buildEnrichmentPrompt(input(MemoryKind.FACT))

        assertTrue(prompt.contains(LlmEnrichmentPrompts.PLAIN_SUMMARY_RULE))
        assertFalse(prompt.contains(LlmEnrichmentPrompts.ATTACHMENT_SUMMARY_RULE))
        assertTrue(prompt.contains("Note: Dinner in Napoli"))
    }

    @Test
    fun `capture placeholder is left out of the prompt`() {
        val placeholder = input(MemoryKind.PHOTO, imagePath = "/p.jpg").copy(rawText = "Captured photo")
        assertFalse(LlmEnrichmentPrompts.buildImageEnrichmentPrompt(placeholder, MediaType.PHOTO)!!.contains("Captured photo"))
        val prompt = LlmEnrichmentPrompts.buildEnrichmentPrompt(input(MemoryKind.RECEIPT).copy(rawText = "Captured photo"))
        assertFalse(prompt.contains("Captured photo"))
        assertTrue(prompt.contains(LlmEnrichmentPrompts.PLAIN_SUMMARY_RULE))
    }

    @Test
    fun `summary that only restates the note is dropped`() = runBlocking {
        val llm = ScriptedLlm(reply = "SUMMARY: Dinner in Napoli.\nTAGS: pasta, napoli\nSPACE: TRAVEL")
        val enricher = MemoryLlmEnricher(acquireEngine = { llm }, isEngineAvailable = { true })

        val result = enricher.enrich(input(MemoryKind.FACT))!!

        assertNull(result.summary)
        assertEquals(listOf("#pasta", "#napoli"), result.tags)
    }

    @Test
    fun `restatesNote matches whole words only`() {
        assertTrue(LlmEnrichmentParser.restatesNote("dinner in NAPOLI!", "Dinner in Napoli"))
        assertTrue(LlmEnrichmentParser.restatesNote("Napoli", "Dinner in Napoli"))
        assertFalse(LlmEnrichmentParser.restatesNote("Nap", "Dinner in Napoli"))
        assertFalse(LlmEnrichmentParser.restatesNote("Spaghetti alle vongole at Da Michele.", "Dinner in Napoli"))
        assertFalse(LlmEnrichmentParser.restatesNote("Dinner in Napoli", null))
    }
}
