package io.github.tebben.kist.core.engine

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class EmbeddingGemmaLogicTest {

    @Test
    fun `formats query and document task prompts consistently`() {
        assertEquals(
            "task: search result | query: Bosch drill",
            EmbeddingGemmaPrompts.formatQuery("  Bosch drill  ")
        )
        assertEquals(
            "title: none | text: Coolblue receipt",
            EmbeddingGemmaPrompts.formatDocument("  Coolblue receipt ")
        )
        assertEquals(
            "title: Gear | text: Bosch drill",
            EmbeddingGemmaPrompts.formatDocument("Bosch drill", title = " Gear ")
        )
    }

    @Test
    fun `truncateAndNormalize slices Matryoshka 256d and restores unit L2 norm`() {
        val full = FloatArray(768) { idx -> if (idx < 256) 2f else 5f }
        val truncated = EmbeddingGemmaPostProcessor.truncateAndNormalize(full, targetDim = 256)

        assertEquals(256, truncated.size)
        var normSq = 0.0
        for (v in truncated) normSq += (v * v).toDouble()
        assertEquals(1.0, sqrt(normSq), 1e-4)

        val expectedComponent = (2.0 / sqrt(256.0 * 4.0)).toFloat()
        assertEquals(expectedComponent, truncated[0], 1e-5f)
        assertEquals(expectedComponent, truncated[255], 1e-5f)
    }

    @Test
    fun `truncateAndNormalize handles zero vector safely without NaN`() {
        val zero = FloatArray(768)
        val out = EmbeddingGemmaPostProcessor.truncateAndNormalize(zero, targetDim = 256)
        assertEquals(256, out.size)
        assertTrue(out.all { it == 0f && !it.isNaN() })
    }

    @Test
    fun `meanPool averages only unmasked token rows`() {
        val tokens = arrayOf(
            floatArrayOf(2f, 4f, 6f),
            floatArrayOf(4f, 8f, 10f),
            floatArrayOf(999f, 999f, 999f) // masked out padding
        )
        val mask = longArrayOf(1L, 1L, 0L)
        val pooled = EmbeddingGemmaPostProcessor.meanPool(tokens, mask)
        assertArrayEquals(floatArrayOf(3f, 6f, 8f), pooled, 1e-5f)
    }

    @Test
    fun `delegating engine falls back until primary loads and reverts on unload`() = runBlocking {
        val fallback = LocalHeuristicEmbeddingEngine()
        var primaryReady = false
        var shouldLoad = false

        val fakePrimary = object : EmbeddingEngine {
            override val modelId: String = ModelCatalog.EMBEDDING_GEMMA_ID
            override val dimensions: Int = 256
            override val isReady: Boolean get() = primaryReady
            override suspend fun embedDocument(text: String) = FloatArray(256) { 1f }
            override suspend fun embedQuery(query: String) = FloatArray(256) { 2f }
            override suspend fun unload() { primaryReady = false }
        }

        val delegating = DelegatingEmbeddingEngine(
            primary = fakePrimary,
            fallback = fallback,
            ensurePrimaryLoaded = {
                if (shouldLoad) {
                    primaryReady = true
                    true
                } else {
                    false
                }
            }
        )

        assertEquals(fallback.modelId, delegating.modelId)
        val fallbackVec = delegating.embedQuery("vongole")
        assertArrayEquals(fallback.embedQuery("vongole"), fallbackVec, 1e-6f)

        shouldLoad = true
        val primaryVec = delegating.embedQuery("vongole")
        assertEquals(ModelCatalog.EMBEDDING_GEMMA_ID, delegating.modelId)
        assertEquals(2f, primaryVec[0], 1e-6f)

        delegating.unload()
        assertFalse(fakePrimary.isReady)
        assertEquals(fallback.modelId, delegating.modelId)
    }
}
