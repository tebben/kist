package io.github.tebben.kist.core.engine

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Routes embeddings to the selected real model in [primaries] (EmbeddingGemma 300M, or the experimental
 * EmbeddingGemma 2 of ADR 0016) with lazy warm loading and automatic fallback to [fallback] when real weights are
 * unavailable or explicitly unloaded.
 *
 * [selectedPrimaryId] names the model picked in Local Engine; `null` (nothing installed) means the first primary.
 * [isPrimaryAvailable] answers, without loading anything, whether [ensurePrimaryLoaded] is expected to succeed
 * for a model (weights installed, not unloaded by the user, no load error). It drives [indexModelId].
 */
class DelegatingEmbeddingEngine(
    private val primaries: Map<String, EmbeddingEngine>,
    private val fallback: EmbeddingEngine,
    private val selectedPrimaryId: () -> String?,
    private val ensurePrimaryLoaded: suspend (String) -> Boolean,
    private val isPrimaryAvailable: (String) -> Boolean = { false }
) : EmbeddingEngine {

    /** Single-model form (EmbeddingGemma 300M only). */
    constructor(
        primary: EmbeddingEngine,
        fallback: EmbeddingEngine,
        ensurePrimaryLoaded: suspend () -> Boolean,
        isPrimaryAvailable: () -> Boolean = { false }
    ) : this(
        primaries = mapOf(primary.modelId to primary),
        fallback = fallback,
        selectedPrimaryId = { primary.modelId },
        ensurePrimaryLoaded = { ensurePrimaryLoaded() },
        isPrimaryAvailable = { isPrimaryAvailable() }
    )

    init {
        require(primaries.isNotEmpty()) { "at least one primary embedding engine is required" }
    }

    private val resolveMutex = Mutex()

    /** The real model new vectors are meant for; may still be cold. */
    private val primary: EmbeddingEngine
        get() = selectedPrimaryId()?.let { primaries[it] } ?: primaries.values.first()

    override val modelId: String
        get() = primary.let { if (it.isReady) it.modelId else fallback.modelId }

    override val dimensions: Int
        get() = primary.let { if (it.isReady) it.dimensions else fallback.dimensions }

    override val isReady: Boolean
        get() = primary.isReady || fallback.isReady

    override val indexModelId: String
        get() = primary.let { if (it.isReady || isPrimaryAvailable(it.modelId)) it.modelId else fallback.modelId }

    /** True when the selected model reads images and is installed; the hash fallback never does. */
    override val supportsImages: Boolean
        get() = primary.let { it.supportsImages && (it.isReady || isPrimaryAvailable(it.modelId)) }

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
        primaries.values.forEach { it.unload() }
        fallback.unload()
    }

    private suspend fun resolveActiveEngine(): EmbeddingEngine {
        val target = primary
        if (target.isReady) return target
        return resolveMutex.withLock {
            if (target.isReady) return@withLock target
            if (ensurePrimaryLoaded(target.modelId) && target.isReady) target else fallback
        }
    }
}
