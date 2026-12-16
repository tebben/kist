package io.github.tebben.kist.core.data.models

import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import io.github.tebben.kist.core.engine.LlmEngine
import io.github.tebben.kist.core.engine.ManagedModelRuntime
import io.github.tebben.kist.core.model.ModelMemoryTier
import io.github.tebben.kist.core.model.ModelRole
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/**
 * Real on-device [LlmEngine] + [ManagedModelRuntime] for `Gemma 4 E2B / E4B` `.litertlm` bundles via
 * LiteRT-LM (Apache 2.0). Tries the GPU backend (OpenCL on Tensor G3) first and falls back to
 * 4-thread XNNPACK CPU. Every call runs in a fresh, short-lived conversation (single-pass, no chat
 * history) and is serialized through [engineMutex] so idle eviction never frees weights mid-decode.
 */
class LiteRtLmEngine(
    override val modelId: String,
    private val cacheDir: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : LlmEngine, ManagedModelRuntime {

    override val role: ModelRole = ModelRole.LLM_VISION
    override val memoryTier: ModelMemoryTier = ModelMemoryTier.HEAVY

    @Volatile
    override var isLoaded: Boolean = false
        private set

    override val isReady: Boolean
        get() = isLoaded

    /** Backend label of the loaded engine (`GPU` / `CPU`) for logging and diagnostics. */
    @Volatile
    var activeBackend: String? = null
        private set

    private val engineMutex = Mutex()
    private var engine: Engine? = null

    override suspend fun load(modelDirPath: String): Boolean = withContext(ioDispatcher) {
        engineMutex.withLock {
            if (isLoaded && engine != null) return@withLock true
            unloadLocked()

            val modelFile = File(modelDirPath).listFiles { f -> f.isFile && f.name.endsWith(MODEL_EXTENSION) }
                ?.maxByOrNull { it.length() }
                ?: return@withLock false

            runCatching { Engine.setNativeMinLogSeverity(LogSeverity.ERROR) }
            val startMs = System.currentTimeMillis()
            val created = tryCreateEngine(modelFile, gpu = true) ?: tryCreateEngine(modelFile, gpu = false)
                ?: return@withLock false

            engine = created.first
            activeBackend = created.second
            isLoaded = true
            Log.i(LOG_TAG, "LiteRT-LM loaded $modelId on ${created.second} in ${System.currentTimeMillis() - startMs} ms")
            true
        }
    }

    override suspend fun generate(prompt: String, maxTokens: Int): String =
        runConversation(maxTokens) { Contents.of(Content.Text(prompt)) }

    override suspend fun describeImage(imagePath: String, prompt: String): String {
        val jpeg = VisionImagePrep.encodeJpeg(imagePath)
            ?: throw IllegalStateException("Unable to decode image for captioning")
        return runConversation(CAPTION_MAX_TOKENS) {
            Contents.of(Content.ImageBytes(jpeg), Content.Text(prompt))
        }
    }

    override suspend fun unload() {
        engineMutex.withLock { unloadLocked() }
    }

    private suspend fun runConversation(maxTokens: Int, contents: () -> Contents): String =
        withContext(ioDispatcher) {
            engineMutex.withLock {
                val active = engine ?: throw IllegalStateException("LiteRT-LM engine $modelId is not loaded")
                val startMs = System.currentTimeMillis()
                try {
                    active.createConversation(
                        ConversationConfig(
                            samplerConfig = SamplerConfig(TOP_K, TOP_P, TEMPERATURE, SEED),
                            maxOutputToken = maxTokens
                        )
                    ).use { conversation ->
                        val reply = conversation.sendMessage(contents())
                        val text = reply.text()
                        Log.i(LOG_TAG, "LiteRT-LM $modelId reply chars=${text.length} ms=${System.currentTimeMillis() - startMs}")
                        text
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IllegalStateException) {
                    throw e
                } catch (e: RuntimeException) {
                    Log.w(LOG_TAG, "LiteRT-LM inference failed: ${e.message}")
                    throw IllegalStateException("LiteRT-LM inference failed", e)
                } catch (_: OutOfMemoryError) {
                    Log.w(LOG_TAG, "LiteRT-LM OOM during inference; unloading $modelId")
                    unloadLocked()
                    throw IllegalStateException("LiteRT-LM ran out of memory")
                }
            }
        }

    private fun tryCreateEngine(modelFile: File, gpu: Boolean): Pair<Engine, String>? {
        val backendLabel = if (gpu) "GPU" else "CPU"
        val textBackend = if (gpu) Backend.GPU() else Backend.CPU(CPU_THREADS)
        val visionBackend = if (gpu) Backend.GPU() else Backend.CPU(CPU_THREADS)
        cacheDir.mkdirs()
        val config = EngineConfig(
            modelPath = modelFile.absolutePath,
            backend = textBackend,
            visionBackend = visionBackend,
            maxNumTokens = MAX_CONTEXT_TOKENS,
            maxNumImages = 1,
            cacheDir = cacheDir.absolutePath
        )
        var candidate: Engine? = null
        return try {
            candidate = Engine(config)
            candidate.initialize()
            candidate to backendLabel
        } catch (e: RuntimeException) {
            Log.w(LOG_TAG, "LiteRT-LM $backendLabel init failed for $modelId: ${e.message}")
            runCatching { candidate?.close() }
            null
        } catch (_: OutOfMemoryError) {
            Log.w(LOG_TAG, "LiteRT-LM $backendLabel init OOM for $modelId")
            runCatching { candidate?.close() }
            null
        }
    }

    private fun unloadLocked() {
        isLoaded = false
        activeBackend = null
        runCatching { engine?.close() }
        engine = null
    }

    private fun Message.text(): String =
        contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }.trim()

    companion object {
        private const val LOG_TAG = "Kist"
        private const val MODEL_EXTENSION = ".litertlm"
        private const val MAX_CONTEXT_TOKENS = 4_096
        private const val CAPTION_MAX_TOKENS = 96
        private const val CPU_THREADS = 4
        private const val TOP_K = 40
        private const val TOP_P = 0.95
        private const val TEMPERATURE = 0.2
        private const val SEED = 0
    }
}
