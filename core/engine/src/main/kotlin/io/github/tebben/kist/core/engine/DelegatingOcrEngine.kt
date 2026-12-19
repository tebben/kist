package io.github.tebben.kist.core.engine

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Routes OCR calls to [primary] (e.g., ONNX PaddleOCR Mobile) with lazy heavy-tier loading
 * and automatic fallback to [fallback] when weights are unavailable or evicted from RAM.
 */
class DelegatingOcrEngine(
    private val primary: OcrEngine,
    private val fallback: OcrEngine,
    private val ensurePrimaryLoaded: suspend () -> Boolean,
    private val onPrimaryUsed: suspend () -> Unit = {},
    /** Marks the primary busy for the length of each call so idle eviction waits for it. */
    private val useTracker: ModelUseTracker = ModelUseTracker.NONE
) : OcrEngine {

    private val resolveMutex = Mutex()

    override val modelId: String
        get() = if (primary.isReady) primary.modelId else fallback.modelId

    override val isReady: Boolean
        get() = primary.isReady || fallback.isReady

    override suspend fun recognizeText(imagePath: String): String {
        val active = resolveActiveEngine()
        return if (active === primary) {
            try {
                onPrimaryUsed()
                val text = useTracker.inUse(primary.modelId) { primary.recognizeText(imagePath) }
                onPrimaryUsed()
                text
            } catch (_: IllegalStateException) {
                fallback.recognizeText(imagePath)
            }
        } else {
            fallback.recognizeText(imagePath)
        }
    }

    override suspend fun unload() {
        primary.unload()
        fallback.unload()
    }

    private suspend fun resolveActiveEngine(): OcrEngine {
        if (primary.isReady) return primary
        return resolveMutex.withLock {
            if (primary.isReady) return@withLock primary
            if (ensurePrimaryLoaded() && primary.isReady) primary else fallback
        }
    }
}
