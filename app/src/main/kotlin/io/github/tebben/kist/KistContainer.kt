package io.github.tebben.kist

import android.content.Context
import io.github.tebben.kist.core.data.KistDatabaseHelper
import io.github.tebben.kist.core.data.KistRepository
import io.github.tebben.kist.core.data.MediaStoreManager
import io.github.tebben.kist.core.data.models.HuggingFaceModelDownloader
import io.github.tebben.kist.core.data.models.MemoryTrimMapper
import io.github.tebben.kist.core.data.models.ModelFileStore
import io.github.tebben.kist.core.data.models.ModelManager
import io.github.tebben.kist.core.data.models.OnnxEmbeddingGemmaEngine
import io.github.tebben.kist.core.engine.DefaultModelLifecycleManager
import io.github.tebben.kist.core.engine.DelegatingEmbeddingEngine
import io.github.tebben.kist.core.engine.EmbeddingEngine
import io.github.tebben.kist.core.engine.EmbeddingSpaceClassifier
import io.github.tebben.kist.core.engine.HybridRecallPipeline
import io.github.tebben.kist.core.engine.LocalHeuristicEmbeddingEngine
import io.github.tebben.kist.core.engine.ManagedModelRuntime
import io.github.tebben.kist.core.engine.ModelCatalog
import io.github.tebben.kist.core.engine.StubLlmEngine
import io.github.tebben.kist.core.engine.StubManagedModelRuntime
import io.github.tebben.kist.core.engine.StubOcrEngine
import io.github.tebben.kist.core.model.MemoryPressureLevel
import io.github.tebben.kist.core.model.ModelRole
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Manual constructor DI container keeping dependency wiring explicit and fast
 * without Hilt/Dagger/KSP build overhead.
 */
class KistContainer(context: Context) {
    private val appContext = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val dbHelper = KistDatabaseHelper(appContext)
    val mediaManager = MediaStoreManager(appContext)

    val heuristicEmbeddingEngine = LocalHeuristicEmbeddingEngine()
    val onnxEmbeddingEngine = OnnxEmbeddingGemmaEngine()
    val ocrEngine = StubOcrEngine()
    val llmEngine = StubLlmEngine()

    val modelFileStore = ModelFileStore(appContext)
    val modelDownloader = HuggingFaceModelDownloader(modelFileStore)

    private val managedRuntimes: Map<String, ManagedModelRuntime> =
        ModelCatalog.defaultModels.associate { model ->
            model.id to if (model.id == ModelCatalog.EMBEDDING_GEMMA_ID) {
                onnxEmbeddingEngine
            } else {
                StubManagedModelRuntime(
                    modelId = model.id,
                    role = model.role,
                    memoryTier = model.memoryTier,
                    onUnload = {
                        when (model.role) {
                            ModelRole.LLM_VISION -> llmEngine.unload()
                            ModelRole.EMBEDDING -> heuristicEmbeddingEngine.unload()
                            ModelRole.OCR -> ocrEngine.unload()
                        }
                    }
                )
            }
        }

    val modelLifecycleManager = DefaultModelLifecycleManager(
        storage = modelFileStore,
        runtimes = managedRuntimes,
        scope = appScope,
        initialSelectedByRole = ModelManager.readSavedSelections(appContext)
    )

    val modelManager = ModelManager(
        context = appContext,
        fileStore = modelFileStore,
        downloader = modelDownloader,
        lifecycleManager = modelLifecycleManager,
        scope = appScope
    )

    val embeddingEngine: EmbeddingEngine = DelegatingEmbeddingEngine(
        primary = onnxEmbeddingEngine,
        fallback = heuristicEmbeddingEngine,
        ensurePrimaryLoaded = { modelManager.ensureAutoLoaded(ModelCatalog.EMBEDDING_GEMMA_ID) }
    )

    val spaceClassifier = EmbeddingSpaceClassifier(embeddingEngine)

    val repository = KistRepository(
        context = appContext,
        dbHelper = dbHelper,
        mediaManager = mediaManager,
        embeddingEngine = embeddingEngine,
        ocrEngine = ocrEngine,
        spaceClassifier = spaceClassifier
    )

    val recallPipeline = HybridRecallPipeline(
        searchSource = repository,
        embeddingEngine = embeddingEngine,
        llmEngine = llmEngine
    )

    fun onTrimMemory(level: Int) {
        val pressure = MemoryTrimMapper.fromTrimLevel(level) ?: return
        appScope.launch {
            modelManager.onMemoryPressure(pressure)
        }
    }

    fun onLowMemory() {
        appScope.launch {
            modelManager.onMemoryPressure(MemoryPressureLevel.CRITICAL)
        }
    }

    fun resolveMediaFile(relPath: String?): File? = mediaManager.resolveMediaFile(relPath)
}
