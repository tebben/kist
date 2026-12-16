package io.github.tebben.kist

import android.content.Context
import io.github.tebben.kist.core.data.EnrichmentQueue
import io.github.tebben.kist.core.data.KistDatabaseHelper
import io.github.tebben.kist.core.data.KistRepository
import io.github.tebben.kist.core.data.MediaStoreManager
import io.github.tebben.kist.core.data.SummaryLanguageSetting
import io.github.tebben.kist.core.data.models.HuggingFaceModelDownloader
import io.github.tebben.kist.core.data.models.LiteRtLmEngine
import io.github.tebben.kist.core.data.models.MemoryTrimMapper
import io.github.tebben.kist.core.data.models.ModelFileStore
import io.github.tebben.kist.core.data.models.ModelManager
import io.github.tebben.kist.core.data.models.OnnxEmbeddingGemmaEngine
import io.github.tebben.kist.core.data.models.OnnxPaddleOcrEngine
import io.github.tebben.kist.core.engine.DefaultModelLifecycleManager
import io.github.tebben.kist.core.engine.DelegatingEmbeddingEngine
import io.github.tebben.kist.core.engine.DelegatingLlmEngine
import io.github.tebben.kist.core.engine.DelegatingOcrEngine
import io.github.tebben.kist.core.engine.EmbeddingEngine
import io.github.tebben.kist.core.engine.EmbeddingSpaceClassifier
import io.github.tebben.kist.core.engine.HybridRecallPipeline
import io.github.tebben.kist.core.engine.LocalHeuristicEmbeddingEngine
import io.github.tebben.kist.core.engine.ManagedModelRuntime
import io.github.tebben.kist.core.engine.MemoryLlmEnricher
import io.github.tebben.kist.core.engine.ModelCatalog
import io.github.tebben.kist.core.engine.OcrEngine
import io.github.tebben.kist.core.engine.SemanticEchoGuard
import io.github.tebben.kist.core.engine.StubLlmEngine
import io.github.tebben.kist.core.engine.StubManagedModelRuntime
import io.github.tebben.kist.core.engine.StubOcrEngine
import io.github.tebben.kist.core.model.MemoryPressureLevel
import io.github.tebben.kist.core.model.ModelRole
import io.github.tebben.kist.lock.AppLock
import io.github.tebben.kist.lock.DeviceAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicReference

/**
 * Manual constructor DI container keeping dependency wiring explicit and fast
 * without Hilt/Dagger/KSP build overhead.
 */
class KistContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val dbHelper = KistDatabaseHelper(appContext)
    val mediaManager = MediaStoreManager(appContext)

    val heuristicEmbeddingEngine = LocalHeuristicEmbeddingEngine()
    val onnxEmbeddingEngine = OnnxEmbeddingGemmaEngine()
    val stubOcrEngine = StubOcrEngine()
    val onnxOcrEngine = OnnxPaddleOcrEngine()
    val stubLlmEngine = StubLlmEngine()
    private val liteRtCacheDir = File(appContext.cacheDir, "litertlm")
    private val liteRtEngines: Map<String, LiteRtLmEngine> =
        listOf(ModelCatalog.GEMMA_4_E2B_ID, ModelCatalog.GEMMA_4_E4B_ID).associateWith { id ->
            LiteRtLmEngine(modelId = id, cacheDir = liteRtCacheDir)
        }

    val modelFileStore = ModelFileStore(appContext)
    val modelDownloader = HuggingFaceModelDownloader(modelFileStore)

    private val managedRuntimes: Map<String, ManagedModelRuntime> =
        ModelCatalog.defaultModels.associate { model ->
            model.id to when (model.id) {
                ModelCatalog.EMBEDDING_GEMMA_ID -> onnxEmbeddingEngine
                ModelCatalog.PADDLE_OCR_ID -> onnxOcrEngine
                in liteRtEngines -> liteRtEngines.getValue(model.id)
                else -> StubManagedModelRuntime(
                    modelId = model.id,
                    role = model.role,
                    memoryTier = model.memoryTier,
                    onUnload = {
                        when (model.role) {
                            ModelRole.LLM_VISION -> stubLlmEngine.unload()
                            ModelRole.EMBEDDING -> heuristicEmbeddingEngine.unload()
                            ModelRole.OCR -> stubOcrEngine.unload()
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
        ensurePrimaryLoaded = { modelManager.ensureAutoLoaded(ModelCatalog.EMBEDDING_GEMMA_ID) },
        isPrimaryAvailable = { modelManager.canAutoLoad(ModelCatalog.EMBEDDING_GEMMA_ID) }
    )

    val ocrEngine: OcrEngine = DelegatingOcrEngine(
        primary = onnxOcrEngine,
        fallback = stubOcrEngine,
        ensurePrimaryLoaded = { modelManager.ensureAutoLoaded(ModelCatalog.PADDLE_OCR_ID) },
        onPrimaryUsed = { modelLifecycleManager.touchModel(ModelCatalog.PADDLE_OCR_ID) }
    )

    val llmEngine = DelegatingLlmEngine(
        primaries = liteRtEngines,
        fallback = stubLlmEngine,
        selectedPrimaryId = { modelLifecycleManager.selectedModelId(ModelRole.LLM_VISION) },
        ensurePrimaryLoaded = { id -> modelManager.ensureAutoLoaded(id) },
        onPrimaryUsed = { id -> modelLifecycleManager.touchModel(id) }
    )

    val spaceClassifier = EmbeddingSpaceClassifier(embeddingEngine)

    /** Local Engine "Summary language": English (default), Auto, or Dutch for captions, summaries and tags. */
    val summaryLanguage = SummaryLanguageSetting(appContext)

    /** Gemma 4 caption/summary/tag/Space pass; inert until a LiteRT-LM bundle is installed & selected. */
    val llmEnricher = MemoryLlmEnricher(
        acquireEngine = { llmEngine.acquirePrimary() },
        isEngineAvailable = { llmEngine.hasSelectedPrimary },
        summaryLanguage = { summaryLanguage.current },
        // Only EmbeddingGemma vectors carry meaning across languages; the hash fallback would misjudge echoes.
        semanticEcho = SemanticEchoGuard(
            embed = { text -> embeddingEngine.embedDocument(text).takeIf { onnxEmbeddingEngine.isReady } }
        )
    )

    val repository = KistRepository(
        context = appContext,
        dbHelper = dbHelper,
        mediaManager = mediaManager,
        embeddingEngine = embeddingEngine,
        ocrEngine = ocrEngine,
        spaceClassifier = spaceClassifier,
        llmEnricher = llmEnricher
    )

    /** Roadmap 3.4: heavy VLM pass inline vs. deferred to charging + idle, plus manual Enrich pending. */
    val enrichmentQueue = EnrichmentQueue(
        context = appContext,
        repository = repository,
        isLlmAvailable = { llmEngine.hasSelectedPrimary },
        scope = appScope
    )

    /** Backlog "App Lock": on by default in the release "Kist", off in the debug "Kist Dev" so ADB testing stays easy. */
    val appLock = AppLock(
        prefs = appContext.getSharedPreferences(AppLock.PREFS_NAME, Context.MODE_PRIVATE),
        defaultEnabled = BuildConfig.APP_LOCK_DEFAULT,
        isDeviceSecure = { DeviceAuth.isDeviceSecure(appContext) }
    )

    val recallPipeline = HybridRecallPipeline(
        searchSource = repository,
        embeddingEngine = embeddingEngine,
        llmEngine = llmEngine
    )

    private val askPrewarm = AtomicReference<Job?>(null)

    /**
     * Loads EmbeddingGemma and the selected Gemma ahead of the first question while the Ask screen is open. A
     * no-op when a load is already running, the model is warm, or no Gemma is installed and selected; the
     * heavy model is evicted as usual after 2 min without use.
     */
    fun prewarmAsk() {
        if (askPrewarm.get()?.isActive == true) return
        if (embeddingEngine.isReady && embeddingEngine.modelId == embeddingEngine.indexModelId && llmEngine.isWarm) return
        val job = appScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            runCatching { embeddingEngine.embedQuery("warm-up") }
            if (llmEngine.hasSelectedPrimary && !llmEngine.isWarm) runCatching { llmEngine.warmUp() }
        }
        if (askPrewarm.compareAndSet(askPrewarm.get(), job)) job.start() else job.cancel()
    }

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
