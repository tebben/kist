package io.github.tebben.kist.core.data.models

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import android.util.Log
import io.github.tebben.kist.core.engine.CtcDecodedLine
import io.github.tebben.kist.core.engine.CtcLabelDecoder
import io.github.tebben.kist.core.engine.DbNetPostProcessor
import io.github.tebben.kist.core.engine.ManagedModelRuntime
import io.github.tebben.kist.core.engine.ModelCatalog
import io.github.tebben.kist.core.engine.OcrOrientationPolicy
import io.github.tebben.kist.core.engine.OcrQuad
import io.github.tebben.kist.core.engine.OcrEngine
import io.github.tebben.kist.core.engine.OcrFailedException
import io.github.tebben.kist.core.engine.PaddleOcrConfig
import io.github.tebben.kist.core.engine.PaddleOcrConfigParser
import io.github.tebben.kist.core.engine.RecognitionBatcher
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
 * Recognition runs in width-sorted mini-batches ([RecognitionBatcher]); a read that looks upside down is
 * retried once with the image turned 180° ([OcrOrientationPolicy]).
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

    /** Boxes per `rec.onnx` run; drops to 1 for a model exported with a fixed batch size. */
    private var recMaxBatch: Int = RecognitionBatcher.DEFAULT_MAX_BATCH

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

                // A rec.onnx exported with a fixed batch of 1 cannot take mini-batches.
                val recBatchDim = (rec.inputInfo[chosenRecIn]?.info as? TensorInfo)?.shape?.firstOrNull()
                recMaxBatch = if (recBatchDim == 1L) 1 else RecognitionBatcher.DEFAULT_MAX_BATCH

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
            val bitmap = try {
                PaddleOcrImagePrep.loadOrientedBitmap(imagePath) ?: return@withContext ""
            } catch (_: OutOfMemoryError) {
                throw OcrFailedException("Not enough memory to open the image")
            }
            try {
                val env = OrtEnvironment.getEnvironment()
                var read = readImage(env, det, rec, config, decoder, bitmap)
                var flipped = false
                if (read != null && OcrOrientationPolicy.shouldTryFlipped(read.quality)) {
                    val turned = PaddleOcrImagePrep.rotate180(bitmap)
                    if (turned != null) {
                        try {
                            val retry = readImage(env, det, rec, config, decoder, turned)
                            if (retry != null && OcrOrientationPolicy.preferFlipped(read.quality, retry.quality)) {
                                read = retry
                                flipped = true
                            }
                        } finally {
                            turned.recycle()
                        }
                    }
                }
                if (read == null) return@withContext ""
                val elapsedMs = System.currentTimeMillis() - startMs
                Log.i(
                    LOG_TAG,
                    "PaddleOCR: boxes=${read.quality.detectedBoxes} lines=${read.boxes.size} " +
                        "conf=${"%.2f".format(read.quality.weightedConfidence)} flipped=$flipped ms=$elapsedMs"
                )
                DbNetPostProcessor.assembleLines(read.boxes)
            } catch (e: OrtException) {
                throw OcrFailedException("PaddleOCR failed: ${e.message}", e)
            } catch (e: IOException) {
                throw OcrFailedException("The image could not be read: ${e.message}", e)
            } catch (_: OutOfMemoryError) {
                throw OcrFailedException("Not enough memory to read the image")
            } finally {
                bitmap.recycle()
            }
        }
    }

    /** Kept boxes of one detection + recognition pass, with the quality numbers for the orientation check. */
    private class ImageRead(val boxes: List<RecognizedTextBox>, val quality: OcrOrientationPolicy.ReadQuality)

    private fun readImage(
        env: OrtEnvironment,
        det: OrtSession,
        rec: OrtSession,
        config: PaddleOcrConfig,
        decoder: CtcLabelDecoder,
        bitmap: Bitmap
    ): ImageRead? {
        val quads = runDetection(env, det, bitmap)
        if (quads.isEmpty()) return null
        val decoded = recognizeBoxes(env, rec, config, decoder, bitmap, quads)
        val kept = quads.indices.mapNotNull { i ->
            val line = decoded[i]
            if (line.text.isNotBlank() && line.confidence >= MIN_TEXT_CONFIDENCE) {
                RecognizedTextBox(quads[i], line.text, line.confidence)
            } else {
                null
            }
        }
        return ImageRead(kept, OcrOrientationPolicy.quality(decoded, MIN_TEXT_CONFIDENCE))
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
    ): List<OcrQuad> {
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

    /** Decodes every box in [boxes], in the same order; boxes the model could not read come back blank. */
    private fun recognizeBoxes(
        env: OrtEnvironment,
        rec: OrtSession,
        config: PaddleOcrConfig,
        decoder: CtcLabelDecoder,
        bitmap: Bitmap,
        boxes: List<OcrQuad>
    ): List<CtcDecodedLine> {
        val decoded = MutableList(boxes.size) { BLANK_LINE }
        val recH = config.recImageHeight
        val batches = RecognitionBatcher.plan(
            aspects = boxes.map(RecognitionBatcher::aspectRatio),
            recH = recH,
            minRecW = config.recImageWidth,
            maxRecW = MAX_REC_WIDTH,
            maxBatch = recMaxBatch
        )
        for (batch in batches) {
            val lines = try {
                runRecBatch(env, rec, decoder, bitmap, boxes, batch.boxIndices, recH, batch.tensorWidth)
            } catch (e: OrtException) {
                if (batch.boxIndices.size == 1) throw e
                // The model would not take a batch after all: read this batch and every later one box by box.
                Log.w(LOG_TAG, "PaddleOCR batched rec failed, falling back to one box per run: ${e.message}")
                recMaxBatch = 1
                batch.boxIndices.map { i ->
                    val width = maxOf(
                        config.recImageWidth,
                        RecognitionBatcher.resizedWidth(RecognitionBatcher.aspectRatio(boxes[i]), recH, MAX_REC_WIDTH)
                    )
                    runRecBatch(env, rec, decoder, bitmap, boxes, listOf(i), recH, width).single()
                }
            }
            batch.boxIndices.forEachIndexed { slot, boxIndex -> decoded[boxIndex] = lines[slot] }
        }
        return decoded
    }

    /** One `rec.onnx` run over [indices], every crop right-padded to [tensorW]; returns lines in [indices] order. */
    private fun runRecBatch(
        env: OrtEnvironment,
        rec: OrtSession,
        decoder: CtcLabelDecoder,
        bitmap: Bitmap,
        boxes: List<OcrQuad>,
        indices: List<Int>,
        recH: Int,
        tensorW: Int
    ): List<CtcDecodedLine> {
        val itemSize = 3 * recH * tensorW
        val batchData = FloatArray(indices.size * itemSize)
        indices.forEachIndexed { slot, boxIndex ->
            val (crop, cropW) = PaddleOcrImagePrep.buildRecInputTensor(bitmap, boxes[boxIndex], recH, tensorW, MAX_REC_WIDTH)
            check(cropW == tensorW) { "rec crop width $cropW does not match batch width $tensorW" }
            System.arraycopy(crop, 0, batchData, slot * itemSize, itemSize)
        }
        val shape = longArrayOf(indices.size.toLong(), 3L, recH.toLong(), tensorW.toLong())
        return OnnxTensor.createTensor(env, FloatBuffer.wrap(batchData), shape).use { inputTensor ->
            rec.run(mapOf(recInputName to inputTensor), setOf(recOutputName)).use { result ->
                val outTensor = result.get(0) as? OnnxTensor ?: return@use List(indices.size) { BLANK_LINE }
                val outShape = outTensor.info.shape
                if (outShape.size < 2) return@use List(indices.size) { BLANK_LINE }
                val timeSteps = outShape[outShape.size - 2].toInt()
                val numClasses = outShape[outShape.size - 1].toInt()
                if (timeSteps <= 0 || numClasses <= 0) return@use List(indices.size) { BLANK_LINE }

                val buf = outTensor.floatBuffer
                val logits = FloatArray(buf.remaining())
                buf.get(logits)
                val stride = timeSteps * numClasses
                List(indices.size) { slot ->
                    if ((slot + 1) * stride > logits.size) {
                        BLANK_LINE
                    } else {
                        decoder.decode(logits.copyOfRange(slot * stride, (slot + 1) * stride), timeSteps, numClasses)
                    }
                }
            }
        }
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
        private const val MAX_REC_WIDTH = 2048
        private val BLANK_LINE = CtcDecodedLine(text = "", confidence = 0f)
    }
}
