package io.github.tebben.kist

import android.app.UiModeManager
import android.content.Context
import android.database.sqlite.SQLiteException
import android.os.Build
import android.util.Log
import io.github.tebben.kist.core.data.EnrichmentQueue
import io.github.tebben.kist.core.data.GeocodeWorker
import io.github.tebben.kist.core.data.LocationSettings
import io.github.tebben.kist.core.data.MapSettings
import io.github.tebben.kist.ui.map.OfflineAreas
import io.github.tebben.kist.core.data.PlatformGeocoder
import io.github.tebben.kist.core.data.KistDatabaseHelper
import io.github.tebben.kist.core.data.KistRepository
import io.github.tebben.kist.core.data.MediaStoreManager
import io.github.tebben.kist.core.data.SummaryLanguageSetting
import io.github.tebben.kist.core.data.ThumbnailStore
import io.github.tebben.kist.core.data.MarkdownVaultExporter
import io.github.tebben.kist.core.data.FolderBackupManager
import io.github.tebben.kist.core.data.FolderBackupStore
import io.github.tebben.kist.core.data.FolderBackupWorker
import io.github.tebben.kist.core.data.KeystoreSecretWrapper
import io.github.tebben.kist.core.data.VaultBackupManager
import io.github.tebben.kist.core.data.models.HuggingFaceModelDownloader
import io.github.tebben.kist.core.data.models.LiteRtEmbeddingGemma2Engine
import io.github.tebben.kist.core.data.models.LiteRtLmEngine
import io.github.tebben.kist.core.data.models.MemoryTrimMapper
import io.github.tebben.kist.core.data.models.ModelFileStore
import io.github.tebben.kist.core.data.models.ModelIdleSetting
import io.github.tebben.kist.core.data.models.ProcessMemory
import io.github.tebben.kist.core.data.models.ModelManager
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
import io.github.tebben.kist.core.engine.OfflinePlaceIndex
import io.github.tebben.kist.core.engine.OcrEngine
import io.github.tebben.kist.core.engine.SemanticEchoGuard
import io.github.tebben.kist.core.engine.StubLlmEngine
import io.github.tebben.kist.core.engine.StubManagedModelRuntime
import io.github.tebben.kist.core.engine.StubOcrEngine
import io.github.tebben.kist.core.model.MemoryPressureLevel
import io.github.tebben.kist.core.model.ModelRole
import io.github.tebben.kist.lock.AppLock
import io.github.tebben.kist.location.DeviceLocator
import io.github.tebben.kist.lock.DeviceAuth
import io.github.tebben.kist.ui.components.ThumbnailCache
import io.github.tebben.kist.ui.engine.BackupController
import io.github.tebben.kist.core.data.drive.DriveAuth
import io.github.tebben.kist.core.data.drive.DriveBackupFolder
import io.github.tebben.kist.core.data.drive.DriveClient
import io.github.tebben.kist.ui.engine.DriveBackupController
import io.github.tebben.kist.ui.engine.PlainExportController
import io.github.tebben.kist.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import io.github.tebben.kist.reminders.ReminderScheduler
import io.github.tebben.kist.ui.ASK_SESSION_FILE
import io.github.tebben.kist.reminders.ReminderSettings
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Manual constructor DI container keeping dependency wiring explicit and fast
 * without Hilt/Dagger/KSP build overhead.
 */
class KistContainer(context: Context) {
    val appContext: Context = context.applicationContext
    /** Failing storage (a full disk) ends the work that hit it, not the app; anything else is still a crash. */
    private val storageFailures = CoroutineExceptionHandler { _, e ->
        if (e is SQLiteException || e is IOException) {
            Log.w("KistContainer", "Background work failed", e)
        } else {
            Thread.currentThread().let { it.uncaughtExceptionHandler?.uncaughtException(it, e) }
        }
    }
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + storageFailures)

    /** Writes started from a screen that must finish even when that screen goes away; on the main thread, as its state is. */
    val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + storageFailures)

    val dbHelper = KistDatabaseHelper(appContext)

    /**
     * Roadmap 4.2: encrypted vault export / restore. Display, queue, AI-language and location preferences travel; the app-lock
     * setting and the Hugging Face token stay on this phone.
     */
    val backupManager = VaultBackupManager(
        context = appContext,
        dbHelper = dbHelper,
        settingsAllowlist = mapOf(
            UI_PREFS to setOf(KEY_THEME_MODE),
            EnrichmentQueue.PREFS_NAME to setOf(EnrichmentQueue.KEY_HEAVY_MODE),
            SummaryLanguageSetting.PREFS_NAME to setOf(SummaryLanguageSetting.KEY_LANGUAGE),
            LocationSettings.PREFS_NAME to setOf(
                LocationSettings.KEY_RECORD,
                LocationSettings.KEY_ASKED,
                LocationSettings.KEY_GEOCODER
            ),
            MapSettings.PREFS_NAME to setOf(MapSettings.KEY_ONLINE_TILES),
            ReminderSettings.PREFS_NAME to setOf(
                ReminderSettings.KEY_ENABLED,
                ReminderSettings.KEY_TIMING,
                ReminderSettings.KEY_MUTED
            )
        ),
        appVersion = BuildConfig.VERSION_NAME
    ).also { it.cleanUpLeftovers() }
    val thumbnailStore = ThumbnailStore(File(appContext.cacheDir, "thumbs"))
    val mediaManager = MediaStoreManager(appContext) { file ->
        thumbnailStore.deleteFor(file)
        ThumbnailCache.evict(file)
    }

    init {
        ThumbnailCache.configure(thumbnailStore)
        ThumbnailCache.clear()
    }

    val heuristicEmbeddingEngine = LocalHeuristicEmbeddingEngine()
    val stubOcrEngine = StubOcrEngine()
    val onnxOcrEngine = OnnxPaddleOcrEngine()
    val stubLlmEngine = StubLlmEngine()
    private val liteRtCacheDir = File(appContext.cacheDir, "litertlm")
    /** ADR 0016: multilingual text + photo embedder (768-dim, up to 4 096 tokens). */
    val embeddingGemma2Engine = LiteRtEmbeddingGemma2Engine(cacheDir = liteRtCacheDir)
    private val liteRtEngines: Map<String, LiteRtLmEngine> =
        listOf(ModelCatalog.GEMMA_4_E2B_ID, ModelCatalog.GEMMA_4_E4B_ID).associateWith { id ->
            LiteRtLmEngine(modelId = id, cacheDir = liteRtCacheDir)
        }

    val modelFileStore = ModelFileStore(appContext).also { it.cleanUpRetiredModels() }
    val modelDownloader = HuggingFaceModelDownloader(modelFileStore)

    private val managedRuntimes: Map<String, ManagedModelRuntime> =
        ModelCatalog.defaultModels.associate { model ->
            model.id to when (model.id) {
                ModelCatalog.EMBEDDING_GEMMA_2_ID -> embeddingGemma2Engine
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

    /** Settings **Unload after idle**: how long any model may sit unused before its RAM is freed. */
    val modelIdleSetting = ModelIdleSetting(appContext)
    val processMemory = ProcessMemory(appContext)

    /** Set while the ingest queue runs (see [EnrichmentQueue.isWorking]); idle eviction waits for it. */
    private val ingestWorking = AtomicBoolean(false)

    val modelLifecycleManager = DefaultModelLifecycleManager(
        storage = modelFileStore,
        runtimes = managedRuntimes,
        scope = appScope,
        idleTimeoutMs = { modelIdleSetting.current.timeoutMs },
        evictionHold = { ingestWorking.get() },
        memoryProbe = { processMemory.appPssBytes() },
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
        primary = embeddingGemma2Engine,
        fallback = heuristicEmbeddingEngine,
        ensurePrimaryLoaded = { modelManager.ensureAutoLoaded(ModelCatalog.EMBEDDING_GEMMA_2_ID) },
        isPrimaryAvailable = { modelManager.canAutoLoad(ModelCatalog.EMBEDDING_GEMMA_2_ID) },
        useTracker = modelLifecycleManager
    )

    val ocrEngine: OcrEngine = DelegatingOcrEngine(
        primary = onnxOcrEngine,
        fallback = stubOcrEngine,
        ensurePrimaryLoaded = { modelManager.ensureAutoLoaded(ModelCatalog.PADDLE_OCR_ID) },
        onPrimaryUsed = { modelLifecycleManager.touchModel(ModelCatalog.PADDLE_OCR_ID) },
        useTracker = modelLifecycleManager
    )

    val llmEngine = DelegatingLlmEngine(
        primaries = liteRtEngines,
        fallback = stubLlmEngine,
        selectedPrimaryId = { modelLifecycleManager.selectedModelId(ModelRole.LLM_VISION) },
        ensurePrimaryLoaded = { id -> modelManager.ensureAutoLoaded(id) },
        onPrimaryUsed = { id -> modelLifecycleManager.touchModel(id) },
        useTracker = modelLifecycleManager
    )

    val spaceClassifier = EmbeddingSpaceClassifier(embeddingEngine)

    /** Settings "Summary language": English (default), Auto, or Dutch for captions, summaries and tags. */
    val summaryLanguage = SummaryLanguageSetting(appContext)

    /** Gemma 4 caption/summary/tag/Space pass; inert until a LiteRT-LM bundle is installed & selected. */
    val llmEnricher = MemoryLlmEnricher(
        acquireEngine = { llmEngine.acquirePrimary() },
        isEngineAvailable = { llmEngine.hasSelectedPrimary },
        summaryLanguage = { summaryLanguage.current },
        // Only EmbeddingGemma 2 vectors carry meaning across languages; the hash fallback would misjudge echoes.
        semanticEcho = SemanticEchoGuard(
            embed = { text ->
                embeddingEngine.embedDocumentTagged(text).takeIf { it.modelId == embeddingGemma2Engine.modelId }?.values
            }
        )
    )

    /** Bundled GeoNames town list (about 4 MB heap), loaded on the first located memory. */
    private val offlinePlaceIndex: OfflinePlaceIndex? by lazy {
        runCatching { OfflinePlaceIndex.read(appContext.assets.open(OFFLINE_PLACES_ASSET)) }
            .onFailure { android.util.Log.w("Kist", "Offline place index unavailable", it) }
            .getOrNull()
    }

    val repository = KistRepository(
        context = appContext,
        dbHelper = dbHelper,
        mediaManager = mediaManager,
        embeddingEngine = embeddingEngine,
        ocrEngine = ocrEngine,
        spaceClassifier = spaceClassifier,
        llmEnricher = llmEnricher,
        offlinePlaces = { offlinePlaceIndex }
    )

    /** Location switches, the opt-in Android Geocoder, and the phone's own location (ADR 0013). */
    val locationSettings = LocationSettings(appContext)
    val geocoder = PlatformGeocoder(appContext)
    val deviceLocator = DeviceLocator(appContext)

    /** Online map tiles switch (ADR 0017); saved offline areas live in MapLibre's own database. */
    val mapSettings = MapSettings(appContext)
    val offlineAreas by lazy { OfflineAreas(appContext, mapSettings) }

    /** Roadmap 3.4: heavy VLM pass inline vs. deferred to charging + idle, plus manual Enrich pending. */
    val enrichmentQueue = EnrichmentQueue(
        context = appContext,
        repository = repository,
        isLlmAvailable = { llmEngine.hasSelectedPrimary },
        scope = appScope
    )

    private val ingestWatch = appScope.launch {
        enrichmentQueue.isWorking.collect { working -> ingestWorking.set(working) }
    }

    private val idleSettingWatch = appScope.launch {
        modelIdleSetting.option.drop(1).collect {
            modelLifecycleManager.rescheduleIdleEviction()
        }
    }

    /** Backlog "App Lock": on by default in the release "Kist", off in the debug "Kist Dev" so ADB testing stays easy. */
    val appLock = AppLock(
        prefs = appContext.getSharedPreferences(AppLock.PREFS_NAME, Context.MODE_PRIVATE),
        defaultEnabled = BuildConfig.APP_LOCK_DEFAULT,
        isDeviceSecure = { DeviceAuth.isDeviceSecure(appContext) }
    )

    /** Local reminders for memory events: plans again after every vault or setting change (debounced). */
    val reminderScheduler = ReminderScheduler(appContext, repository, ReminderSettings(appContext))

    @OptIn(FlowPreview::class)
    private val reminderReplan = appScope.launch(Dispatchers.IO) {
        combine(repository.changes, reminderScheduler.settings.state) { version, state -> version to state }
            .debounce(REMINDER_REPLAN_DEBOUNCE_MS)
            .collectLatest {
                runCatching { reminderScheduler.run() }
                    .onFailure { e -> android.util.Log.w("Kist", "Reminder planning failed", e) }
            }
    }

    private val uiPrefs = appContext.getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE)
    private val _themeMode = MutableStateFlow(ThemeMode.fromKey(uiPrefs.getString(KEY_THEME_MODE, null)))

    /** Active appearance override (`SYSTEM`, `LIGHT`, or `DARK`), persisted in [UI_PREFS]. */
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        uiPrefs.edit().putString(KEY_THEME_MODE, mode.key).apply()
        syncApplicationNightMode(mode)
    }

    /**
     * Persists the user's theme choice with Android's [UiModeManager] (API 31+) so cold-start splash
     * screens and `values-night/themes.xml` match immediately with zero white flash.
     */
    fun syncApplicationNightMode(mode: ThemeMode = _themeMode.value) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val uiMode = appContext.getSystemService(UiModeManager::class.java) ?: return
            val nightMode = when (mode) {
                ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
                ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
                ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
            }
            runCatching { uiMode.setApplicationNightMode(nightMode) }
        }
    }

    /** Export / restore runs on [appScope] so closing Settings does not stop it. */
    val backupController = BackupController(
        context = appContext,
        manager = backupManager,
        scope = appScope,
        onBeforeRestart = {
            thumbnailStore.clear()
            ThumbnailCache.clear()
            // Its answers cite memories by number, and those numbers now belong to the restored archive.
            File(appContext.filesDir, ASK_SESSION_FILE).delete()
        }
    )

    val folderBackupStore = FolderBackupStore(appContext)

    private val driveAuth = DriveAuth(
        context = appContext,
        clientId = BuildConfig.GOOGLE_CLIENT_ID,
        clientSecret = BuildConfig.GOOGLE_CLIENT_SECRET,
        secrets = KeystoreSecretWrapper("kist-google-drive")
    )
    private val driveClient = DriveClient(driveAuth)

    /** The backup to Google Drive (ADR 0031); [FolderBackupWorker] runs it. */
    val folderBackupManager = FolderBackupManager(appContext, backupManager, folderBackupStore) { DriveBackupFolder(driveClient) }
    val driveBackupController = DriveBackupController(
        context = appContext,
        manager = folderBackupManager,
        store = folderBackupStore,
        auth = driveAuth,
        scope = appScope,
        onRestoreReady = backupController::offerRestore
    )

    /** Plain Markdown + media export (ADR 0024); runs on [appScope] like the backup. */
    val plainExportController = PlainExportController(
        context = appContext,
        exporter = MarkdownVaultExporter(
            loadRecords = { repository.listAllMemories() },
            mediaFile = mediaManager::resolveMediaFile,
            loadLinks = { repository.allLinks() }
        ),
        scope = appScope
    )

    val recallPipeline = HybridRecallPipeline(
        searchSource = repository,
        embeddingEngine = embeddingEngine,
        llmEngine = llmEngine,
        resolveMediaPath = { relPath -> mediaManager.resolveMediaFile(relPath)?.absolutePath }
    )

    private val _vectorUpdate = MutableStateFlow<Pair<Int, Int>?>(null)

    /** (done, total) while [updateSearchVectors] runs, else `null`. */
    val vectorUpdate: StateFlow<Pair<Int, Int>?> = _vectorUpdate.asStateFlow()

    /**
     * Embeds what the selected search model is missing (ADR 0016) on [appScope], so closing Settings does not
     * stop it. A second call while one runs does nothing.
     */
    fun updateSearchVectors() {
        if (!_vectorUpdate.compareAndSet(null, 0 to 0)) return
        appScope.launch(Dispatchers.IO) {
            try {
                repository.updateSearchVectors { done, total -> _vectorUpdate.value = done to total }
            } catch (e: IllegalStateException) {
                android.util.Log.w("Kist", "Search vector update stopped", e)
            } finally {
                _vectorUpdate.value = null
            }
        }
    }

    private val askPrewarm = AtomicReference<Job?>(null)

    /**
     * Loads EmbeddingGemma and the selected Gemma ahead of the first question while the Ask screen is open. A
     * no-op when a load is already running, the model is warm, or no Gemma is installed and selected; the
     * models are evicted as usual once idle for the **Unload after idle** time.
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
        // Heavy models unload here without any other trace; say so, since a reload costs seconds.
        android.util.Log.i("Kist", "onTrimMemory level=$level -> $pressure")
        if (pressure == MemoryPressureLevel.MODERATE || pressure == MemoryPressureLevel.CRITICAL) {
            ThumbnailCache.clear()
            repository.trimCaches()
        }
        appScope.launch {
            modelManager.onMemoryPressure(pressure)
        }
    }

    fun onLowMemory() {
        ThumbnailCache.clear()
        repository.trimCaches()
        appScope.launch {
            modelManager.onMemoryPressure(MemoryPressureLevel.CRITICAL)
        }
    }

    fun mediaFileFor(relPath: String?): File? = mediaManager.mediaFileFor(relPath)

    fun resolveMediaFile(relPath: String?): File? = mediaManager.resolveMediaFile(relPath)

    /**
     * After an in-app note or camera capture: attach the phone's location when the user turned it on and
     * granted permission, then let the opt-in geocoder name it. Never blocks the capture itself.
     */
    suspend fun recordCaptureLocation(memoryId: Long) {
        if (!locationSettings.current.recordCaptureLocation) return
        val fix = deviceLocator.currentLocation() ?: return
        repository.attachDeviceLocation(memoryId, fix)
        afterLocated(listOf(memoryId))
    }

    /** Town name for a spot, from the bundled index only (no network). */
    fun offlinePlaceLabel(latitude: Double, longitude: Double): String? =
        offlinePlaceIndex?.nearest(latitude, longitude)?.label

    /** Towns in the bundled offline index (loads it once). */
    fun offlinePlaceCount(): Int = offlinePlaceIndex?.size ?: 0

    /** Queues street names for freshly located memories when the geocoder opt-in is on. */
    fun afterLocated(memoryIds: List<Long>) {
        if (locationSettings.current.geocoderEnabled && geocoder.isAvailable) {
            GeocodeWorker.enqueueNew(appContext, memoryIds)
        }
    }

    companion object {
        const val OFFLINE_PLACES_ASSET = "geo/places.kpl"
        private const val REMINDER_REPLAN_DEBOUNCE_MS = 1_500L
    }
}

/** The preferences file for how the app looks. */
internal const val UI_PREFS = "kist_ui"
internal const val KEY_THEME_MODE = "theme_mode"
