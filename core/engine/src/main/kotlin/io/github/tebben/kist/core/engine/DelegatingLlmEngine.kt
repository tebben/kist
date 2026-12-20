package io.github.tebben.kist.core.engine

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException

/**
 * Routes generation to the user-selected real on-device model (e.g., `Gemma 4 E2B` / `E4B` via LiteRT-LM)
 * among [primaries], lazily loading it through the heavy-tier lifecycle, and falls back to the
 * deterministic extractive [fallback] when no weights are installed, the user unloaded the model,
 * or the runtime fails mid-inference.
 */
class DelegatingLlmEngine(
    private val primaries: Map<String, LlmEngine>,
    private val fallback: LlmEngine,
    private val selectedPrimaryId: () -> String?,
    private val ensurePrimaryLoaded: suspend (modelId: String) -> Boolean,
    private val onPrimaryUsed: suspend (modelId: String) -> Unit = {},
    /** Marks the primary busy for the length of each call so idle eviction waits for it. */
    private val useTracker: ModelUseTracker = ModelUseTracker.NONE
) : LlmEngine {

    private val resolveMutex = Mutex()

    override val modelId: String
        get() = readyPrimary()?.modelId ?: fallback.modelId

    override val isReady: Boolean
        get() = readyPrimary() != null || fallback.isReady

    override val targetModelId: String
        get() = selectedPrimaryId()?.takeIf { it in primaries } ?: fallback.modelId

    override val isWarm: Boolean
        get() = !hasSelectedPrimary || readyPrimary() != null

    override suspend fun warmUp() {
        acquirePrimary()
    }

    /** True when a real model is installed & selected (it may still need loading into RAM). */
    val hasSelectedPrimary: Boolean
        get() = selectedPrimaryId()?.let { it in primaries } == true

    override suspend fun generate(prompt: String, maxTokens: Int): String {
        val primary = acquirePrimary() ?: return fallback.generate(prompt, maxTokens)
        return try {
            primary.generate(prompt, maxTokens)
        } catch (e: CancellationException) {
            throw e
        } catch (_: IllegalStateException) {
            fallback.generate(prompt, maxTokens)
        }
    }

    override suspend fun generateInteractive(
        prompt: String,
        maxTokens: Int,
        imagePaths: List<String>,
        systemPrompt: String?,
        onPartial: (String) -> Unit
    ): String {
        val primary = acquirePrimary() ?: return fallback.generateInteractive(prompt, maxTokens, imagePaths, systemPrompt, onPartial)
        return try {
            primary.generateInteractive(prompt, maxTokens, imagePaths, systemPrompt, onPartial)
        } catch (e: CancellationException) {
            throw e
        } catch (_: IllegalStateException) {
            fallback.generateInteractive(prompt, maxTokens, imagePaths, systemPrompt, onPartial)
        }
    }

    override suspend fun describeImage(imagePath: String, prompt: String): String {
        val primary = acquirePrimary() ?: return fallback.describeImage(imagePath, prompt)
        return try {
            primary.describeImage(imagePath, prompt)
        } catch (e: CancellationException) {
            throw e
        } catch (_: IllegalStateException) {
            fallback.describeImage(imagePath, prompt)
        }
    }

    override suspend fun describeImage(imagePath: String, prompt: String, maxTokens: Int): String {
        val primary = acquirePrimary() ?: return fallback.describeImage(imagePath, prompt, maxTokens)
        return try {
            primary.describeImage(imagePath, prompt, maxTokens)
        } catch (e: CancellationException) {
            throw e
        } catch (_: IllegalStateException) {
            fallback.describeImage(imagePath, prompt, maxTokens)
        }
    }

    override suspend fun unload() {
        primaries.values.forEach { it.unload() }
        fallback.unload()
    }

    /**
     * Returns the selected real engine — loaded, ready, and wrapped so every call refreshes its heavy-tier
     * idle timer — or `null` when only the fallback is usable. Background enrichment relies on this so
     * stub output is never persisted as AI-derived metadata. Failures surface as [IllegalStateException].
     */
    suspend fun acquirePrimary(): LlmEngine? {
        val engine = readyPrimary() ?: resolveMutex.withLock {
            readyPrimary() ?: loadSelectedPrimary()
        }
        return engine?.let { TrackedLlmEngine(it, onPrimaryUsed, useTracker) }
    }

    private suspend fun loadSelectedPrimary(): LlmEngine? {
        val id = selectedPrimaryId() ?: return null
        val engine = primaries[id] ?: return null
        return if (ensurePrimaryLoaded(id) && engine.isReady) engine else null
    }

    private fun readyPrimary(): LlmEngine? {
        val id = selectedPrimaryId() ?: return null
        return primaries[id]?.takeIf { it.isReady }
    }

    /** Touches the lifecycle idle timer before and after each inference on [delegate] and marks it busy meanwhile. */
    private class TrackedLlmEngine(
        private val delegate: LlmEngine,
        private val onUsed: suspend (String) -> Unit,
        private val tracker: ModelUseTracker
    ) : LlmEngine {
        override val modelId: String get() = delegate.modelId
        override val isReady: Boolean get() = delegate.isReady

        override suspend fun generate(prompt: String, maxTokens: Int): String =
            tracked { delegate.generate(prompt, maxTokens) }

        override suspend fun generateInteractive(
            prompt: String,
            maxTokens: Int,
            imagePaths: List<String>,
            systemPrompt: String?,
            onPartial: (String) -> Unit
        ): String =
            tracked { delegate.generateInteractive(prompt, maxTokens, imagePaths, systemPrompt, onPartial) }

        override suspend fun describeImage(imagePath: String, prompt: String): String =
            tracked { delegate.describeImage(imagePath, prompt) }

        override suspend fun describeImage(imagePath: String, prompt: String, maxTokens: Int): String =
            tracked { delegate.describeImage(imagePath, prompt, maxTokens) }

        override suspend fun unload() = delegate.unload()

        private suspend fun <T> tracked(block: suspend () -> T): T {
            onUsed(delegate.modelId)
            val result = tracker.inUse(delegate.modelId) { block() }
            onUsed(delegate.modelId)
            return result
        }
    }
}
