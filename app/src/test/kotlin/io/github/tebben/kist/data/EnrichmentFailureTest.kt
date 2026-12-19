package io.github.tebben.kist.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.data.KistRepository
import io.github.tebben.kist.core.engine.EmbeddingEngine
import io.github.tebben.kist.core.engine.LlmEngine
import io.github.tebben.kist.core.engine.LocalHeuristicEmbeddingEngine
import io.github.tebben.kist.core.engine.MemoryLlmEnricher
import io.github.tebben.kist.core.engine.ModelCatalog
import io.github.tebben.kist.core.engine.StubOcrEngine
import io.github.tebben.kist.core.model.EnrichmentStage
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Failed reads and AI passes are recorded and shown, and the per-memory RE-INDEX clears them. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class EnrichmentFailureTest {

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    /** Embeds like the fallback, but throws for any text containing [poison] while [broken] is set. */
    private class FlakyEmbedding(private val poison: String) : EmbeddingEngine {
        private val inner = LocalHeuristicEmbeddingEngine()
        var broken = true
        override val modelId: String get() = inner.modelId
        override val dimensions: Int get() = inner.dimensions
        override val isReady: Boolean get() = true
        override suspend fun embedDocument(text: String): FloatArray {
            if (broken && poison in text) throw IllegalArgumentException("tokenizer choked")
            return inner.embedDocument(text)
        }
        override suspend fun embedQuery(query: String): FloatArray = inner.embedQuery(query)
    }

    private class ScriptedLlm(var reply: String) : LlmEngine {
        override val modelId: String = ModelCatalog.GEMMA_4_E2B_ID
        override val isReady: Boolean = true
        override suspend fun generate(prompt: String, maxTokens: Int): String = reply
        override suspend fun describeImage(imagePath: String, prompt: String): String = ""
        override suspend fun unload() = Unit
    }

    private fun repository(embedding: EmbeddingEngine, llm: LlmEngine? = null) = KistRepository(
        context = app,
        dbHelper = app.container.dbHelper,
        mediaManager = app.container.mediaManager,
        embeddingEngine = embedding,
        ocrEngine = StubOcrEngine(),
        llmEnricher = llm?.let { engine -> MemoryLlmEnricher(acquireEngine = { engine }, isEngineAvailable = { true }) }
    )

    @Test
    fun `one broken memory is marked failed and does not stop the rest`() = runBlocking {
        val embedding = FlakyEmbedding(poison = "kapot")
        val repo = repository(embedding)
        val broken = repo.captureQuickMemory(rawText = "kapot bonnetje", scheduleAsyncEnrichment = false)!!.raw.id
        val fine = repo.captureQuickMemory(rawText = "koffie met Marieke", scheduleAsyncEnrichment = false)!!.raw.id

        val indexed = repo.enrichPendingMemories(runLlm = false)
        assertEquals(listOf(fine), indexed.filter { it == fine || it == broken })

        val failed = repo.getRecordsByIds(listOf(broken)).single()
        assertEquals(EnrichmentStatus.FAILED, failed.derived.status)
        assertEquals(EnrichmentStage.INDEX, failed.derived.failure?.stage)
        assertTrue(failed.derived.failure!!.reason.contains("tokenizer choked"))
        assertEquals(1, repo.getVaultStats().failedCount)
        // Automatic passes leave it alone; it no longer looks pending.
        assertTrue(broken !in repo.enrichPendingMemories(runLlm = false))

        embedding.broken = false
        val retried = repo.reindexMemory(broken)!!
        assertEquals(EnrichmentStatus.INDEXED, retried.derived.status)
        assertNull(retried.derived.failure)
        assertEquals(0, repo.getVaultStats().failedCount)
    }

    @Test
    fun `an unusable AI pass is recorded and a later good one clears it`() = runBlocking {
        val llm = ScriptedLlm(reply = "I cannot help with that.")
        val repo = repository(LocalHeuristicEmbeddingEngine(), llm)
        val id = repo.captureQuickMemory(rawText = "Pasta bij Da Michele", scheduleAsyncEnrichment = false)!!.raw.id
        repo.enrichMemory(id)
        repo.enrichWithLlm(listOf(id))

        val record = repo.getRecordsByIds(listOf(id)).single()
        assertEquals(EnrichmentStatus.INDEXED, record.derived.status)
        assertEquals(EnrichmentStage.AI, record.derived.failure?.stage)

        llm.reply = "SUMMARY: Dinner at Da Michele in Napoli.\nTAGS: pasta"
        val reindexed = repo.reindexMemory(id)!!
        assertEquals(EnrichmentStatus.LLM_INDEXED, reindexed.derived.status)
        assertNull(reindexed.derived.failure)
    }

    @Test
    fun `re-index keeps the user's text and type`() = runBlocking {
        val repo = repository(LocalHeuristicEmbeddingEngine())
        val id = repo.captureQuickMemory(rawText = "spaghetti", scheduleAsyncEnrichment = false)!!.raw.id
        repo.enrichMemory(id)
        repo.editMemoryText(id, "Spaghetti vongole recept")
        repo.setUserMediaType(id, MediaType.RECIPE)

        val reindexed = repo.reindexMemory(id)!!
        assertEquals("Spaghetti vongole recept", reindexed.raw.text)
        assertEquals(MediaType.RECIPE, reindexed.mediaType)
        assertNotNull(reindexed.derived.summary)
    }
}
