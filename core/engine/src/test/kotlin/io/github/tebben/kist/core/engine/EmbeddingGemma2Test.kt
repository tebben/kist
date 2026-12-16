package io.github.tebben.kist.core.engine

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** ADR 0016: EmbeddingGemma 2 prompts, clipping, and routing between two selectable embedding models. */
class EmbeddingGemma2Test {

    private class FakeEngine(
        override val modelId: String,
        override val dimensions: Int,
        override val supportsImages: Boolean = false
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
        assertEquals("task: search query | text: rode fiets", EmbeddingGemma2Prompts.formatQuery("  rode fiets \n"))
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
    fun `the selected model serves calls and image support follows it`() = runBlocking {
        val v1 = FakeEngine(ModelCatalog.EMBEDDING_GEMMA_ID, 256)
        val v2 = FakeEngine(ModelCatalog.EMBEDDING_GEMMA_2_ID, 768, supportsImages = true)
        var selected = ModelCatalog.EMBEDDING_GEMMA_ID
        val loaded = mutableListOf<String>()
        val engine = DelegatingEmbeddingEngine(
            primaries = mapOf(v1.modelId to v1, v2.modelId to v2),
            fallback = LocalHeuristicEmbeddingEngine(),
            selectedPrimaryId = { selected },
            ensurePrimaryLoaded = { id ->
                loaded += id
                (if (id == v1.modelId) v1 else v2).ready = true
                true
            },
            isPrimaryAvailable = { true }
        )

        assertFalse(engine.supportsImages)
        assertNull(engine.embedImage("/photo.jpg"))
        assertEquals(256, engine.embedQuery("fiets").size)

        selected = ModelCatalog.EMBEDDING_GEMMA_2_ID
        assertEquals(ModelCatalog.EMBEDDING_GEMMA_2_ID, engine.indexModelId)
        assertTrue(engine.supportsImages)
        assertEquals(768, engine.embedQuery("fiets").size)
        assertEquals(768, engine.embedImage("/photo.jpg")!!.size)
        assertEquals(ModelCatalog.EMBEDDING_GEMMA_2_ID, engine.modelId)
        assertEquals(listOf(v1.modelId, v2.modelId), loaded)
    }

    @Test
    fun `no image vector when the selected model cannot load`() = runBlocking {
        val v2 = FakeEngine(ModelCatalog.EMBEDDING_GEMMA_2_ID, 768, supportsImages = true)
        val engine = DelegatingEmbeddingEngine(
            primaries = mapOf(v2.modelId to v2),
            fallback = LocalHeuristicEmbeddingEngine(),
            selectedPrimaryId = { v2.modelId },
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
    fun `catalog lists EmbeddingGemma 2 as an experimental embedding model after the default`() {
        val embedding = ModelCatalog.defaultModels.filter { it.role == io.github.tebben.kist.core.model.ModelRole.EMBEDDING }
        assertEquals(listOf(ModelCatalog.EMBEDDING_GEMMA_ID, ModelCatalog.EMBEDDING_GEMMA_2_ID), embedding.map { it.id })
        val v2 = embedding.last()
        assertEquals("EXPERIMENTAL", v2.recommendationBadge)
        assertTrue(v2.artifacts.single().downloadUrl.startsWith("https://huggingface.co/litert-community/"))
    }
}
