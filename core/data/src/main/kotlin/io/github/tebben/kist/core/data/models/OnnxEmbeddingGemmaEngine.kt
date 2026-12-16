package io.github.tebben.kist.core.data.models

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import io.github.tebben.kist.core.engine.EmbeddingEngine
import io.github.tebben.kist.core.engine.EmbeddingGemmaPostProcessor
import io.github.tebben.kist.core.engine.EmbeddingGemmaPrompts
import io.github.tebben.kist.core.engine.HfBpeTokenizer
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
import java.io.IOException

/**
 * Real on-device [EmbeddingEngine] + [ManagedModelRuntime] backed by ONNX Runtime (`EmbeddingGemma 300M`).
 * Loads external `.onnx_data` weights directly from disk and outputs Matryoshka 256-dim unit vectors.
 */
class OnnxEmbeddingGemmaEngine(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default
) : EmbeddingEngine, ManagedModelRuntime {

    override val modelId: String = ModelCatalog.EMBEDDING_GEMMA_ID
    override val dimensions: Int = EmbeddingGemmaPostProcessor.MATRYOSHKA_DIM
    override val role: ModelRole = ModelRole.EMBEDDING
    override val memoryTier: ModelMemoryTier = ModelMemoryTier.WARM

    @Volatile
    override var isLoaded: Boolean = false
        private set

    override val isReady: Boolean
        get() = isLoaded

    private val sessionMutex = Mutex()
    private var ortSession: OrtSession? = null
    private var tokenizer: HfBpeTokenizer? = null
    private var outputName: String = DEFAULT_OUTPUT_NAME

    override suspend fun load(modelDirPath: String): Boolean = withContext(ioDispatcher) {
        sessionMutex.withLock {
            if (isLoaded && ortSession != null && tokenizer != null) {
                return@withLock true
            }
            unloadLocked()

            val dir = File(modelDirPath)
            val modelFile = File(dir, MODEL_FILE_NAME)
            val dataFile = File(dir, MODEL_DATA_FILE_NAME)
            val tokenizerFile = File(dir, TOKENIZER_FILE_NAME)
            if (!modelFile.isFile || !dataFile.isFile || !tokenizerFile.isFile) {
                return@withLock false
            }

            try {
                val loadedTokenizer = HfBpeTokenizer.fromFile(tokenizerFile)
                val env = OrtEnvironment.getEnvironment()
                val session = OrtSession.SessionOptions().use { opts ->
                    opts.setIntraOpNumThreads(INTRA_OP_THREADS)
                    opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                    env.createSession(modelFile.absolutePath, opts)
                }
                val outputs = session.outputNames
                val chosenOutput = when {
                    DEFAULT_OUTPUT_NAME in outputs -> DEFAULT_OUTPUT_NAME
                    TOKEN_EMBEDDINGS_NAME in outputs -> TOKEN_EMBEDDINGS_NAME
                    LAST_HIDDEN_STATE_NAME in outputs -> LAST_HIDDEN_STATE_NAME
                    else -> outputs.firstOrNull() ?: DEFAULT_OUTPUT_NAME
                }

                tokenizer = loadedTokenizer
                ortSession = session
                outputName = chosenOutput
                isLoaded = true
                true
            } catch (_: IOException) {
                unloadLocked()
                false
            } catch (_: IllegalArgumentException) {
                unloadLocked()
                false
            } catch (_: IllegalStateException) {
                unloadLocked()
                false
            } catch (_: OrtException) {
                unloadLocked()
                false
            }
        }
    }

    override suspend fun embedDocument(text: String): FloatArray =
        embedFormatted(EmbeddingGemmaPrompts.formatDocument(text))

    override suspend fun embedQuery(query: String): FloatArray =
        embedFormatted(EmbeddingGemmaPrompts.formatQuery(query))

    override suspend fun unload() {
        sessionMutex.withLock {
            unloadLocked()
        }
    }

    private suspend fun embedFormatted(formattedText: String): FloatArray = withContext(computeDispatcher) {
        sessionMutex.withLock {
            val session = ortSession ?: throw IllegalStateException("EmbeddingGemma session is not loaded")
            val activeTokenizer = tokenizer ?: throw IllegalStateException("EmbeddingGemma tokenizer is not loaded")

            val encoded = activeTokenizer.encode(formattedText, maxLength = MAX_SEQUENCE_TOKENS)
            val env = OrtEnvironment.getEnvironment()
            val inputs = LinkedHashMap<String, OnnxTensor>(3)

            try {
                val inputNames = session.inputNames
                if (INPUT_IDS_NAME in inputNames || inputNames.isEmpty()) {
                    inputs[INPUT_IDS_NAME] = OnnxTensor.createTensor(env, arrayOf(encoded.inputIds))
                }
                if (ATTENTION_MASK_NAME in inputNames) {
                    inputs[ATTENTION_MASK_NAME] = OnnxTensor.createTensor(env, arrayOf(encoded.attentionMask))
                }
                if (POSITION_IDS_NAME in inputNames) {
                    val posIds = LongArray(encoded.inputIds.size) { it.toLong() }
                    inputs[POSITION_IDS_NAME] = OnnxTensor.createTensor(env, arrayOf(posIds))
                }

                val rawVector = session.run(inputs, setOf(outputName)).use { result ->
                    extractSentenceVector(result.get(0).value, encoded.attentionMask)
                }
                EmbeddingGemmaPostProcessor.truncateAndNormalize(rawVector, targetDim = dimensions)
            } finally {
                for (tensor in inputs.values) {
                    runCatching { tensor.close() }
                }
            }
        }
    }

    private fun extractSentenceVector(rawValue: Any?, attentionMask: LongArray): FloatArray {
        return when (rawValue) {
            is FloatArray -> rawValue
            is Array<*> -> {
                val first = rawValue.firstOrNull()
                when (first) {
                    is FloatArray -> first
                    is Array<*> -> {
                        val tokenRows = Array(first.size) { idx ->
                            first[idx] as? FloatArray ?: FloatArray(0)
                        }
                        EmbeddingGemmaPostProcessor.meanPool(tokenRows, attentionMask)
                    }
                    else -> throw IllegalStateException("Unexpected ONNX output tensor element type")
                }
            }
            else -> throw IllegalStateException("Unexpected ONNX output value type")
        }
    }

    private fun unloadLocked() {
        isLoaded = false
        tokenizer = null
        outputName = DEFAULT_OUTPUT_NAME
        runCatching { ortSession?.close() }
        ortSession = null
    }

    companion object {
        private const val MODEL_FILE_NAME = "model_q4.onnx"
        private const val MODEL_DATA_FILE_NAME = "model_q4.onnx_data"
        private const val TOKENIZER_FILE_NAME = "tokenizer.json"

        private const val INPUT_IDS_NAME = "input_ids"
        private const val ATTENTION_MASK_NAME = "attention_mask"
        private const val POSITION_IDS_NAME = "position_ids"

        private const val DEFAULT_OUTPUT_NAME = "sentence_embedding"
        private const val TOKEN_EMBEDDINGS_NAME = "token_embeddings"
        private const val LAST_HIDDEN_STATE_NAME = "last_hidden_state"

        private const val INTRA_OP_THREADS = 4
        private const val MAX_SEQUENCE_TOKENS = 512
    }
}
