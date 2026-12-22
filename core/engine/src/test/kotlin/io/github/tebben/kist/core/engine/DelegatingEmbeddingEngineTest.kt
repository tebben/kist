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

    @Test
    fun `a primary unloaded mid batch is loaded again instead of writing a fallback vector`() = runBlocking {
        var loads = 0
        var failNext = true
        val primary = object : EmbeddingEngine {
            var ready = true
            override val modelId: String = ModelCatalog.EMBEDDING_GEMMA_2_ID
            override val dimensions: Int = 768
            override val isReady: Boolean get() = ready
            override suspend fun embedDocument(text: String): FloatArray {
                if (failNext) {
                    // Idle eviction landed between resolving the engine and running it.
                    failNext = false
                    ready = false
                    throw IllegalStateException("not loaded")
                }
                return FloatArray(dimensions) { 1f }
            }
            override suspend fun embedQuery(query: String): FloatArray = embedDocument(query)
        }
        val used = mutableListOf<String>()
        val engine = DelegatingEmbeddingEngine(
            primary = primary,
            fallback = LocalHeuristicEmbeddingEngine(),
            ensurePrimaryLoaded = { loads++; primary.ready = true; true },
            isPrimaryAvailable = { true },
            useTracker = object : ModelUseTracker {
                override fun beginUse(modelId: String) { used += "begin" }
                override fun endUse(modelId: String) { used += "end" }
            }
        )

        val vector = engine.embedDocument("boodschappen")
        assertEquals(768, vector.size)
        assertEquals(1, loads)
        assertEquals(listOf("begin", "end"), used)
    }

    @Test
    fun `a vector carries the model that made it, also when the real one is loaded afterwards`() = runBlocking {
        val primary = FakePrimary()
        val fallback = LocalHeuristicEmbeddingEngine()
        val engine = DelegatingEmbeddingEngine(primary, fallback, ensurePrimaryLoaded = { false }, isPrimaryAvailable = { true })

        val vector = engine.embedDocumentTagged("koffie met Marieke")
        primary.ready = true

        assertEquals(fallback.modelId, vector.modelId)
        assertEquals(fallback.dimensions, vector.values.size)
        assertEquals(primary.modelId, engine.embedDocumentTagged("koffie met Marieke").modelId)
    }
}
