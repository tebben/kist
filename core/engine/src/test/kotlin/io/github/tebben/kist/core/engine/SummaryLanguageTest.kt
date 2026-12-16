package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SummaryLanguageTest {

    @Test
    fun `guesses Dutch and English notes`() {
        assertEquals(WritingLanguage.DUTCH, LanguageGuess.detect("Verjaardag van Marleen bij oma, cadeau is een boek"))
        assertEquals(WritingLanguage.DUTCH, LanguageGuess.detect("Ik heb de fiets naar de winkel gebracht"))
        assertEquals(WritingLanguage.ENGLISH, LanguageGuess.detect("Dinner with Sanne at the new place in Zwolle"))
        assertEquals(WritingLanguage.ENGLISH, LanguageGuess.detect("Remember to call the dentist about my crown"))
    }

    @Test
    fun `guesses receipt and document text`() {
        assertEquals(WritingLanguage.DUTCH, LanguageGuess.detect("ALBERT HEIJN\nBROOD 2,49\nTOTAAL 11,67\nBETAALD PIN\nBTW 9%"))
        assertEquals(WritingLanguage.ENGLISH, LanguageGuess.detect("TESCO\nBREAD 1.20\nSUBTOTAL 8.40\nTOTAL 8.40\nPAID CARD\nVAT"))
        assertEquals(
            WritingLanguage.DUTCH,
            LanguageGuess.detect("Geachte heer Ebben, Betreft: factuur 2026-1234. Het bedrag van € 120,00 wordt op 2026-12-20 afgeschreven.")
        )
    }

    @Test
    fun `stays undecided on short or mixed text`() {
        assertNull(LanguageGuess.detect("Marleen"))
        assertNull(LanguageGuess.detect("verjaardag"))
        assertNull(LanguageGuess.detect("Gazelle bike"))
        assertNull(LanguageGuess.detect("meeting met de client about the planning"))
        assertNull(LanguageGuess.detect(""))
    }

    @Test
    fun `fixed settings ignore the memory`() {
        val dutchNote = "Ik heb de fiets naar de winkel gebracht"
        assertEquals(WritingLanguage.ENGLISH, SummaryLanguagePolicy.resolve(SummaryLanguage.ENGLISH, dutchNote, null))
        assertEquals(
            WritingLanguage.DUTCH,
            SummaryLanguagePolicy.resolve(SummaryLanguage.DUTCH, "Dinner with Sanne at the new place", null)
        )
    }

    @Test
    fun `auto follows the note, then the document text, then English`() {
        val auto = SummaryLanguage.AUTO
        val dutchOcr = "TOTAAL 11,67 BETAALD PIN BTW"
        val englishOcr = "TOTAL 8.40 PAID CARD VAT"
        assertEquals(WritingLanguage.DUTCH, SummaryLanguagePolicy.resolve(auto, "Ik heb de fiets naar de winkel gebracht", englishOcr))
        assertEquals(WritingLanguage.ENGLISH, SummaryLanguagePolicy.resolve(auto, "Bought this for the trip to the coast", dutchOcr))
        // A note too short to call falls through to the document text.
        assertEquals(WritingLanguage.DUTCH, SummaryLanguagePolicy.resolve(auto, "Marleen", dutchOcr))
        assertEquals(WritingLanguage.DUTCH, SummaryLanguagePolicy.resolve(auto, null, dutchOcr))
        // A photo with no note and no text gets English.
        assertEquals(WritingLanguage.ENGLISH, SummaryLanguagePolicy.resolve(auto, null, null))
        assertEquals(WritingLanguage.ENGLISH, SummaryLanguagePolicy.resolve(auto, "Marleen", null))
    }

    @Test
    fun `unknown stored setting falls back to English`() {
        assertEquals(SummaryLanguage.ENGLISH, SummaryLanguage.fromName(null))
        assertEquals(SummaryLanguage.ENGLISH, SummaryLanguage.fromName("KLINGON"))
        assertEquals(SummaryLanguage.AUTO, SummaryLanguage.fromName("AUTO"))
    }

    @Test
    fun `caption and summary prompts carry the language`() {
        val ocr = "Huurovereenkomst tussen verhuurder en huurder"
        val dutchCaption = LlmEnrichmentPrompts.captionPrompt(MediaType.DOCUMENT, ocr, WritingLanguage.DUTCH)!!
        assertTrue(dutchCaption.contains("Write in Dutch (Nederlands)"))
        assertTrue(dutchCaption.contains(ocr))
        val photo = LlmEnrichmentPrompts.captionPrompt(MediaType.PHOTO, "Kalverstraat", WritingLanguage.ENGLISH)!!
        assertTrue(photo.contains("Write in English"))
        assertFalse("photos still get no OCR block", photo.contains("Kalverstraat"))

        val input = LlmEnrichmentInput(
            kind = MemoryKind.FACT,
            rawText = "Verjaardag van Marleen bij oma",
            capturedDate = "2026-12-16",
            ocrText = null,
            structuredFacts = null,
            exifLocation = null,
            imagePath = null,
            candidateSpaces = emptyList()
        )
        val prompt = LlmEnrichmentPrompts.buildEnrichmentPrompt(input, caption = null, language = WritingLanguage.DUTCH)
        assertTrue(prompt.contains("write SUMMARY and TAGS in Dutch (Nederlands)"))
        assertTrue(prompt.contains("Keep the labels SUMMARY, TAGS and SPACE in English"))
    }

    @Test
    fun `enricher resolves the setting per memory`() = runBlocking {
        val llm = RecordingLlm()
        var setting = SummaryLanguage.AUTO
        val enricher = MemoryLlmEnricher(
            acquireEngine = { llm },
            isEngineAvailable = { true },
            summaryLanguage = { setting }
        )
        val photo = LlmEnrichmentInput(
            kind = MemoryKind.PHOTO,
            rawText = "Ik heb de fiets naar de winkel gebracht",
            capturedDate = "2026-12-16",
            ocrText = null,
            structuredFacts = null,
            exifLocation = null,
            imagePath = "/vault/media/p.jpg",
            candidateSpaces = emptyList()
        )
        enricher.enrich(photo)
        assertTrue(llm.imagePrompts.last().contains("Write in Dutch"))
        assertTrue(llm.prompts.last().contains("in Dutch (Nederlands)"))

        setting = SummaryLanguage.ENGLISH
        enricher.enrich(photo)
        assertTrue(llm.imagePrompts.last().contains("Write in English"))
        assertTrue(llm.prompts.last().contains("write SUMMARY and TAGS in English"))
    }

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
