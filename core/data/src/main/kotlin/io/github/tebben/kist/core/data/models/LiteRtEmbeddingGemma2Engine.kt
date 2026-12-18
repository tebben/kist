package io.github.tebben.kist.core.data.models

import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.EmbeddingEngineConfig
import com.google.ai.edge.litertlm.EmbeddingOptions
import com.google.ai.edge.litertlm.InputData
import io.github.tebben.kist.core.engine.EmbeddingEngine
import io.github.tebben.kist.core.engine.EmbeddingGemma2Prompts
import io.github.tebben.kist.core.engine.EmbeddingGemmaPostProcessor
import io.github.tebben.kist.core.engine.ManagedModelRuntime
import io.github.tebben.kist.core.engine.ModelCatalog
import io.github.tebben.kist.core.model.ModelMemoryTier
import io.github.tebben.kist.core.model.ModelRole
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import com.google.ai.edge.litertlm.EmbeddingEngine as LiteRtEmbeddingEngine

/**
 * On-device [EmbeddingEngine] + [ManagedModelRuntime] for EmbeddingGemma 2 (text + vision, ADR 0016) through the
 * LiteRT-LM runtime Kist already ships for Gemma 4. Text and photos land in one 768-dim space, so a query like
 * "rode fiets" can find a photo of a red bike whose caption never says so. Text reads up to [MAX_INPUT_TOKENS]
 * tokens, so long notes and PDFs count further in.
 *
 * Runs strictly on CPU (`Backend.CPU(CPU_THREADS)`) for both text and vision. In `litertlm-android` `0.19.1`,
 * `ml_drift_gpu_accelerator` stores a single process-global raw pointer to `LiteRtEnvironment` that is
 * overwritten by whichever GPU engine initializes last and never cleared or ref-counted on `close()`. Running
 * both EmbeddingGemma 2 (`WARM`) and Gemma 4 (`HEAVY`, [LiteRtLmEngine]) on `Backend.GPU()` leaves that pointer
 * dangling when one unloads (idle eviction or `onTrimMemory`), crashing the next `embedImage()` (or
 * `describeImage()`) with `SIGSEGV` in `gpu_environment.cc`. Keeping EmbeddingGemma 2 on CPU makes Gemma 4 the
 * sole LiteRT-LM GPU engine in the process and lets EmbeddingGemma 2 stay warm across Gemma 4 evictions.
 * Calls are serialized through [engineMutex] so an unload never frees weights mid-call.
 */
class LiteRtEmbeddingGemma2Engine(
    private val cacheDir: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : EmbeddingEngine, ManagedModelRuntime {

    override val modelId: String = ModelCatalog.EMBEDDING_GEMMA_2_ID
    override val dimensions: Int = DIMENSIONS
    override val role: ModelRole = ModelRole.EMBEDDING
    override val memoryTier: ModelMemoryTier = ModelMemoryTier.WARM
    override val supportsImages: Boolean = true

    @Volatile
    override var isLoaded: Boolean = false
        private set

    override val isReady: Boolean
        get() = isLoaded

    /** `"CPU"` once loaded, or `null` when unloaded; used for logs. */
    @Volatile
    var activeBackend: String? = null
        private set

    private val engineMutex = Mutex()
    private var engine: LiteRtEmbeddingEngine? = null

    override suspend fun load(modelDirPath: String): Boolean = withContext(ioDispatcher) {
        engineMutex.withLock {
            if (isLoaded && engine != null) return@withLock true
            unloadLocked()
            val modelFile = File(modelDirPath).listFiles { f -> f.isFile && f.name.endsWith(MODEL_EXTENSION) }
                ?.maxByOrNull { it.length() }
                ?: return@withLock false
            val startMs = System.currentTimeMillis()
            val created = tryCreate(modelFile) ?: return@withLock false
            engine = created
            activeBackend = BACKEND_LABEL_CPU
            isLoaded = true
            Log.i(LOG_TAG, "EmbeddingGemma 2 loaded on $BACKEND_LABEL_CPU in ${System.currentTimeMillis() - startMs} ms")
            true
        }
    }

    override suspend fun embedDocument(text: String): FloatArray =
        embedText(EmbeddingGemma2Prompts.formatDocument(EmbeddingGemma2Prompts.clip(text, MAX_DOCUMENT_CHARS)))

    override suspend fun embedQuery(query: String): FloatArray =
        embedText(EmbeddingGemma2Prompts.formatQuery(EmbeddingGemma2Prompts.clip(query, MAX_DOCUMENT_CHARS)))

    override suspend fun embedImage(imagePath: String): FloatArray? {
        val jpeg = VisionImagePrep.encodeJpeg(imagePath) ?: return null
        return compute(listOf(InputData.Image(jpeg)), label = "image")
    }

    override suspend fun unload() {
        engineMutex.withLock { unloadLocked() }
    }

    /**
     * The character cap is a guess at the token count (Dutch and English average 3 to 4 characters per token);
     * when the runtime still rejects the input as too long, retry once on the first half.
     */
    private suspend fun embedText(formatted: String): FloatArray =
        try {
            compute(listOf(InputData.Text(formatted)), label = "text")
        } catch (e: IllegalStateException) {
            if (formatted.length < RETRY_MIN_CHARS || !isLoaded) throw e
            Log.w(LOG_TAG, "EmbeddingGemma 2 rejected ${formatted.length} chars; retrying on the first half")
            compute(listOf(InputData.Text(EmbeddingGemma2Prompts.clip(formatted, formatted.length / 2))), label = "text")
        }

    private suspend fun compute(inputs: List<InputData>, label: String): FloatArray = withContext(ioDispatcher) {
        engineMutex.withLock {
            val active = engine ?: throw IllegalStateException("EmbeddingGemma 2 is not loaded")
            val startMs = System.currentTimeMillis()
            val raw = try {
                active.computeEmbedding(inputs, EmbeddingOptions(normalize = true, outputSize = DIMENSIONS)).embedding
            } catch (e: RuntimeException) {
                Log.w(LOG_TAG, "EmbeddingGemma 2 $label embedding failed: ${e.message}")
                throw IllegalStateException("EmbeddingGemma 2 embedding failed", e)
            } catch (_: OutOfMemoryError) {
                Log.w(LOG_TAG, "EmbeddingGemma 2 OOM; unloading")
                unloadLocked()
                throw IllegalStateException("EmbeddingGemma 2 ran out of memory")
            }
            Log.d(LOG_TAG, "EmbeddingGemma 2 $label dims=${raw.size} ms=${System.currentTimeMillis() - startMs}")
            // Unit length at [DIMENSIONS] even if the runtime ignored outputSize or normalize.
            EmbeddingGemmaPostProcessor.truncateAndNormalize(raw, DIMENSIONS)
        }
    }

    internal fun buildEngineConfig(modelFile: File): EmbeddingEngineConfig = EmbeddingEngineConfig(
        modelPath = modelFile.absolutePath,
        backend = Backend.CPU(CPU_THREADS),
        visionBackend = Backend.CPU(CPU_THREADS),
        // The text+vision bundle has no audio encoder; leave its backend unset.
        audioBackend = null,
        cacheDir = cacheDir.absolutePath,
        maxInputLength = MAX_INPUT_TOKENS
    )

    private fun tryCreate(modelFile: File): LiteRtEmbeddingEngine? {
        cacheDir.mkdirs()
        val config = buildEngineConfig(modelFile)
        var candidate: LiteRtEmbeddingEngine? = null
        return try {
            candidate = LiteRtEmbeddingEngine(config)
            candidate.initialize()
            candidate
        } catch (e: RuntimeException) {
            Log.w(LOG_TAG, "EmbeddingGemma 2 $BACKEND_LABEL_CPU init failed: ${e.message}")
            runCatching { candidate?.close() }
            null
        } catch (_: OutOfMemoryError) {
            Log.w(LOG_TAG, "EmbeddingGemma 2 $BACKEND_LABEL_CPU init OOM")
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

    companion object {
        private const val LOG_TAG = "Kist"
        private const val MODEL_EXTENSION = ".litertlm"
        private const val BACKEND_LABEL_CPU = "CPU"
        internal const val CPU_THREADS = 4

        /** Full Matryoshka width; stored as symmetric int8 (ADR 0020: ~780 B in RAM, ~775 B on disk, ~15,6 MB at 20 000 memories). */
        const val DIMENSIONS = 768

        /**
         * Of the model's 8 192-token window, half: attention cost grows with the square of the length and indexing
         * runs on the phone. 4 096 tokens is about 3 000 words, against 350 for EmbeddingGemma 300M.
         */
        const val MAX_INPUT_TOKENS = 4_096
        private const val MAX_DOCUMENT_CHARS = 13_000
        private const val RETRY_MIN_CHARS = 2_000
    }
}
