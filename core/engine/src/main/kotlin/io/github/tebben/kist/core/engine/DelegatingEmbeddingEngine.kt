package io.github.tebben.kist.core.engine

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Routes embeddings to the real [primary] model (EmbeddingGemma 2, ADR 0016) with lazy warm loading and automatic
 * fallback to [fallback] when real weights are unavailable or explicitly unloaded.
 *
 * [isPrimaryAvailable] answers, without loading anything, whether [ensurePrimaryLoaded] is expected to succeed
 * (weights installed, not unloaded by the user, no load error). It drives [indexModelId] and [supportsImages].
 */
class DelegatingEmbeddingEngine(
    private val primary: EmbeddingEngine,
    private val fallback: EmbeddingEngine,
    private val ensurePrimaryLoaded: suspend () -> Boolean,
    private val isPrimaryAvailable: () -> Boolean = { false },
    /** Marks the primary busy for the length of each call so idle eviction waits for it. */
    private val useTracker: ModelUseTracker = ModelUseTracker.NONE
) : EmbeddingEngine {

    private val resolveMutex = Mutex()

    override val modelId: String
        get() = if (primary.isReady) primary.modelId else fallback.modelId

    override val dimensions: Int
        get() = if (primary.isReady) primary.dimensions else fallback.dimensions

    override val isReady: Boolean
        get() = primary.isReady || fallback.isReady

    override val indexModelId: String
        get() = if (primary.isReady || isPrimaryAvailable()) primary.modelId else fallback.modelId

    /** True when the real model reads images and is installed; the hash fallback never does. */
    override val supportsImages: Boolean
        get() = primary.supportsImages && (primary.isReady || isPrimaryAvailable())

    override suspend fun embedDocument(text: String): FloatArray =
        withPrimaryOrFallback({ it.embedDocument(text) }, { fallback.embedDocument(text) })

    override suspend fun embedQuery(query: String): FloatArray =
        withPrimaryOrFallback({ it.embedQuery(query) }, { fallback.embedQuery(query) })

    /** `null` when the selected model has no vision encoder or is not available; never a fallback vector. */
    override suspend fun embedImage(imagePath: String): FloatArray? = useTracker.inUse(primary.modelId) {
        suspend fun attempt(): FloatArray? {
            val engine = resolveActiveEngine()
            if (engine === fallback || !engine.supportsImages) return null
            return engine.embedImage(imagePath)
        }
        try {
            attempt()
        } catch (_: IllegalStateException) {
            if (primary.isReady) {
                null
            } else {
                try {
                    attempt()
                } catch (_: IllegalStateException) {
                    null
                }
            }
        }
    }

    /**
     * Runs [call] on the primary while marked busy. When the primary was unloaded between resolving and running
     * (idle eviction or memory pressure), loads it once more before falling back, so a batch never mixes in
     * hash vectors just because the model went idle.
     */
    private suspend fun withPrimaryOrFallback(
        call: suspend (EmbeddingEngine) -> FloatArray,
        onFallback: suspend () -> FloatArray
    ): FloatArray = useTracker.inUse(primary.modelId) {
        val engine = resolveActiveEngine()
        try {
            call(engine)
        } catch (_: IllegalStateException) {
            if (engine === fallback || primary.isReady) {
                onFallback()
            } else {
                try {
                    call(resolveActiveEngine())
                } catch (_: IllegalStateException) {
                    onFallback()
                }
            }
        }
    }

    override suspend fun unload() {
        primary.unload()
        fallback.unload()
    }

    private suspend fun resolveActiveEngine(): EmbeddingEngine {
        if (primary.isReady) return primary
        return resolveMutex.withLock {
            if (primary.isReady) return@withLock primary
            if (ensurePrimaryLoaded() && primary.isReady) primary else fallback
        }
    }
}
