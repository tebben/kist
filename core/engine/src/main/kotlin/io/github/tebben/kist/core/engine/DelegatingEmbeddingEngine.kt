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
    private val isPrimaryAvailable: () -> Boolean = { false }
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
        try {
            resolveActiveEngine().embedDocument(text)
        } catch (_: IllegalStateException) {
            fallback.embedDocument(text)
        }

    override suspend fun embedQuery(query: String): FloatArray =
        try {
            resolveActiveEngine().embedQuery(query)
        } catch (_: IllegalStateException) {
            fallback.embedQuery(query)
        }

    /** `null` when the selected model has no vision encoder or is not available; never a fallback vector. */
    override suspend fun embedImage(imagePath: String): FloatArray? {
        val engine = resolveActiveEngine()
        if (engine === fallback || !engine.supportsImages) return null
        return try {
            engine.embedImage(imagePath)
        } catch (_: IllegalStateException) {
            null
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
