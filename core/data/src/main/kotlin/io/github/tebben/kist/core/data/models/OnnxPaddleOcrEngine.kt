package io.github.tebben.kist.core.data.models

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import android.util.Log
import io.github.tebben.kist.core.engine.CtcLabelDecoder
import io.github.tebben.kist.core.engine.DbNetPostProcessor
import io.github.tebben.kist.core.engine.ManagedModelRuntime
import io.github.tebben.kist.core.engine.ModelCatalog
import io.github.tebben.kist.core.engine.OcrEngine
import io.github.tebben.kist.core.engine.PaddleOcrConfig
import io.github.tebben.kist.core.engine.PaddleOcrConfigParser
import io.github.tebben.kist.core.engine.RecognizedTextBox
import io.github.tebben.kist.core.model.ModelMemoryTier
import io.github.tebben.kist.core.model.ModelRole
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.FloatBuffer

/**
 * Real on-device [OcrEngine] + [ManagedModelRuntime] powered by ONNX Runtime (`PaddleOCR v5 Mobile`).
 * Executes DBNet detection (`det.onnx`) + CTC line recognition (`rec.onnx`) strictly offline on CPU.
 */
class OnnxPaddleOcrEngine(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default
) : OcrEngine, ManagedModelRuntime {

    override val modelId: String = ModelCatalog.PADDLE_OCR_ID
    override val role: ModelRole = ModelRole.OCR
    override val memoryTier: ModelMemoryTier = ModelMemoryTier.WARM

    @Volatile
    override var isLoaded: Boolean = false
        private set

    override val isReady: Boolean
        get() = isLoaded

    private val sessionMutex = Mutex()
    private var detSession: OrtSession? = null
    private var recSession: OrtSession? = null
    private var detInputName: String = DEFAULT_TENSOR_NAME
    private var detOutputName: String = DEFAULT_TENSOR_NAME
    private var recInputName: String = DEFAULT_TENSOR_NAME
    private var recOutputName: String = DEFAULT_TENSOR_NAME
    private var ocrConfig: PaddleOcrConfig? = null
    private var ctcDecoder: CtcLabelDecoder? = null

    override suspend fun load(modelDirPath: String): Boolean = withContext(ioDispatcher) {
        sessionMutex.withLock {
            if (isLoaded && detSession != null && recSession != null && ctcDecoder != null) {
                return@withLock true
            }
            unloadLocked()

            val dir = File(modelDirPath)
            val detFile = File(dir, DET_FILE_NAME)
            val recFile = File(dir, REC_FILE_NAME)
            val configFile = File(dir, REC_CONFIG_FILE_NAME)
            if (!detFile.isFile || !recFile.isFile || !configFile.isFile) {
                return@withLock false
            }

            try {
                val parsedConfig = PaddleOcrConfigParser.parseFile(configFile)
                val env = OrtEnvironment.getEnvironment()
                val det = createOrtSession(env, detFile)
                val rec = try {
                    createOrtSession(env, recFile)
                } catch (t: Throwable) {
                    runCatching { det.close() }
                    throw t
                }

                val chosenDetIn = det.inputNames.firstOrNull() ?: DEFAULT_TENSOR_NAME
                val chosenDetOut = det.outputNames.firstOrNull() ?: DEFAULT_TENSOR_NAME
                val chosenRecIn = rec.inputNames.firstOrNull() ?: DEFAULT_TENSOR_NAME
                val chosenRecOut = rec.outputNames.firstOrNull() ?: DEFAULT_TENSOR_NAME
                val expectedNumClasses = (rec.outputInfo[chosenRecOut]?.info as? TensorInfo)
                    ?.shape
                    ?.lastOrNull()
                    ?.toInt()
                    ?.takeIf { it > 0 }
                if (expectedNumClasses != null &&
                    expectedNumClasses != parsedConfig.characterDict.size + 1 &&
                    expectedNumClasses != parsedConfig.characterDict.size + 2
                ) {
                    Log.w(
                        LOG_TAG,
                        "PaddleOCR dict/class count mismatch: dict=${parsedConfig.characterDict.size} classes=$expectedNumClasses"
                    )
                }

                detSession = det
                recSession = rec
                detInputName = chosenDetIn
                detOutputName = chosenDetOut
                recInputName = chosenRecIn
                recOutputName = chosenRecOut
                ocrConfig = parsedConfig
                ctcDecoder = CtcLabelDecoder(
                    characterDict = parsedConfig.characterDict,
                    useSpaceChar = parsedConfig.useSpaceChar,
                    expectedNumClasses = expectedNumClasses
                )
                isLoaded = true
                true
            } catch (e: IOException) {
                Log.w(LOG_TAG, "Failed loading PaddleOCR config/files: ${e.message}")
                unloadLocked()
                false
            } catch (e: IllegalArgumentException) {
                Log.w(LOG_TAG, "Invalid PaddleOCR config: ${e.message}")
                unloadLocked()
                false
            } catch (e: IllegalStateException) {
                Log.w(LOG_TAG, "Failed initializing PaddleOCR state: ${e.message}")
                unloadLocked()
                false
            } catch (e: OrtException) {
                Log.w(LOG_TAG, "ONNX Runtime failed loading PaddleOCR: ${e.message}")
                unloadLocked()
                false
            }
        }
    }

    override suspend fun recognizeText(imagePath: String): String = withContext(computeDispatcher) {
        sessionMutex.withLock {
            val det = detSession ?: throw IllegalStateException("PaddleOCR det session is not loaded")
            val rec = recSession ?: throw IllegalStateException("PaddleOCR rec session is not loaded")
            val config = ocrConfig ?: throw IllegalStateException("PaddleOCR config is not loaded")
            val decoder = ctcDecoder ?: throw IllegalStateException("PaddleOCR decoder is not loaded")

            val startMs = System.currentTimeMillis()
            val bitmap = PaddleOcrImagePrep.loadOrientedBitmap(imagePath) ?: return@withContext ""
            try {
                val env = OrtEnvironment.getEnvironment()
                val boxes = runDetection(env, det, bitmap)
                if (boxes.isEmpty()) return@withContext ""

                val recognized = recognizeBoxes(env, rec, config, decoder, bitmap, boxes)
                val elapsedMs = System.currentTimeMillis() - startMs
                Log.i(LOG_TAG, "PaddleOCR: boxes=${boxes.size} lines=${recognized.size} ms=$elapsedMs")
                DbNetPostProcessor.assembleLines(recognized)
            } catch (e: OrtException) {
                Log.w(LOG_TAG, "PaddleOCR ONNX inference failed: ${e.message}")
                ""
            } catch (e: IOException) {
                Log.w(LOG_TAG, "PaddleOCR image read failed: ${e.message}")
                ""
            } catch (_: OutOfMemoryError) {
                Log.w(LOG_TAG, "PaddleOCR OOM while processing image")
                ""
            } finally {
                bitmap.recycle()
            }
        }
    }

    override suspend fun unload() {
        sessionMutex.withLock {
            unloadLocked()
        }
    }

    private fun createOrtSession(env: OrtEnvironment, modelFile: File): OrtSession {
        return OrtSession.SessionOptions().use { opts ->
            opts.setIntraOpNumThreads(INTRA_OP_THREADS)
            opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            env.createSession(modelFile.absolutePath, opts)
        }
    }

    private fun runDetection(
        env: OrtEnvironment,
        det: OrtSession,
        bitmap: Bitmap
    ): List<io.github.tebben.kist.core.engine.OcrQuad> {
        val (detW, detH) = DbNetPostProcessor.computeResizeDimensions(bitmap.width, bitmap.height)
        val detData = PaddleOcrImagePrep.buildDetInputTensor(bitmap, detW, detH)
        val detShape = longArrayOf(1L, 3L, detH.toLong(), detW.toLong())

        return OnnxTensor.createTensor(env, FloatBuffer.wrap(detData), detShape).use { inputTensor ->
            det.run(mapOf(detInputName to inputTensor), setOf(detOutputName)).use { result ->
                val outTensor = result.get(0) as? OnnxTensor ?: return emptyList()
                val outShape = outTensor.info.shape
                val mapH = outShape?.getOrNull(outShape.size - 2)?.toInt()?.takeIf { it > 0 } ?: detH
                val mapW = outShape?.getOrNull(outShape.size - 1)?.toInt()?.takeIf { it > 0 } ?: detW
                val buf = outTensor.floatBuffer
                val probMap = FloatArray(buf.remaining())
                buf.get(probMap)
                DbNetPostProcessor.detectBoxes(
                    probMap = probMap,
                    mapWidth = mapW,
                    mapHeight = mapH,
                    origWidth = bitmap.width,
                    origHeight = bitmap.height
                )
            }
        }
    }

    private fun recognizeBoxes(
        env: OrtEnvironment,
        rec: OrtSession,
        config: PaddleOcrConfig,
        decoder: CtcLabelDecoder,
        bitmap: Bitmap,
        boxes: List<io.github.tebben.kist.core.engine.OcrQuad>
    ): List<RecognizedTextBox> {
        val recognized = mutableListOf<RecognizedTextBox>()
        val recH = config.recImageHeight
        val minRecW = config.recImageWidth

        for (quad in boxes) {
            val (recData, tensorW) = PaddleOcrImagePrep.buildRecInputTensor(bitmap, quad, recH, minRecW)
            val recShape = longArrayOf(1L, 3L, recH.toLong(), tensorW.toLong())
            OnnxTensor.createTensor(env, FloatBuffer.wrap(recData), recShape).use { inputTensor ->
                rec.run(mapOf(recInputName to inputTensor), setOf(recOutputName)).use { result ->
                    val outTensor = result.get(0) as? OnnxTensor ?: return@use
                    val outShape = outTensor.info.shape
                    if (outShape.size < 2) return@use
                    val timeSteps = outShape[outShape.size - 2].toInt()
                    val numClasses = outShape[outShape.size - 1].toInt()
                    if (timeSteps <= 0 || numClasses <= 0) return@use

                    val buf = outTensor.floatBuffer
                    val logits = FloatArray(buf.remaining())
                    buf.get(logits)
                    val decoded = decoder.decode(logits, timeSteps, numClasses)
                    if (decoded.text.isNotBlank() && decoded.confidence >= MIN_TEXT_CONFIDENCE) {
                        recognized += RecognizedTextBox(quad, decoded.text, decoded.confidence)
                    }
                }
            }
        }
        return recognized
    }

    private fun unloadLocked() {
        isLoaded = false
        ocrConfig = null
        ctcDecoder = null
        detInputName = DEFAULT_TENSOR_NAME
        detOutputName = DEFAULT_TENSOR_NAME
        recInputName = DEFAULT_TENSOR_NAME
        recOutputName = DEFAULT_TENSOR_NAME
        runCatching { detSession?.close() }
        runCatching { recSession?.close() }
        detSession = null
        recSession = null
    }

    companion object {
        private const val LOG_TAG = "Kist"
        private const val DET_FILE_NAME = "det.onnx"
        private const val REC_FILE_NAME = "rec.onnx"
        private const val REC_CONFIG_FILE_NAME = "rec_config.yml"
        private const val DEFAULT_TENSOR_NAME = "x"
        private const val INTRA_OP_THREADS = 4
        private const val MIN_TEXT_CONFIDENCE = 0.5f
    }
}
