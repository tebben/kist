package io.github.tebben.kist.core.engine

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Regression for "archive index always needs re-index": staleness must be judged against the model that
 * vectors carry once warm, not against the fallback that answers while the real model is still cold.
 */
class DelegatingEmbeddingEngineTest {

    private class FakePrimary : EmbeddingEngine {
        var ready = false
        override val modelId: String = ModelCatalog.EMBEDDING_GEMMA_2_ID
        override val dimensions: Int = 768
        override val isReady: Boolean get() = ready
        override suspend fun embedDocument(text: String): FloatArray = FloatArray(dimensions) { 1f }
        override suspend fun embedQuery(query: String): FloatArray = FloatArray(dimensions) { 1f }
        override suspend fun unload() {
            ready = false
        }
    }

    @Test
    fun `index model id stays on the real model while it is installed but cold`() {
        val primary = FakePrimary()
        val fallback = LocalHeuristicEmbeddingEngine()
        val engine = DelegatingEmbeddingEngine(
            primary = primary,
            fallback = fallback,
            ensurePrimaryLoaded = { primary.ready = true; true },
            isPrimaryAvailable = { true }
        )

        // Fresh app start: weights on disk but not loaded yet.
        assertEquals(fallback.modelId, engine.modelId)
        assertEquals(ModelCatalog.EMBEDDING_GEMMA_2_ID, engine.indexModelId)
    }

    @Test
    fun `index model id falls back when the real model cannot load`() = runBlocking {
        val primary = FakePrimary()
        val fallback = LocalHeuristicEmbeddingEngine()
        var available = false
        val engine = DelegatingEmbeddingEngine(
            primary = primary,
            fallback = fallback,
            ensurePrimaryLoaded = { false },
            isPrimaryAvailable = { available }
        )

        assertEquals(fallback.modelId, engine.indexModelId)
        engine.embedDocument("bonnetje albert heijn")
        assertEquals(fallback.modelId, engine.modelId)
        assertEquals(fallback.modelId, engine.indexModelId)

        available = true
        assertEquals(ModelCatalog.EMBEDDING_GEMMA_2_ID, engine.indexModelId)
    }

    @Test
    fun `model id after embedding names the model that produced the vector`() = runBlocking {
        val primary = FakePrimary()
        val fallback = LocalHeuristicEmbeddingEngine()
        val engine = DelegatingEmbeddingEngine(
            primary = primary,
            fallback = fallback,
            ensurePrimaryLoaded = { primary.ready = true; true },
            isPrimaryAvailable = { true }
        )

        assertEquals(fallback.modelId, engine.modelId)
        val vector = engine.embedDocument("treinkaartje amsterdam")
        assertEquals(primary.dimensions, vector.size)
        assertEquals(ModelCatalog.EMBEDDING_GEMMA_2_ID, engine.modelId)

        // Idle eviction / memory pressure: the stored vectors are still current.
        engine.unload()
        assertEquals(fallback.modelId, engine.modelId)
        assertEquals(ModelCatalog.EMBEDDING_GEMMA_2_ID, engine.indexModelId)
    }

    @Test
    fun `plain engines index with their own model id`() {
        val engine = LocalHeuristicEmbeddingEngine()
        assertEquals(engine.modelId, engine.indexModelId)
    }
}
