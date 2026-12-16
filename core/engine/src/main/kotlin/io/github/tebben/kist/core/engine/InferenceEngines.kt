package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.LocalModelInfo
import io.github.tebben.kist.core.model.ModelRole
import io.github.tebben.kist.core.model.ModelStatus

/** On-device generative & vision-language engine (e.g. Gemma 4 via LiteRT-LM). */
interface LlmEngine {
    val modelId: String
    val isReady: Boolean

    suspend fun generate(prompt: String, maxTokens: Int = 256): String
    suspend fun describeImage(imagePath: String, prompt: String): String
    suspend fun unload()
}

/** On-device text/multimodal vector embedding engine (e.g. EmbeddingGemma 300M). */
interface EmbeddingEngine {
    val modelId: String
    val dimensions: Int
    val isReady: Boolean

    suspend fun embedDocument(text: String): FloatArray
    suspend fun embedQuery(query: String): FloatArray
}

/** On-device receipt & text OCR engine (e.g. PaddleOCR Mobile via ONNX/NCNN). */
interface OcrEngine {
    val modelId: String
    val isReady: Boolean

    suspend fun recognizeText(imagePath: String): String
}

/** Coordinates RAM footprint across models so Android LMK does not evict Kist. */
interface ModelLifecycleManager {
    suspend fun listModels(): List<LocalModelInfo>
    suspend fun ensureLoaded(modelId: String): Boolean
    suspend fun unloadHeavyModels()
}

/** Reference FOSS model catalog targeted for Google Pixel 8 Pro (12 GB RAM, Tensor G3). */
object ModelCatalog {
    val defaultModels: List<LocalModelInfo> = listOf(
        LocalModelInfo(
            id = "gemma-4-e2b-litertlm",
            displayName = "Gemma 4 E2B",
            role = ModelRole.LLM_VISION,
            runtimeLabel = "LiteRT-LM",
            sizeBytes = 1_600_000_000L,
            license = "Apache 2.0",
            details = "Chat, enrichment & photo vision · GPU/CPU",
            status = ModelStatus.ACTIVE
        ),
        LocalModelInfo(
            id = "gemma-4-e4b-litertlm",
            displayName = "Gemma 4 E4B",
            role = ModelRole.LLM_VISION,
            runtimeLabel = "LiteRT-LM",
            sizeBytes = 2_800_000_000L,
            license = "Apache 2.0",
            details = "Higher-accuracy Pixel 8 Pro vision & recall",
            status = ModelStatus.NOT_DOWNLOADED
        ),
        LocalModelInfo(
            id = "embeddinggemma-300m-q4",
            displayName = "EmbeddingGemma 300M",
            role = ModelRole.EMBEDDING,
            runtimeLabel = "LiteRT · 256-dim",
            sizeBytes = 195_000_000L,
            license = "Open Weights",
            details = "Multilingual RAG vectors · Matryoshka 256d",
            status = ModelStatus.DOWNLOADED
        ),
        LocalModelInfo(
            id = "paddleocr-v5-mobile",
            displayName = "PaddleOCR Mobile",
            role = ModelRole.OCR,
            runtimeLabel = "ONNX / NCNN",
            sizeBytes = 28_000_000L,
            license = "Apache 2.0",
            details = "Verbatim receipt, serial & price OCR",
            status = ModelStatus.ACTIVE
        )
    )
}
