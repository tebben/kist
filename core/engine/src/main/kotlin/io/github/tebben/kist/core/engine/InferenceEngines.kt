package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.InstalledModelRecord
import io.github.tebben.kist.core.model.LocalModelInfo
import io.github.tebben.kist.core.model.MemoryPressureLevel
import io.github.tebben.kist.core.model.ModelArtifactSpec
import io.github.tebben.kist.core.model.ModelMemoryTier
import io.github.tebben.kist.core.model.ModelRole
import io.github.tebben.kist.core.model.ModelStatus
import kotlinx.coroutines.flow.StateFlow

/**
 * On-device generative & vision-language engine (e.g. Gemma 4 via LiteRT-LM).
 * Implementations signal unrecoverable runtime failures (not loaded, evicted, native error)
 * with [IllegalStateException] so callers can fall back to the extractive stub.
 */
interface LlmEngine {
    val modelId: String
    val isReady: Boolean

    /** Model that will serve the next call, even if its weights are not in RAM yet. */
    val targetModelId: String get() = modelId

    /** True when the next call can start without first loading multi-gigabyte weights. */
    val isWarm: Boolean get() = isReady

    suspend fun generate(prompt: String, maxTokens: Int = 256): String

    /**
     * Foreground generation for a person waiting on screen (Ask). [onPartial] receives the text so far while it
     * is written, and real engines let this call jump ahead of background captioning. The default makes one
     * [generate] call and reports its result once. [systemPrompt] holds the assistant's role and answer rules;
     * engines with a chat template send it as the system turn, the default puts it in front of [prompt].
     */
    suspend fun generateInteractive(
        prompt: String,
        maxTokens: Int = 256,
        imagePaths: List<String> = emptyList(),
        systemPrompt: String? = null,
        onPartial: (String) -> Unit = {}
    ): String {
        val text = generate(listOfNotNull(systemPrompt, prompt).joinToString("\n\n"), maxTokens)
        onPartial(text)
        return text
    }
    suspend fun describeImage(imagePath: String, prompt: String): String

    /**
     * Background vision call with an explicit output budget, for the single-pass CAPTION / TAGS / SPACE reply
     * that outgrows a bare caption. Engines without a budget knob fall back to [describeImage].
     */
    suspend fun describeImage(imagePath: String, prompt: String, maxTokens: Int): String =
        describeImage(imagePath, prompt)
    suspend fun unload()

    /** Loads weights ahead of a call so callers can surface a distinct "loading model" stage. */
    suspend fun warmUp() = Unit
}

/** On-device text/multimodal vector embedding engine (EmbeddingGemma 2). */
interface EmbeddingEngine {
    /** Model that would embed a call made right now (may be a fallback while real weights are cold). */
    val modelId: String
    val dimensions: Int
    val isReady: Boolean

    /**
     * Model that vectors are expected to carry once the engine is warm. Use this to judge whether stored
     * vectors are stale: unlike [modelId] it does not flip to a fallback just because weights are not
     * loaded yet (app restart, idle eviction, memory pressure).
     */
    val indexModelId: String
        get() = modelId

    /** Width of [indexModelId]'s vectors; like it, this does not flip to the fallback's while the model is cold. */
    val indexDimensions: Int
        get() = dimensions

    suspend fun embedDocument(text: String): FloatArray
    suspend fun embedQuery(query: String): FloatArray

    /**
     * [embedDocument] with the model that made the vector. Store vectors under this id, never under [modelId]: an
     * engine with a fallback can answer a single call with it while the real model stays loaded.
     */
    suspend fun embedDocumentTagged(text: String): TaggedVector = TaggedVector(embedDocument(text), modelId)

    /** [embedQuery] with the model that made the vector. */
    suspend fun embedQueryTagged(query: String): TaggedVector = TaggedVector(embedQuery(query), modelId)
    suspend fun unload() = Unit

    /**
     * True when the model behind [indexModelId] can place an image in the same space as text queries
     * (EmbeddingGemma 2), so a photo can be found from its pixels even when no caption names what is in it.
     */
    val supportsImages: Boolean
        get() = false

    /**
     * Image vector comparable with [embedQuery] vectors, or `null` when this model has no vision encoder or the
     * image could not be read. Unlike text, there is no fallback: a hash of pixels means nothing to a query.
     */
    suspend fun embedImage(imagePath: String): FloatArray? = null
}

/** A vector and the model it came from. */
class TaggedVector(val values: FloatArray, val modelId: String)

/** What an [OcrEngine] read and which model read it. */
data class OcrText(val text: String, val modelId: String)

/** Reading the image failed (out of memory, a runtime error). Not the same as an image without text, which reads as "". */
class OcrFailedException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** On-device image text OCR engine (e.g. PaddleOCR Mobile via ONNX/NCNN). */
interface OcrEngine {
    val modelId: String
    val isReady: Boolean

    /** The text in the image, "" when it has none. Throws [OcrFailedException] when the reading itself failed. */
    suspend fun recognizeText(imagePath: String): String

    /** [recognizeText] with the model that read it, which an engine with a fallback decides per call. */
    suspend fun read(imagePath: String): OcrText = OcrText(recognizeText(imagePath), modelId)
    suspend fun unload() = Unit
}

/** Runtime lifecycle handle allowing [ModelLifecycleManager] to load/unload a concrete model. */
interface ManagedModelRuntime {
    val modelId: String
    val role: ModelRole
    val memoryTier: ModelMemoryTier
    val isLoaded: Boolean

    suspend fun load(modelDirPath: String): Boolean
    suspend fun unload()
}

/** Storage backend inspecting verified model directories on disk without Android dependencies. */
interface ModelStorageBackend {
    fun getInstalledRecord(modelId: String): InstalledModelRecord?
    fun listInstalledRecords(): Map<String, InstalledModelRecord>
    fun listPartialArtifacts(modelId: String): List<String>
    fun resolveModelDirPath(modelId: String): String?
    fun deleteModel(modelId: String): Boolean
    fun totalInstalledModelBytes(): Long
}

/** Coordinates RAM footprint across models so Android LMK does not evict Kist. */
interface ModelLifecycleManager {
    val models: StateFlow<List<LocalModelInfo>>

    suspend fun listModels(): List<LocalModelInfo>
    suspend fun ensureLoaded(modelId: String): Boolean
    suspend fun selectModelForRole(modelId: String): Boolean
    fun selectedModelId(role: ModelRole): String?
    suspend fun unloadModel(modelId: String)
    suspend fun unloadHeavyModels()
    suspend fun unloadAllModels()
    suspend fun onMemoryPressure(level: MemoryPressureLevel)
    suspend fun touchModel(modelId: String)
    suspend fun refreshCatalog()
    fun statusPillLabel(): String
}

/** Reference FOSS model catalog targeted for Google Pixel 7 Pro (12 GB RAM, Tensor G2). */
object ModelCatalog {
    const val GEMMA_4_E2B_ID = "gemma-4-e2b-litertlm"
    const val GEMMA_4_E4B_ID = "gemma-4-e4b-litertlm"
    const val EMBEDDING_GEMMA_2_ID = "embeddinggemma-2-text-vision-440m"
    const val PADDLE_OCR_ID = "paddleocr-v5-mobile"

    /** Model IDs removed from the catalog; cleaned from `filesDir/models/` on startup so storage is reclaimed. */
    val retiredModelIds: List<String> = listOf("embeddinggemma-300m-q4")

    val defaultModels: List<LocalModelInfo> = listOf(
        LocalModelInfo(
            id = GEMMA_4_E2B_ID,
            displayName = "Gemma 4 E2B",
            role = ModelRole.LLM_VISION,
            runtimeLabel = "LiteRT-LM",
            sizeBytes = 2_590_000_000L,
            license = "Apache 2.0",
            details = "Fastest local Ask answers & image captions with lower RAM use.",
            status = ModelStatus.NOT_DOWNLOADED,
            memoryTier = ModelMemoryTier.HEAVY,
            requiresHfToken = false,
            recommendationBadge = "RECOMMENDED",
            isRuntimeWired = true,
            artifacts = listOf(
                ModelArtifactSpec(
                    localFileName = "gemma-4-E2B-it.litertlm",
                    downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
                    expectedBytes = 2_590_000_000L,
                    allowedExtensions = setOf("litertlm")
                )
            )
        ),
        LocalModelInfo(
            id = GEMMA_4_E4B_ID,
            displayName = "Gemma 4 E4B",
            role = ModelRole.LLM_VISION,
            runtimeLabel = "LiteRT-LM",
            sizeBytes = 3_660_000_000L,
            license = "Apache 2.0",
            details = "Stronger reasoning & vision accuracy for 12 GB phones.",
            status = ModelStatus.NOT_DOWNLOADED,
            memoryTier = ModelMemoryTier.HEAVY,
            requiresHfToken = false,
            recommendationBadge = "MAX QUALITY",
            isRuntimeWired = true,
            artifacts = listOf(
                ModelArtifactSpec(
                    localFileName = "gemma-4-E4B-it.litertlm",
                    downloadUrl = "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm",
                    expectedBytes = 3_660_000_000L,
                    allowedExtensions = setOf("litertlm")
                )
            )
        ),
        // ADR 0016: text and photos in one 768-dim space, 4K-token reads; replaces EmbeddingGemma 300M.
        // The text+vision bundle leaves out the audio encoder Kist has no use for.
        LocalModelInfo(
            id = EMBEDDING_GEMMA_2_ID,
            displayName = "EmbeddingGemma 2",
            role = ModelRole.EMBEDDING,
            runtimeLabel = "LiteRT-LM · 768-dim · photos",
            sizeBytes = 388_000_000L,
            license = "Apache 2.0",
            details = "Multilingual meaning & photo search (768-dim, up to ~3 000 words); finds photos by what they show.",
            status = ModelStatus.NOT_DOWNLOADED,
            memoryTier = ModelMemoryTier.WARM,
            requiresHfToken = false,
            recommendationBadge = "RECOMMENDED",
            isRuntimeWired = true,
            artifacts = listOf(
                ModelArtifactSpec(
                    localFileName = "embeddinggemma-2-text-vision-440m.litertlm",
                    downloadUrl = "https://huggingface.co/litert-community/embeddinggemma-2-text-vision-440m-litert-lm/resolve/main/embeddinggemma-2-text-vision-440m.litertlm",
                    expectedBytes = 388_000_000L,
                    allowedExtensions = setOf("litertlm")
                )
            )
        ),
        LocalModelInfo(
            id = PADDLE_OCR_ID,
            displayName = "PaddleOCR Mobile",
            role = ModelRole.OCR,
            runtimeLabel = "ONNX Runtime",
            sizeBytes = 21_400_000L,
            license = "Apache 2.0",
            details = "Reads text in receipts, screenshots, and documents; spots image types.",
            status = ModelStatus.NOT_DOWNLOADED,
            memoryTier = ModelMemoryTier.WARM,
            requiresHfToken = false,
            recommendationBadge = "RECOMMENDED",
            isRuntimeWired = true,
            artifacts = listOf(
                ModelArtifactSpec(
                    localFileName = "det.onnx",
                    downloadUrl = "https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx/resolve/main/inference.onnx",
                    expectedBytes = 4_800_000L,
                    allowedExtensions = setOf("onnx")
                ),
                ModelArtifactSpec(
                    localFileName = "rec.onnx",
                    downloadUrl = "https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_rec_onnx/resolve/main/inference.onnx",
                    expectedBytes = 16_500_000L,
                    allowedExtensions = setOf("onnx")
                ),
                ModelArtifactSpec(
                    localFileName = "rec_config.yml",
                    downloadUrl = "https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_rec_onnx/resolve/main/inference.yml",
                    expectedBytes = 150_000L,
                    allowedExtensions = setOf("yml", "yaml", "txt")
                )
            )
        )
    )

    fun findById(modelId: String): LocalModelInfo? =
        defaultModels.firstOrNull { it.id == modelId }
}
