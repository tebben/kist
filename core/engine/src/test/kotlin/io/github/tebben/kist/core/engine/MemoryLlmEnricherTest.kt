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
        private val caption: String = "A plate of spaghetti alle vongole on a terrace.",
        private val reply: String = "SUMMARY: Dinner at Da Michele in Napoli.\nTAGS: pasta, napoli\nSPACE: TRAVEL",
        private val fail: Boolean = false
    ) : LlmEngine {
        override val modelId: String = ModelCatalog.GEMMA_4_E2B_ID
        override val isReady: Boolean = true
        val prompts = mutableListOf<String>()
        var imageCalls = 0
        val imagePrompts = mutableListOf<String>()

        override suspend fun generate(prompt: String, maxTokens: Int): String {
            if (fail) throw IllegalStateException("native failure")
            prompts += prompt
            return reply
        }

        override suspend fun describeImage(imagePath: String, prompt: String): String {
            imageCalls++
            imagePrompts += prompt
            return caption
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
    fun `photo pass captions the image and feeds the caption into one extraction call`() = runBlocking {
        val llm = ScriptedLlm()
        val enricher = MemoryLlmEnricher(acquireEngine = { llm }, isEngineAvailable = { true })

        val result = enricher.enrich(input(MemoryKind.PHOTO, imagePath = "/vault/media/p.jpg"))!!

        assertEquals(1, llm.imageCalls)
        assertEquals(1, llm.prompts.size)
        assertTrue(llm.prompts.single().contains("Photo: A plate of spaghetti alle vongole"))
        assertTrue(llm.prompts.single().contains("- TRAVEL: Travel — Trips, restaurants abroad, hotels"))
        assertEquals("A plate of spaghetti alle vongole on a terrace.", result.caption)
        assertEquals("Dinner at Da Michele in Napoli.", result.summary)
        assertEquals(listOf("#pasta", "#napoli"), result.tags)
        assertEquals("TRAVEL", result.spaceCode)
        assertEquals(ModelCatalog.GEMMA_4_E2B_ID, result.modelId)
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
        val prompt = LlmEnrichmentPrompts.buildEnrichmentPrompt(
            input(MemoryKind.RECEIPT).copy(ocrText = longOcr),
            caption = null
        )
        val ocrLine = prompt.lines().single { it.startsWith("OCR: ") }
        assertEquals(LlmEnrichmentPrompts.MAX_OCR_CHARS, ocrLine.removePrefix("OCR: ").length)
    }

    @Test
    fun `screenshot caption uses the screenshot prompt with OCR text and labels the caption`() = runBlocking {
        val llm = ScriptedLlm(caption = "WhatsApp chat with Anna planning a Saturday market visit at 10:00.")
        val enricher = MemoryLlmEnricher(acquireEngine = { llm }, isEngineAvailable = { true })

        val screenshot = input(MemoryKind.IMAGE, imagePath = "/vault/media/s.png")
            .copy(mediaType = MediaType.SCREENSHOT, ocrText = "Anna\nOm 10:00 bij de fontein")
        val result = enricher.enrich(screenshot)!!

        val visionPrompt = llm.imagePrompts.single()
        assertTrue(visionPrompt.startsWith(LlmEnrichmentPrompts.SCREENSHOT_CAPTION_PROMPT))
        assertTrue(visionPrompt.contains("Om 10:00 bij de fontein"))
        val prompt = llm.prompts.single()
        assertTrue(prompt.contains("Memory (screenshot, 2026-07-14):"))
        assertTrue(prompt.contains("Screenshot: WhatsApp chat with Anna"))
        assertEquals("WhatsApp chat with Anna planning a Saturday market visit at 10:00.", result.caption)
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
    fun `photo caption prompt never carries OCR text`() {
        assertEquals(
            LlmEnrichmentPrompts.PHOTO_CAPTION_PROMPT + " " +
                SummaryLanguagePrompts.captionInstruction(SummaryLanguages.ENGLISH),
            LlmEnrichmentPrompts.captionPrompt(MediaType.PHOTO, "Kalverstraat")
        )
        assertNull(LlmEnrichmentPrompts.captionPrompt(MediaType.RECEIPT, "TOTAAL 11,67"))
    }

    @Test
    fun `photo with a typed note asks for what the image adds without repeating the note`() {
        val prompt = LlmEnrichmentPrompts.buildEnrichmentPrompt(input(MemoryKind.PHOTO), caption = "A plate of pasta.")

        assertTrue(prompt.contains(LlmEnrichmentPrompts.ATTACHMENT_SUMMARY_RULE))
        assertTrue(prompt.contains("User's note (context only): Dinner in Napoli"))
        assertTrue(prompt.contains("Photo: A plate of pasta."))
    }

    @Test
    fun `plain note keeps the plain summary rule`() {
        val prompt = LlmEnrichmentPrompts.buildEnrichmentPrompt(input(MemoryKind.FACT), caption = null)

        assertTrue(prompt.contains(LlmEnrichmentPrompts.PLAIN_SUMMARY_RULE))
        assertFalse(prompt.contains(LlmEnrichmentPrompts.ATTACHMENT_SUMMARY_RULE))
        assertTrue(prompt.contains("Note: Dinner in Napoli"))
    }

    @Test
    fun `capture placeholder is left out of the prompt`() {
        val prompt = LlmEnrichmentPrompts.buildEnrichmentPrompt(
            input(MemoryKind.PHOTO).copy(rawText = "Captured photo"),
            caption = "A plate of pasta."
        )

        assertFalse(prompt.contains("Captured photo"))
        assertTrue(prompt.contains(LlmEnrichmentPrompts.PLAIN_SUMMARY_RULE))
    }

    @Test
    fun `summary that only restates the note is dropped but the caption is kept`() = runBlocking {
        val llm = ScriptedLlm(reply = "SUMMARY: Dinner in Napoli.\nTAGS: pasta, napoli\nSPACE: TRAVEL")
        val enricher = MemoryLlmEnricher(acquireEngine = { llm }, isEngineAvailable = { true })

        val result = enricher.enrich(input(MemoryKind.PHOTO, imagePath = "/vault/media/p.jpg"))!!

        assertNull(result.summary)
        assertEquals("A plate of spaghetti alle vongole on a terrace.", result.caption)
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

    @Test
    fun `summary that rewords the caption is dropped and the prompt says the caption is saved`() = runBlocking {
        val llm = ScriptedLlm(
            caption = "A plate of spaghetti alle vongole on a terrace.",
            reply = "SUMMARY: The photo shows spaghetti alle vongole on a plate on a terrace.\nTAGS: pasta\nSPACE: TRAVEL"
        )
        val enricher = MemoryLlmEnricher(acquireEngine = { llm }, isEngineAvailable = { true })

        val result = enricher.enrich(input(MemoryKind.PHOTO, imagePath = "/vault/media/p.jpg"))!!

        assertNull(result.summary)
        assertEquals("A plate of spaghetti alle vongole on a terrace.", result.caption)
        assertTrue(llm.prompts.first().contains(LlmEnrichmentPrompts.CAPTION_SAVED_RULE.format("Photo")))
    }
}
