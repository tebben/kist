package io.github.tebben.kist.core.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DelegatingLlmEngineTest {

    private class FakeLlm(override val modelId: String) : LlmEngine {
        var ready = false
        var throwOnNext: Throwable? = null
        var generateCalls = 0

        override val isReady: Boolean get() = ready

        override suspend fun generate(prompt: String, maxTokens: Int): String {
            throwOnNext?.let { throwOnNext = null; throw it }
            generateCalls++
            return "$modelId answer [MEM·014]"
        }

        override suspend fun describeImage(imagePath: String, prompt: String): String {
            throwOnNext?.let { throwOnNext = null; throw it }
            return "$modelId caption"
        }

        override suspend fun unload() {
            ready = false
        }
    }

    private val e2b = FakeLlm(ModelCatalog.GEMMA_4_E2B_ID)
    private val e4b = FakeLlm(ModelCatalog.GEMMA_4_E4B_ID)
    private val fallback = StubLlmEngine()
    private var selected: String? = null
    private var loadAllowed = true
    private val loadRequests = mutableListOf<String>()
    private val touches = mutableListOf<String>()

    private val delegating = DelegatingLlmEngine(
        primaries = mapOf(e2b.modelId to e2b, e4b.modelId to e4b),
        fallback = fallback,
        selectedPrimaryId = { selected },
        ensurePrimaryLoaded = { id ->
            loadRequests += id
            if (loadAllowed) {
                if (id == e2b.modelId) e2b.ready = true else e4b.ready = true
            }
            loadAllowed
        },
        onPrimaryUsed = { id -> touches += id }
    )

    @Test
    fun `uses extractive fallback when no real model is installed`() = runBlocking {
        assertFalse(delegating.hasSelectedPrimary)
        assertTrue(delegating.isWarm)
        assertEquals(fallback.modelId, delegating.targetModelId)
        assertNull(delegating.acquirePrimary())
        assertEquals(fallback.modelId, delegating.modelId)
        assertEquals(
            fallback.describeImage("/tmp/a.jpg", "x"),
            delegating.describeImage("/tmp/a.jpg", "x")
        )
        assertTrue(loadRequests.isEmpty())
    }

    @Test
    fun `lazily loads the selected model and touches its idle timer around each call`() = runBlocking {
        selected = e4b.modelId
        assertTrue(delegating.hasSelectedPrimary)
        assertFalse(delegating.isWarm)
        assertEquals(e4b.modelId, delegating.targetModelId)

        val answer = delegating.generate("prompt", 64)

        assertEquals("${e4b.modelId} answer [MEM·014]", answer)
        assertEquals(listOf(e4b.modelId), loadRequests)
        assertEquals(listOf(e4b.modelId, e4b.modelId), touches)
        assertEquals(e4b.modelId, delegating.modelId)
        assertTrue(delegating.isWarm)
        assertEquals(0, e2b.generateCalls)
    }

    @Test
    fun `acquirePrimary returns null when the user suppressed auto-load`() = runBlocking {
        selected = e2b.modelId
        loadAllowed = false

        assertNull(delegating.acquirePrimary())
        assertEquals(fallback.modelId, delegating.modelId)
    }

    @Test
    fun `falls back when the runtime fails mid-inference`() = runBlocking {
        selected = e2b.modelId
        e2b.throwOnNext = IllegalStateException("evicted")

        val answer = delegating.generate("Archive:\n[MEM·001] (2026-01-01 10:00 · Inbox):\nRaw: hello\nQuestion: q", 64)

        assertFalse(answer.contains(e2b.modelId))
        assertTrue(answer.contains("hello"))
    }

    @Test
    fun `propagates coroutine cancellation instead of falling back`() {
        selected = e2b.modelId
        e2b.throwOnNext = CancellationException("cancelled")
        try {
            runBlocking { delegating.generate("prompt", 64) }
            fail("Expected cancellation to propagate")
        } catch (_: CancellationException) {
            // expected
        }
    }

    @Test
    fun `acquired engine is tracked and unload releases every primary`() = runBlocking {
        selected = e2b.modelId
        val acquired = delegating.acquirePrimary()
        assertNotNull(acquired)
        acquired!!.describeImage("/tmp/p.jpg", "caption")
        assertEquals(listOf(e2b.modelId, e2b.modelId), touches)

        delegating.unload()
        assertFalse(e2b.isReady)
        assertEquals(fallback.modelId, delegating.modelId)
    }
}
