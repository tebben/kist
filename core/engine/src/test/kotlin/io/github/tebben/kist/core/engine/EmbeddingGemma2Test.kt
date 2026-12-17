package io.github.tebben.kist.core.engine

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** ADR 0016: EmbeddingGemma 2 prompts, clipping, catalog entry, and image routing. */
class EmbeddingGemma2Test {

    private class FakeEngine(
        override val modelId: String,
        override val dimensions: Int,
        override val supportsImages: Boolean = true
    ) : EmbeddingEngine {
        var ready = false
        var imageCalls = 0
        override val isReady: Boolean get() = ready
        override suspend fun embedDocument(text: String) = FloatArray(dimensions) { 1f }
        override suspend fun embedQuery(query: String) = FloatArray(dimensions) { 1f }
        override suspend fun embedImage(imagePath: String): FloatArray? {
            imageCalls++
            return if (supportsImages) FloatArray(dimensions) { 0.5f } else null
        }
    }

    @Test
    fun `prompts follow the version 2 task format and trim the text`() {
        assertEquals("task: search result | query: rode fiets", EmbeddingGemma2Prompts.formatQuery("  rode fiets \n"))
        assertEquals("task: search result | text: bonnetje AH", EmbeddingGemma2Prompts.formatDocument(" bonnetje AH "))
    }

    @Test
    fun `clip keeps short text and cuts long text at a word break`() {
        assertEquals("kort", EmbeddingGemma2Prompts.clip("kort", 100))
        val clipped = EmbeddingGemma2Prompts.clip("alpha beta gamma delta", 13)
        assertEquals("alpha beta", clipped)
        assertTrue(EmbeddingGemma2Prompts.clip("x".repeat(50), 10).length == 10)
    }

    @Test
    fun `delegating engine serves text and image embeddings when EmbeddingGemma 2 is available`() = runBlocking {
        val v2 = FakeEngine(ModelCatalog.EMBEDDING_GEMMA_2_ID, 768, supportsImages = true)
        var loadCalls = 0
        val engine = DelegatingEmbeddingEngine(
            primary = v2,
            fallback = LocalHeuristicEmbeddingEngine(),
            ensurePrimaryLoaded = {
                loadCalls++
                v2.ready = true
                true
            },
            isPrimaryAvailable = { true }
        )

        assertEquals(ModelCatalog.EMBEDDING_GEMMA_2_ID, engine.indexModelId)
        assertTrue(engine.supportsImages)
        assertEquals(768, engine.embedQuery("fiets").size)
        assertEquals(768, engine.embedImage("/photo.jpg")!!.size)
        assertEquals(ModelCatalog.EMBEDDING_GEMMA_2_ID, engine.modelId)
        assertEquals(1, loadCalls)
    }

    @Test
    fun `no image vector when EmbeddingGemma 2 cannot load`() = runBlocking {
        val v2 = FakeEngine(ModelCatalog.EMBEDDING_GEMMA_2_ID, 768, supportsImages = true)
        val engine = DelegatingEmbeddingEngine(
            primary = v2,
            fallback = LocalHeuristicEmbeddingEngine(),
            ensurePrimaryLoaded = { false },
            isPrimaryAvailable = { false }
        )
        assertFalse(engine.supportsImages)
        assertNull(engine.embedImage("/photo.jpg"))
        assertEquals(0, v2.imageCalls)
        // Text still works through the hash fallback.
        assertTrue(engine.embedQuery("fiets").isNotEmpty())
    }

    @Test
    fun `catalog lists EmbeddingGemma 2 as the sole recommended embedding model`() {
        val embedding = ModelCatalog.defaultModels.filter { it.role == io.github.tebben.kist.core.model.ModelRole.EMBEDDING }
        assertEquals(listOf(ModelCatalog.EMBEDDING_GEMMA_2_ID), embedding.map { it.id })
        val v2 = embedding.single()
        assertEquals("RECOMMENDED", v2.recommendationBadge)
        assertTrue(v2.artifacts.single().downloadUrl.startsWith("https://huggingface.co/litert-community/"))
        assertTrue("embeddinggemma-300m-q4" in ModelCatalog.retiredModelIds)
    }
}
