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
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The repository says which memories it is reading or summarising while it does, whoever started the work. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class MemoryInProgressTest {

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    private lateinit var repo: KistRepository
    private val seenWhileEmbedding = mutableListOf<Map<Long, EnrichmentStage>>()
    private val seenWhileSummarising = mutableListOf<Map<Long, EnrichmentStage>>()

    private inner class WatchingEmbedding : EmbeddingEngine {
        private val inner = LocalHeuristicEmbeddingEngine()
        override val modelId: String get() = inner.modelId
        override val dimensions: Int get() = inner.dimensions
        override val isReady: Boolean get() = true
        override suspend fun embedDocument(text: String): FloatArray {
            seenWhileEmbedding += repo.inProgress.value
            return inner.embedDocument(text)
        }
        override suspend fun embedQuery(query: String): FloatArray = inner.embedQuery(query)
    }

    private inner class WatchingLlm(private val fail: Boolean = false) : LlmEngine {
        override val modelId: String = ModelCatalog.GEMMA_4_E2B_ID
        override val isReady: Boolean = true
        override suspend fun generate(prompt: String, maxTokens: Int): String {
            seenWhileSummarising += repo.inProgress.value
            if (fail) throw IllegalStateException("model gone")
            return "SUMMARY: Plans for the weekend\nTAGS: weekend\nSPACE: Inbox"
        }
        override suspend fun describeImage(imagePath: String, prompt: String): String = ""
        override suspend fun unload() = Unit
    }

    private fun repository(llm: LlmEngine) = KistRepository(
        context = app,
        dbHelper = app.container.dbHelper,
        mediaManager = app.container.mediaManager,
        embeddingEngine = WatchingEmbedding(),
        ocrEngine = StubOcrEngine(),
        llmEnricher = MemoryLlmEnricher(acquireEngine = { llm }, isEngineAvailable = { true })
    ).also { repo = it }

    @Test
    fun `a memory is marked as read and then summarised while that runs, and cleared after`() = runBlocking {
        repository(WatchingLlm())
        val id = repo.captureQuickMemory(rawText = "Saturday: market, then the dunes", scheduleAsyncEnrichment = false)!!.raw.id

        repo.enrichMemory(id)
        assertTrue(seenWhileEmbedding.isNotEmpty())
        assertTrue(seenWhileEmbedding.all { it[id] == EnrichmentStage.INDEX })
        assertEquals(emptyMap<Long, EnrichmentStage>(), repo.inProgress.value)

        repo.enrichWithLlm(listOf(id))
        assertTrue(seenWhileSummarising.isNotEmpty())
        assertTrue(seenWhileSummarising.all { it[id] == EnrichmentStage.AI })
        assertEquals(emptyMap<Long, EnrichmentStage>(), repo.inProgress.value)
    }

    @Test
    fun `a failed pass does not leave the memory marked as in progress`() = runBlocking {
        repository(WatchingLlm(fail = true))
        val id = repo.captureQuickMemory(rawText = "Call the plumber about the kitchen tap", scheduleAsyncEnrichment = false)!!.raw.id
        repo.enrichMemory(id)
        repo.enrichWithLlm(listOf(id))
        assertTrue(seenWhileSummarising.isNotEmpty())
        assertEquals(emptyMap<Long, EnrichmentStage>(), repo.inProgress.value)
    }
}
