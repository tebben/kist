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

    private val dutch = SummaryLanguages.byCode("nl")!!
    private val german = SummaryLanguages.byCode("de")!!

    @Test
    fun `stored value round-trips and unknown values fall back to English`() {
        assertEquals(SummaryLanguage.Auto, SummaryLanguage.fromStored("auto"))
        assertEquals(SummaryLanguage.Fixed(german), SummaryLanguage.fromStored("de"))
        SummaryLanguages.ALL.forEach { option ->
            val language = SummaryLanguage.Fixed(option)
            assertEquals(language, SummaryLanguage.fromStored(language.storedValue))
        }
        assertEquals(SummaryLanguage.DEFAULT, SummaryLanguage.fromStored(null))
        assertEquals(SummaryLanguage.DEFAULT, SummaryLanguage.fromStored("tlh"))
        assertEquals("en", SummaryLanguage.DEFAULT.storedValue)
    }

    @Test
    fun `language list has unique codes and starts with English`() {
        assertEquals(SummaryLanguages.ENGLISH, SummaryLanguages.ALL.first())
        assertEquals(SummaryLanguages.ALL.size, SummaryLanguages.ALL.map { it.code }.toSet().size)
    }

    @Test
    fun `detector reads Dutch and English notes, including mixed ones`() {
        assertEquals("nl", LanguageDetector.detect(LONG_DUTCH_NOTE))
        assertEquals("nl", LanguageDetector.detect("Ik heb de fiets naar de winkel gebracht"))
        assertEquals("nl", LanguageDetector.detect("Morgen de meeting met de client over de planning, deadline is vrijdag"))
        assertEquals("nl", LanguageDetector.detect("Note to self: ik moet de backup van de laptop nog even checken"))
        assertEquals("en", LanguageDetector.detect("Dinner with Sanne at the new place, she recommended the book"))
        assertEquals("en", LanguageDetector.detect("Remember to call the dentist about my crown, het is dringend"))
    }

    @Test
    fun `detector reads other languages and scripts`() {
        assertEquals("de", LanguageDetector.detect("Ich habe heute die Rechnung für das Fahrrad bezahlt und es ist nicht teuer"))
        assertEquals("fr", LanguageDetector.detect("Anniversaire de Camille chez mamie, elle a reçu un livre et nous avons mangé"))
        assertEquals("es", LanguageDetector.detect("Cena con los amigos en el restaurante, fue muy bueno y también barato"))
        assertEquals("el", LanguageDetector.detect("Γενέθλια της γιαγιάς στο σπίτι"))
        assertEquals("ru", LanguageDetector.detect("Встреча с друзьями в кафе"))
        assertEquals("uk", LanguageDetector.detect("Зустріч з друзями в кафе, було дуже смачно і весело"))
        assertEquals("ja", LanguageDetector.detect("今日は友達と東京で寿司を食べました"))
        assertEquals("zh", LanguageDetector.detect("今天和朋友一起吃饭"))
        assertEquals("ko", LanguageDetector.detect("오늘 친구와 저녁을 먹었다"))
    }

    @Test
    fun `detector stays undecided on short or evenly mixed text`() {
        assertNull(LanguageDetector.detect("Marleen"))
        assertNull(LanguageDetector.detect("Gazelle bike"))
        assertNull(LanguageDetector.detect("factuur 2026-1234"))
        assertNull(LanguageDetector.detect(""))
    }

    @Test
    fun `auto follows the note, then the document text, then English`() {
        val auto = SummaryLanguage.Auto
        assertEquals(dutch, SummaryLanguagePolicy.resolve(auto, LONG_DUTCH_NOTE, "The total amount was paid by card"))
        assertEquals(german, SummaryLanguagePolicy.resolve(auto, "Marleen", "Sehr geehrter Herr, die Rechnung ist nicht bezahlt und wir haben"))
        assertEquals(SummaryLanguages.ENGLISH, SummaryLanguagePolicy.resolve(auto, "Marleen", null))
        assertEquals(SummaryLanguages.ENGLISH, SummaryLanguagePolicy.resolve(auto, null, null))
        assertEquals(german, SummaryLanguagePolicy.resolve(SummaryLanguage.Fixed(german), LONG_DUTCH_NOTE, null))
    }

    @Test
    fun `resolved language is named in caption and both ends of the summary prompt`() {
        val document = fact("").copy(kind = MemoryKind.IMAGE, imagePath = "/d.jpg", ocrText = "Mietvertrag")
        val caption = LlmEnrichmentPrompts.buildImageEnrichmentPrompt(document, MediaType.DOCUMENT, german)!!
        assertEquals("Write the CAPTION and TAGS in German.", caption.lines()[1])
        assertTrue(caption.lines().last().startsWith("Language: write CAPTION and TAGS in German"))

        val prompt = LlmEnrichmentPrompts.buildEnrichmentPrompt(fact(LONG_DUTCH_NOTE), dutch)
        val lines = prompt.lines()
        assertEquals("Write the SUMMARY and TAGS in Dutch.", lines[1])
        assertTrue(lines.last().startsWith("Language: write SUMMARY and TAGS in Dutch"))

        val photo = LlmEnrichmentPrompts.buildImageEnrichmentPrompt(
            document.copy(ocrText = "Kalverstraat"),
            MediaType.PHOTO
        )!!
        assertTrue(photo.contains("write CAPTION and TAGS in English"))
        assertFalse(photo.contains("Kalverstraat"))
    }

    @Test
    fun `auto names Dutch for a long Dutch note`() = runBlocking {
        val llm = ScriptedLlm(listOf("SUMMARY: Verjaardag van Marleen bij oma met de hele familie.\nTAGS: familie"))
        val enricher = MemoryLlmEnricher({ llm }, { true }, summaryLanguage = { SummaryLanguage.Auto })

        val result = enricher.enrich(fact(LONG_DUTCH_NOTE))!!

        assertEquals(1, llm.prompts.size)
        assertTrue(llm.prompts.single().contains("Write the SUMMARY and TAGS in Dutch."))
        assertFalse(llm.prompts.single().contains("in the language of the user's note"))
        assertEquals("Verjaardag van Marleen bij oma met de hele familie.", result.summary)
    }

    @Test
    fun `an English reply to a Dutch target is retried once`() = runBlocking {
        val llm = ScriptedLlm(
            listOf(
                "SUMMARY: Marleen's birthday at grandma's house with the whole family.\nTAGS: family",
                "SUMMARY: Verjaardag van Marleen bij oma met de hele familie.\nTAGS: familie"
            )
        )
        val enricher = MemoryLlmEnricher({ llm }, { true }, summaryLanguage = { SummaryLanguage.Auto })

        val result = enricher.enrich(fact(LONG_DUTCH_NOTE))!!

        assertEquals(2, llm.prompts.size)
        assertTrue(llm.prompts.last().endsWith(SummaryLanguagePrompts.retryInstruction(dutch)))
        assertEquals("Verjaardag van Marleen bij oma met de hele familie.", result.summary)
        assertEquals(listOf("#familie"), result.tags)
    }

    @Test
    fun `a retry that is still wrong keeps the first reply`() = runBlocking {
        val english = "SUMMARY: Marleen's birthday at grandma's house with the whole family.\nTAGS: family"
        val llm = ScriptedLlm(listOf(english, english))
        val enricher = MemoryLlmEnricher({ llm }, { true }, summaryLanguage = { SummaryLanguage.Fixed(dutch) })

        val result = enricher.enrich(fact(LONG_DUTCH_NOTE))!!

        assertEquals(2, llm.prompts.size)
        assertEquals("Marleen's birthday at grandma's house with the whole family.", result.summary)
    }

    @Test
    fun `an unclear summary is not retried`() = runBlocking {
        val llm = ScriptedLlm(listOf("SUMMARY: Marleen, oma, taart.\nTAGS: familie"))
        val enricher = MemoryLlmEnricher({ llm }, { true }, summaryLanguage = { SummaryLanguage.Auto })
        enricher.enrich(fact(LONG_DUTCH_NOTE))
        assertEquals(1, llm.prompts.size)
    }

    private fun fact(note: String) = LlmEnrichmentInput(
        kind = MemoryKind.FACT,
        rawText = note,
        capturedDate = "2026-12-17",
        ocrText = null,
        structuredFacts = null,
        exifLocation = null,
        imagePath = null,
        candidateSpaces = emptyList()
    )

    private class ScriptedLlm(private val replies: List<String>) : LlmEngine {
        override val modelId: String = ModelCatalog.GEMMA_4_E2B_ID
        override val isReady: Boolean = true
        val prompts = mutableListOf<String>()

        override suspend fun generate(prompt: String, maxTokens: Int): String {
            prompts += prompt
            return replies[(prompts.size - 1).coerceAtMost(replies.lastIndex)]
        }

        override suspend fun describeImage(imagePath: String, prompt: String): String = "Een taart."

        override suspend fun unload() = Unit
    }

    private companion object {
        const val LONG_DUTCH_NOTE =
            "Zaterdag was de verjaardag van Marleen bij oma. De hele familie was er, ook ome Kees uit Zwolle. " +
                "We hebben taart gegeten en Marleen kreeg een boek van ons. Volgend jaar willen we het weer zo doen."
    }
}
