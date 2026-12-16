package io.github.tebben.kist.core.engine

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Routes embeddings to [primary] (e.g., ONNX EmbeddingGemma 300M) with lazy warm loading
 * and automatic fallback to [fallback] when real weights are unavailable or explicitly unloaded.
 *
 * [isPrimaryAvailable] answers, without loading anything, whether [ensurePrimaryLoaded] is expected to
 * succeed (weights installed, not unloaded by the user, no load error). It drives [indexModelId].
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
