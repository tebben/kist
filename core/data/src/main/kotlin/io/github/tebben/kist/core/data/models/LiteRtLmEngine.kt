package io.github.tebben.kist.core.data.models

import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import io.github.tebben.kist.core.engine.StreamAccumulator
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException

/**
 * Real on-device [LlmEngine] + [ManagedModelRuntime] for `Gemma 4 E2B / E4B` `.litertlm` bundles via
 * LiteRT-LM (Apache 2.0). Tries the GPU backend (OpenCL on Tensor G3) first and falls back to
 * 4-thread XNNPACK CPU. Every call runs in a fresh, short-lived conversation (single-pass, no chat
 * history) and is serialized through [engineMutex] so idle eviction never frees weights mid-decode.
 *
 * Ask ([generateInteractive]) streams its reply and goes first: it cancels a background caption that is
 * decoding, takes the (fair, first-come) lock next, and the cancelled caption re-runs right after it.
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

    /** Interactive (Ask) calls waiting for or holding the engine; background work yields while this is > 0. */
    private val interactiveCalls = AtomicInteger(0)

    /** The background conversation now decoding, so an Ask can cancel it. */
    @Volatile
    private var backgroundConversation: Conversation? = null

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

    override suspend fun generateInteractive(
        prompt: String,
        maxTokens: Int,
        imagePaths: List<String>,
        systemPrompt: String?,
        onPartial: (String) -> Unit
    ): String {
        interactiveCalls.incrementAndGet()
        try {
            // Pre-empt a caption in progress; it notices and re-runs once this answer is done.
            backgroundConversation?.let { runCatching { it.cancelProcess() } }
            return withContext(ioDispatcher) {
                val encodedJpeg = imagePaths.take(MAX_INTERACTIVE_IMAGES)
                    .firstNotNullOfOrNull { path -> runCatching { VisionImagePrep.encodeJpeg(path) }.getOrNull() }
                if (imagePaths.isNotEmpty() && encodedJpeg == null) {
                    Log.w(LOG_TAG, "LiteRT-LM interactive image prep failed; falling back to text-only")
                }
                currentCoroutineContext().ensureActive()
                val contents = if (encodedJpeg != null) {
                    Contents.of(Content.ImageBytes(encodedJpeg), Content.Text(prompt))
                } else {
                    Contents.of(Content.Text(prompt))
                }
                engineMutex.withLock {
                    currentCoroutineContext().ensureActive()
                    val active = engine ?: throw IllegalStateException("LiteRT-LM engine $modelId is not loaded")
                    val startMs = System.currentTimeMillis()
                    try {
                        active.createConversation(conversationConfig(maxTokens, systemPrompt)).use { conversation ->
                            val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                                if (cause is CancellationException) {
                                    runCatching { conversation.cancelProcess() }
                                }
                            }
                            try {
                                val text = StringBuilder()
                                conversation.sendMessageAsync(contents).collect { chunk ->
                                    currentCoroutineContext().ensureActive()
                                    StreamAccumulator.append(text, chunk.text(trim = false))
                                    onPartial(text.toString())
                                }
                                Log.i(
                                    LOG_TAG,
                                    "LiteRT-LM $modelId streamed chars=${text.length} images=${if (encodedJpeg != null) 1 else 0} ms=${System.currentTimeMillis() - startMs}"
                                )
                                text.toString().trim()
                            } finally {
                                cancelHandle?.dispose()
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: IllegalStateException) {
                        currentCoroutineContext().ensureActive()
                        throw e
                    } catch (e: RuntimeException) {
                        currentCoroutineContext().ensureActive()
                        Log.w(LOG_TAG, "LiteRT-LM streaming failed: ${e.message}")
                        throw IllegalStateException("LiteRT-LM inference failed", e)
                    } catch (_: OutOfMemoryError) {
                        Log.w(LOG_TAG, "LiteRT-LM OOM during inference; unloading $modelId")
                        unloadLocked()
                        throw IllegalStateException("LiteRT-LM ran out of memory")
                    }
                }
            }
        } finally {
            interactiveCalls.decrementAndGet()
        }
    }

    override suspend fun describeImage(imagePath: String, prompt: String): String =
        describeImage(imagePath, prompt, CAPTION_MAX_TOKENS)

    override suspend fun describeImage(imagePath: String, prompt: String, maxTokens: Int): String {
        val jpeg = VisionImagePrep.encodeJpeg(imagePath)
            ?: throw IllegalStateException("Unable to decode image for captioning")
        return runConversation(maxTokens) {
            Contents.of(Content.ImageBytes(jpeg), Content.Text(prompt))
        }
    }

    override suspend fun unload() {
        engineMutex.withLock { unloadLocked() }
    }

    /**
     * Background call (captions, summaries). If an Ask arrives while it decodes, the conversation is cancelled
     * and this call waits behind the Ask on the fair [engineMutex], then runs again from the start.
     */
    private suspend fun runConversation(maxTokens: Int, contents: () -> Contents): String =
        withContext(ioDispatcher) {
            var outcome: String? = null
            while (outcome == null) {
                outcome = engineMutex.withLock { runBackgroundOnce(maxTokens, contents) }
                if (outcome == null) {
                    Log.i(LOG_TAG, "LiteRT-LM $modelId background call yielded to Ask; re-running after it")
                    // Let the Ask reach the lock queue first; the fair mutex then serves it before this retry.
                    delay(YIELD_BACKOFF_MS)
                }
            }
            outcome
        }

    /** One attempt under [engineMutex]; `null` when an Ask pre-empted it. */
    private fun runBackgroundOnce(maxTokens: Int, contents: () -> Contents): String? {
        if (interactiveCalls.get() > 0) return null
        val active = engine ?: throw IllegalStateException("LiteRT-LM engine $modelId is not loaded")
        val startMs = System.currentTimeMillis()
        try {
            active.createConversation(conversationConfig(maxTokens)).use { conversation ->
                backgroundConversation = conversation
                try {
                    // An Ask that started between the check above and publishing the conversation saw no
                    // conversation to cancel; yield to it here instead.
                    if (interactiveCalls.get() > 0) return null
                    val reply = try {
                        conversation.sendMessage(contents())
                    } catch (e: RuntimeException) {
                        if (interactiveCalls.get() > 0) return null
                        throw e
                    }
                    if (interactiveCalls.get() > 0) return null
                    val text = reply.text()
                    Log.i(LOG_TAG, "LiteRT-LM $modelId reply chars=${text.length} ms=${System.currentTimeMillis() - startMs}")
                    return text
                } finally {
                    backgroundConversation = null
                }
            }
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

    /** [systemPrompt] goes in Gemma's system turn, so role and rules stay apart from the records and question. */
    private fun conversationConfig(maxTokens: Int, systemPrompt: String? = null) = ConversationConfig(
        systemInstruction = systemPrompt?.takeIf { it.isNotBlank() }?.let { Contents.of(Content.Text(it)) },
        samplerConfig = SamplerConfig(TOP_K, TOP_P, TEMPERATURE, SEED),
        maxOutputToken = maxTokens
    )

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

    private fun Message.text(trim: Boolean = true): String =
        contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }.let { if (trim) it.trim() else it }

    companion object {
        private const val LOG_TAG = "Kist"
        private const val MODEL_EXTENSION = ".litertlm"
        private const val MAX_CONTEXT_TOKENS = 4_096
        private const val MAX_INTERACTIVE_IMAGES = 1
        private const val CAPTION_MAX_TOKENS = 96
        private const val CPU_THREADS = 4
        private const val TOP_K = 40
        private const val TOP_P = 0.95
        private const val TEMPERATURE = 0.2
        private const val SEED = 0
        private const val YIELD_BACKOFF_MS = 50L
    }
}
