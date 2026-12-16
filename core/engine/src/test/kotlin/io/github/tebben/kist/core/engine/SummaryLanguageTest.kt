package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SummaryLanguageTest {

    private val dutch = SummaryLanguage.Fixed(SummaryLanguages.byCode("nl")!!)
    private val german = SummaryLanguage.Fixed(SummaryLanguages.byCode("de")!!)

    @Test
    fun `stored value round-trips and unknown values fall back to English`() {
        assertEquals(SummaryLanguage.Auto, SummaryLanguage.fromStored("auto"))
        assertEquals(german, SummaryLanguage.fromStored("de"))
        SummaryLanguages.ALL.forEach { option ->
            val language = SummaryLanguage.Fixed(option)
            assertEquals(language, SummaryLanguage.fromStored(language.storedValue))
        }
        assertEquals(SummaryLanguage.DEFAULT, SummaryLanguage.fromStored(null))
        assertEquals(SummaryLanguage.DEFAULT, SummaryLanguage.fromStored("tlh"))
        // Values written by the first build of this setting.
        assertEquals(SummaryLanguage.DEFAULT, SummaryLanguage.fromStored("ENGLISH"))
        assertEquals("en", SummaryLanguage.DEFAULT.storedValue)
    }

    @Test
    fun `language list has unique codes and starts with English`() {
        assertEquals(SummaryLanguages.ENGLISH, SummaryLanguages.ALL.first())
        assertEquals(SummaryLanguages.ALL.size, SummaryLanguages.ALL.map { it.code }.toSet().size)
    }

    @Test
    fun `fixed language is named in caption and summary prompts`() {
        val ocr = "Mietvertrag zwischen Vermieter und Mieter"
        val caption = LlmEnrichmentPrompts.captionPrompt(MediaType.DOCUMENT, ocr, german)!!
        assertTrue(caption.contains("Write in German, even when the image is in another language"))
        assertTrue(caption.contains(ocr))

        val prompt = LlmEnrichmentPrompts.buildEnrichmentPrompt(fact("Verjaardag van Marleen bij oma"), null, dutch)
        assertTrue(prompt.contains("write SUMMARY and TAGS in Dutch, even when the memory is in another language"))
        assertTrue(prompt.contains("Keep the labels SUMMARY, TAGS and SPACE in English"))
    }

    @Test
    fun `auto follows the note, then the text, then English, for any language`() {
        val withNote = LlmEnrichmentPrompts.captionPrompt(
            MediaType.PHOTO,
            ocrText = null,
            language = SummaryLanguage.Auto,
            note = "Anniversaire de Camille chez mamie"
        )!!
        assertTrue(withNote.contains("same language as this note from the user: \"Anniversaire de Camille chez mamie\""))

        val noNote = LlmEnrichmentPrompts.captionPrompt(MediaType.SCREENSHOT, "Zamówienie nr 123", SummaryLanguage.Auto)!!
        assertTrue(noNote.contains("language of the readable text in the image; if there is no text, write in English"))

        val prompt = LlmEnrichmentPrompts.buildEnrichmentPrompt(fact("Cena di Natale"), null, SummaryLanguage.Auto)
        assertTrue(prompt.contains("in the language of the user's note; if there is no note"))
        assertTrue(prompt.contains("if there is neither, in English"))
    }

    @Test
    fun `photo caption still carries no OCR block`() {
        val photo = LlmEnrichmentPrompts.captionPrompt(MediaType.PHOTO, "Kalverstraat", SummaryLanguage.DEFAULT)!!
        assertTrue(photo.contains("Write in English"))
        assertFalse(photo.contains("Kalverstraat"))
    }

    @Test
    fun `enricher reads the setting per memory`() = runBlocking {
        val llm = RecordingLlm()
        var setting: SummaryLanguage = SummaryLanguage.Auto
        val enricher = MemoryLlmEnricher(acquireEngine = { llm }, isEngineAvailable = { true }, summaryLanguage = { setting })
        val photo = fact("Ik heb de fiets naar de winkel gebracht").copy(kind = MemoryKind.PHOTO, imagePath = "/vault/media/p.jpg")

        enricher.enrich(photo)
        assertTrue(llm.imagePrompts.last().contains("same language as this note from the user: \"Ik heb de fiets"))
        assertTrue(llm.prompts.last().contains("in the language of the user's note"))

        setting = SummaryLanguage.DEFAULT
        enricher.enrich(photo)
        assertTrue(llm.imagePrompts.last().contains("Write in English"))
        assertTrue(llm.prompts.last().contains("write SUMMARY and TAGS in English"))
    }

    private fun fact(note: String) = LlmEnrichmentInput(
        kind = MemoryKind.FACT,
        rawText = note,
        capturedDate = "2026-12-16",
        ocrText = null,
        structuredFacts = null,
        exifLocation = null,
        imagePath = null,
        candidateSpaces = emptyList()
    )

    private class RecordingLlm : LlmEngine {
        override val modelId: String = ModelCatalog.GEMMA_4_E2B_ID
        override val isReady: Boolean = true
        val prompts = mutableListOf<String>()
        val imagePrompts = mutableListOf<String>()

        override suspend fun generate(prompt: String, maxTokens: Int): String {
            prompts += prompt
            return "SUMMARY: Fiets bij de winkel.\nTAGS: fiets"
        }

        override suspend fun describeImage(imagePath: String, prompt: String): String {
            imagePrompts += prompt
            return "Een fiets voor een winkel."
        }

        override suspend fun unload() = Unit
    }
}
