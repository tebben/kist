package io.github.tebben.kist.core.engine

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DelegatingOcrEngineTest {

    @Test
    fun `delegates to fallback until primary loads and reverts when evicted`() = runBlocking {
        val fallback = StubOcrEngine()
        var primaryReady = false
        var shouldLoad = false
        var throwOnNextCall = false
        var touchCount = 0

        val fakePrimary = object : OcrEngine {
            override val modelId: String = ModelCatalog.PADDLE_OCR_ID
            override val isReady: Boolean get() = primaryReady

            override suspend fun recognizeText(imagePath: String): String {
                if (throwOnNextCall) {
                    throwOnNextCall = false
                    primaryReady = false
                    throw IllegalStateException("Evicted mid-inference")
                }
                return "COOLBLUE\nTOTAAL EUR 649,00"
            }

            override suspend fun unload() {
                primaryReady = false
            }
        }

        val delegating = DelegatingOcrEngine(
            primary = fakePrimary,
            fallback = fallback,
            ensurePrimaryLoaded = {
                if (shouldLoad) {
                    primaryReady = true
                    true
                } else {
                    false
                }
            },
            onPrimaryUsed = { touchCount++ }
        )

        assertEquals(StubOcrEngine.DEFAULT_MODEL_ID, delegating.modelId)
        assertEquals("", delegating.recognizeText("/tmp/receipt.jpg"))
        assertEquals(0, touchCount)

        shouldLoad = true
        val text = delegating.recognizeText("/tmp/receipt.jpg")
        assertTrue(text.contains("COOLBLUE"))
        assertEquals(ModelCatalog.PADDLE_OCR_ID, delegating.modelId)
        assertEquals(2, touchCount)

        throwOnNextCall = true
        shouldLoad = false
        assertEquals("", delegating.recognizeText("/tmp/receipt.jpg"))

        delegating.unload()
        assertFalse(fakePrimary.isReady)
        assertEquals(StubOcrEngine.DEFAULT_MODEL_ID, delegating.modelId)
    }

    @Test
    fun `a loaded engine that fails says so instead of reading nothing`() = runBlocking {
        val broken = object : OcrEngine {
            override val modelId = ModelCatalog.PADDLE_OCR_ID
            override val isReady = true
            override suspend fun recognizeText(imagePath: String): String = throw IllegalStateException("tensor error")
            override suspend fun unload() = Unit
        }
        val failure = runCatching { DelegatingOcrEngine(broken, StubOcrEngine(), ensurePrimaryLoaded = { true }).read("/tmp/a.jpg") }
        assertTrue(failure.exceptionOrNull() is OcrFailedException)
    }
}
