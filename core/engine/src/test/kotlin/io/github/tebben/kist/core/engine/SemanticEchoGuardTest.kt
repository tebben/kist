package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MemoryKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The real threshold can only be checked with EmbeddingGemma on the phone; here a small bilingual
 * "concept" embedder stands in so the Dutch↔English logic and the safety rails are pinned down.
 */
class SemanticEchoGuardTest {

    /** Maps Dutch and English words to the same concept axis, like a multilingual model would. */
    private val concepts = mapOf(
        "verjaardag" to 0, "birthday" to 0, "jarig" to 0,
        "marleen" to 1,
        "oma" to 2, "grandma" to 2, "grandmother" to 2,
        "fiets" to 3, "bike" to 3, "bicycle" to 3,
        "winkel" to 4, "shop" to 4, "store" to 4,
        "boek" to 5, "book" to 5,
        "cadeau" to 6, "gift" to 6, "present" to 6,
        "taart" to 7, "cake" to 7,
        "photo" to 8, "foto" to 8, "candles" to 9, "kaarsjes" to 9,
        "kitchen" to 10, "keuken" to 10, "table" to 11, "tafel" to 11,
        "invoice" to 12, "factuur" to 12, "repair" to 13, "reparatie" to 13
    )

    private fun conceptEmbed(text: String): FloatArray {
        val v = FloatArray(16)
        text.lowercase().split(Regex("""[^\p{L}]+""")).forEach { w -> concepts[w]?.let { v[it] += 1f } }
        return v
    }

    private val guard = SemanticEchoGuard(embed = { conceptEmbed(it) })

    @Test
    fun `drops a translated restatement of the note`() = runBlocking {
        assertTrue(guard.restates("Marleen's birthday at grandma's.", "Verjaardag van Marleen bij oma"))
        assertTrue(guard.restates("Fiets naar de winkel gebracht.", "Brought the bike to the shop"))
    }

    @Test
    fun `keeps a summary that adds what the attachment shows`() = runBlocking {
        assertFalse(
            guard.restates(
                "Photo of a birthday cake with candles on the kitchen table.",
                "Verjaardag van Marleen bij oma"
            )
        )
    }

    @Test
    fun `keeps a summary that adds numbers the note lacks`() = runBlocking {
        assertFalse(guard.restates("Bike repair invoice of € 84,50.", "Factuur reparatie fiets"))
        // Same numbers, written with a decimal comma vs point, are not new facts.
        assertTrue(guard.restates("Bike repair invoice of 84.50.", "Factuur reparatie fiets 84,50"))
    }

    @Test
    fun `does nothing without a semantic model or a note`() = runBlocking {
        val noModel = SemanticEchoGuard(embed = { null })
        assertFalse(noModel.restates("Marleen's birthday at grandma's.", "Verjaardag van Marleen bij oma"))
        assertFalse(guard.restates("Marleen's birthday at grandma's.", null))
        assertFalse(guard.restates("Marleen's birthday at grandma's.", "  "))
        val failing = SemanticEchoGuard(embed = { throw RuntimeException("onnx crashed") })
        assertFalse(failing.restates("Marleen's birthday at grandma's.", "Verjaardag van Marleen bij oma"))
    }

    @Test
    fun `threshold is tunable`() = runBlocking {
        val strict = SemanticEchoGuard(embed = { conceptEmbed(it) }, threshold = 1.01f)
        assertFalse(strict.restates("Marleen's birthday at grandma's.", "Verjaardag van Marleen bij oma"))
    }

    @Test
    fun `enricher drops a translated echo but keeps names verbatim elsewhere`() = runBlocking {
        val llm = object : LlmEngine {
            override val modelId = ModelCatalog.GEMMA_4_E2B_ID
            override val isReady = true
            var reply = "SUMMARY: Marlene's birthday at grandma's.\nTAGS: birthday, family"
            override suspend fun generate(prompt: String, maxTokens: Int) = reply
            override suspend fun describeImage(imagePath: String, prompt: String) = "A cake with candles."
            override suspend fun unload() = Unit
        }
        val enricher = MemoryLlmEnricher(
            acquireEngine = { llm },
            isEngineAvailable = { true },
            semanticEcho = guard
        )
        val input = LlmEnrichmentInput(
            kind = MemoryKind.PHOTO,
            rawText = "Verjaardag van Marleen bij oma",
            capturedDate = "2026-12-16",
            ocrText = null,
            structuredFacts = null,
            exifLocation = null,
            imagePath = "/vault/media/p.jpg",
            candidateSpaces = emptyList()
        )
        val echoed = enricher.enrich(input)!!
        assertNull("translated echo is dropped", echoed.summary)
        assertEquals("A cake with candles.", echoed.caption)
        assertEquals(listOf("#birthday", "#family"), echoed.tags)

        llm.reply = "SUMMARY: Marlene blows out the candles on a cake at grandma's kitchen table.\nTAGS: birthday"
        val kept = enricher.enrich(input)!!
        assertEquals("Marleen blows out the candles on a cake at grandma's kitchen table.", kept.summary)
    }
}
