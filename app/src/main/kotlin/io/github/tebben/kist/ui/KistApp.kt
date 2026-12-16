package io.github.tebben.kist.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.tebben.kist.KistContainer
import io.github.tebben.kist.SharedIntakePayload
import io.github.tebben.kist.core.engine.DefaultModelLifecycleManager
import io.github.tebben.kist.core.engine.HeavyQueueState
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.ModelRole
import io.github.tebben.kist.core.model.ModelStatus
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.core.model.VaultStats
import io.github.tebben.kist.ui.ask.AnsweredAsk
import io.github.tebben.kist.ui.ask.AskScreen
import io.github.tebben.kist.ui.ask.PendingAsk
import io.github.tebben.kist.ui.components.AskGlyph
import io.github.tebben.kist.ui.components.FullScreenMediaViewer
import io.github.tebben.kist.ui.components.MemoryInspectorSheet
import io.github.tebben.kist.ui.components.StreamGlyph
import io.github.tebben.kist.ui.components.VaultGlyph
import io.github.tebben.kist.ui.engine.EnrichmentQueueUiState
import io.github.tebben.kist.ui.engine.LocalEngineSheet
import io.github.tebben.kist.ui.stream.StreamScreen
import io.github.tebben.kist.ui.theme.LocalKistColors
import io.github.tebben.kist.ui.vault.VaultScreen
import io.github.tebben.kist.widget.QuickCaptureRequest
import kotlinx.coroutines.launch
import java.time.LocalDate

enum class KistTab(val label: String) {
    STREAM("Stream"),
    VAULT("Vault"),
    ASK("Ask")
}

@Composable
fun KistApp(
    container: KistContainer,
    sharedIntake: SharedIntakePayload?,
    onConsumeSharedIntake: () -> Unit,
    quickCapture: QuickCaptureRequest? = null,
    onConsumeQuickCapture: () -> Unit = {}
) {
    val colors = LocalKistColors.current
    val scope = rememberCoroutineScope()

    var activeTab by remember { mutableStateOf(KistTab.STREAM) }
    var spaces by remember { mutableStateOf<List<Space>>(emptyList()) }
    var streamMemories by remember { mutableStateOf<List<MemoryRecord>>(emptyList()) }
    var vaultMemories by remember { mutableStateOf<List<MemoryRecord>>(emptyList()) }
    var vaultStats by remember { mutableStateOf(VaultStats(0, 0L, 1, 256)) }

    var draftText by remember { mutableStateOf("") }
    var draftMediaUri by remember { mutableStateOf<Uri?>(null) }
    var draftKind by remember { mutableStateOf(MemoryKind.FACT) }

    var vaultSearchQuery by remember { mutableStateOf("") }
    var vaultSelectedSpaceId by remember { mutableStateOf<Long?>(null) }

    var askScopeSpace by remember { mutableStateOf<Space?>(null) }
    var askQueryText by remember { mutableStateOf("") }
    var askResults by remember { mutableStateOf<List<AnsweredAsk>>(emptyList()) }
    var isQuerying by remember { mutableStateOf(false) }
    var pendingAsk by remember { mutableStateOf<PendingAsk?>(null) }

    var showEngineSheet by remember { mutableStateOf(false) }
    var isReindexing by remember { mutableStateOf(false) }
    var inspectedMemory by remember { mutableStateOf<MemoryRecord?>(null) }
    var viewerMemory by remember { mutableStateOf<MemoryRecord?>(null) }

    val models by container.modelManager.models.collectAsStateWithLifecycle()
    val installedModelsBytes by container.modelManager.installedModelsBytes.collectAsStateWithLifecycle()
    val hasHfToken by container.modelManager.hasHfToken.collectAsStateWithLifecycle()
    val enginePillLabel = remember(models) { DefaultModelLifecycleManager.computeStatusPillLabel(models) }
    val isEngineDownloading = models.any { it.status == ModelStatus.DOWNLOADING }
    val hasActiveEngine = models.any { it.status == ModelStatus.ACTIVE }
    val enrichmentMode by container.enrichmentQueue.mode.collectAsStateWithLifecycle()
    val isEnrichingNow by container.enrichmentQueue.isEnrichingNow.collectAsStateWithLifecycle()
    val heavyQueueState by container.enrichmentQueue.heavyQueueState
        .collectAsStateWithLifecycle(initialValue = HeavyQueueState.IDLE)

    suspend fun refreshVaultData() {
        spaces = container.repository.listSpaces()
        // Drop filters/scopes pointing at a deleted Space and pick up renamed/recolored ones.
        if (vaultSelectedSpaceId != null && spaces.none { it.id == vaultSelectedSpaceId }) {
            vaultSelectedSpaceId = null
        }
        askScopeSpace = askScopeSpace?.let { scoped -> spaces.firstOrNull { it.id == scoped.id } }
        streamMemories = container.repository.listMemories()
        vaultMemories = container.repository.listMemories(vaultSearchQuery, vaultSelectedSpaceId)
        vaultStats = container.repository.getVaultStats()
    }

    LaunchedEffect(Unit) {
        refreshVaultData()
    }

    LaunchedEffect(models.map { it.status }) {
        vaultStats = container.repository.getVaultStats()
    }

    LaunchedEffect(vaultSearchQuery, vaultSelectedSpaceId) {
        vaultMemories = container.repository.listMemories(vaultSearchQuery, vaultSelectedSpaceId)
    }

    // Manual or background AI passes finished: pick up new captions, summaries, tags, and Spaces.
    LaunchedEffect(isEnrichingNow, heavyQueueState) {
        if (!isEnrichingNow && heavyQueueState != HeavyQueueState.RUNNING) refreshVaultData()
    }

    // Widget shortcut: surface the Stream composer; StreamScreen focuses it or opens the camera.
    LaunchedEffect(quickCapture?.id) {
        if (quickCapture != null) {
            activeTab = KistTab.STREAM
            showEngineSheet = false
            inspectedMemory = null
            viewerMemory = null
        }
    }

    LaunchedEffect(sharedIntake?.id) {
        if (sharedIntake != null) {
            activeTab = KistTab.STREAM
            if (!sharedIntake.text.isNullOrBlank()) {
                draftText = sharedIntake.text
            }
            if (sharedIntake.imageUri != null) {
                draftMediaUri = sharedIntake.imageUri
                draftKind = MemoryKind.PHOTO
            }
            onConsumeSharedIntake()
        }
    }

    Scaffold(
        containerColor = colors.canvas,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.card)
                    .navigationBarsPadding()
            ) {
                HorizontalDivider(thickness = 1.dp, color = colors.border)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    KistTab.entries.forEach { tab ->
                        val selected = tab == activeTab
                        val tint = if (selected) colors.signal else colors.muted
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .clickable { activeTab = tab },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            when (tab) {
                                KistTab.STREAM -> StreamGlyph(color = tint, size = 18.dp)
                                KistTab.VAULT -> VaultGlyph(color = tint, size = 18.dp)
                                KistTab.ASK -> AskGlyph(color = tint, size = 18.dp)
                            }
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = tint,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        // Reserve bottomBar height, consume it from window insets, then apply imePadding()
        // so composers lift flush above the soft keyboard on edge-to-edge Android devices.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(bottom = innerPadding.calculateBottomPadding())
                .consumeWindowInsets(innerPadding)
                .imePadding()
        ) {
            when (activeTab) {
                KistTab.STREAM -> StreamScreen(
                    memories = streamMemories,
                    draftText = draftText,
                    draftMediaUri = draftMediaUri,
                    draftKind = draftKind,
                    enginePillLabel = enginePillLabel,
                    isEngineDownloading = isEngineDownloading,
                    hasActiveEngine = hasActiveEngine,
                    onDraftTextChange = { draftText = it },
                    onDraftMediaChange = { uri, kind ->
                        draftMediaUri = uri
                        draftKind = kind
                    },
                    onDraftKindChange = { draftKind = it },
                    onSubmitCapture = {
                        val textSnapshot = draftText
                        val uriSnapshot = draftMediaUri
                        val kindSnapshot = draftKind
                        draftText = ""
                        draftMediaUri = null
                        draftKind = MemoryKind.FACT
                        scope.launch {
                            val inserted = container.repository.captureQuickMemory(
                                kind = kindSnapshot,
                                rawText = textSnapshot,
                                mediaUri = uriSnapshot,
                                scheduleAsyncEnrichment = true
                            )
                            refreshVaultData()
                            container.repository.enrichMemory(inserted.raw.id)
                            refreshVaultData()
                            // Inline Gemma pass, or deferred to charging + idle per Local Engine setting.
                            if (container.enrichmentQueue.afterFastPass(inserted.raw.id)) {
                                refreshVaultData()
                            }
                        }
                    },
                    onSelectMemory = { inspectedMemory = it },
                    onOpenMedia = { viewerMemory = it },
                    onOpenEngine = { showEngineSheet = true },
                    resolveMediaFile = container::resolveMediaFile,
                    quickCapture = quickCapture,
                    onConsumeQuickCapture = onConsumeQuickCapture
                )

                KistTab.VAULT -> VaultScreen(
                    memories = vaultMemories,
                    spaces = spaces,
                    searchQuery = vaultSearchQuery,
                    selectedSpaceId = vaultSelectedSpaceId,
                    enginePillLabel = enginePillLabel,
                    isEngineDownloading = isEngineDownloading,
                    hasActiveEngine = hasActiveEngine,
                    onSearchQueryChange = { vaultSearchQuery = it },
                    onSelectSpace = { vaultSelectedSpaceId = it },
                    onCreateSpace = { name, description, colorHex ->
                        scope.launch {
                            val created = container.repository.createSpace(name, description, colorHex)
                            refreshVaultData()
                            vaultSelectedSpaceId = created.id
                        }
                    },
                    onUpdateSpace = { spaceId, name, description, colorHex ->
                        scope.launch {
                            container.repository.updateSpace(spaceId, name, description, colorHex)
                            refreshVaultData()
                        }
                    },
                    onDeleteSpace = { spaceId ->
                        scope.launch {
                            container.repository.deleteSpace(spaceId)
                            refreshVaultData()
                        }
                    },
                    onSelectMemory = { inspectedMemory = it },
                    onOpenMedia = { viewerMemory = it },
                    onOpenEngine = { showEngineSheet = true },
                    resolveMediaFile = container::resolveMediaFile
                )

                KistTab.ASK -> AskScreen(
                    answers = askResults,
                    spaces = spaces,
                    selectedScopeSpace = askScopeSpace,
                    queryText = askQueryText,
                    isQuerying = isQuerying,
                    pendingAsk = pendingAsk,
                    onQueryTextChange = { askQueryText = it },
                    onSelectScope = { askScopeSpace = it },
                    onSubmitQuery = { question ->
                        val trimmed = question.trim()
                        if (trimmed.isNotEmpty() && !isQuerying) {
                            askQueryText = ""
                            isQuerying = true
                            pendingAsk = PendingAsk.start(trimmed)
                            scope.launch {
                                try {
                                    val res = container.recallPipeline.ask(
                                        question = trimmed,
                                        today = LocalDate.now(),
                                        spaceId = askScopeSpace?.id,
                                        onProgress = { stage -> pendingAsk = pendingAsk?.advance(stage) }
                                    )
                                    val answered = pendingAsk?.complete(res) ?: AnsweredAsk(res)
                                    askResults = askResults + answered
                                } finally {
                                    pendingAsk = null
                                    isQuerying = false
                                }
                            }
                        }
                    },
                    onClickCitation = { memoryId ->
                        scope.launch {
                            inspectedMemory = container.repository.getRecordsByIds(listOf(memoryId)).firstOrNull()
                        }
                    },
                    resolveMediaFile = container::resolveMediaFile
                )
            }
        }
    }

    if (showEngineSheet) {
        LocalEngineSheet(
            models = models,
            stats = vaultStats,
            installedModelsBytes = installedModelsBytes,
            hasHfToken = hasHfToken,
            isReindexing = isReindexing,
            enrichmentQueue = EnrichmentQueueUiState(
                mode = enrichmentMode,
                queueState = heavyQueueState,
                pendingAiCount = vaultStats.pendingLlmEnrichmentCount,
                hasInstalledLlm = models.any {
                    it.role == ModelRole.LLM_VISION &&
                        (it.status == ModelStatus.DOWNLOADED || it.status == ModelStatus.ACTIVE)
                },
                isEnrichingNow = isEnrichingNow
            ),
            onSelectEnrichmentMode = { mode -> container.enrichmentQueue.setMode(mode) },
            onEnrichPending = { container.enrichmentQueue.enrichPendingNow() },
            onDownloadModel = { modelId -> container.modelManager.startDownload(modelId) },
            onImportModelFiles = { modelId, uris -> container.modelManager.startSafImport(modelId, uris) },
            onCancelTransfer = { modelId -> container.modelManager.cancelTransfer(modelId) },
            onSelectModel = { modelId ->
                scope.launch {
                    container.modelManager.selectModel(modelId)
                    vaultStats = container.repository.getVaultStats()
                }
            },
            onLoadModel = { modelId ->
                scope.launch {
                    container.modelManager.loadModel(modelId)
                    vaultStats = container.repository.getVaultStats()
                }
            },
            onUnloadModel = { modelId ->
                scope.launch {
                    container.modelManager.unloadModel(modelId)
                    vaultStats = container.repository.getVaultStats()
                }
            },
            onUnloadHeavyModels = { scope.launch { container.modelManager.unloadHeavyModels() } },
            onDeleteModel = { modelId ->
                scope.launch {
                    container.modelManager.deleteModel(modelId)
                    vaultStats = container.repository.getVaultStats()
                }
            },
            onSaveHfToken = { token -> container.modelManager.saveHfToken(token) },
            onClearHfToken = { container.modelManager.clearHfToken() },
            onReindexVault = {
                if (!isReindexing) {
                    isReindexing = true
                    scope.launch {
                        container.repository.reindexAll()
                        refreshVaultData()
                        isReindexing = false
                    }
                }
            },
            onDismiss = { showEngineSheet = false }
        )
    }

    inspectedMemory?.let { record ->
        MemoryInspectorSheet(
            record = record,
            spaces = spaces,
            mediaFile = container.resolveMediaFile(record.raw.mediaRelPath),
            onAssignSpace = { spaceId ->
                scope.launch {
                    val updated = container.repository.assignMemorySpace(
                        memoryId = record.raw.id,
                        spaceId = spaceId,
                        lockByUser = true
                    )
                    if (updated != null) {
                        inspectedMemory = updated
                    }
                    refreshVaultData()
                }
            },
            onEditText = { text ->
                scope.launch {
                    val memoryId = record.raw.id
                    container.repository.editMemoryText(memoryId, text)?.let { updated ->
                        if (inspectedMemory?.raw?.id == memoryId) inspectedMemory = updated
                    }
                    refreshVaultData()
                    if (container.enrichmentQueue.afterFastPass(memoryId)) {
                        val enriched = container.repository.getRecordsByIds(listOf(memoryId)).firstOrNull()
                        if (enriched != null && inspectedMemory?.raw?.id == memoryId) inspectedMemory = enriched
                        refreshVaultData()
                    }
                }
            },
            onDeleteMemory = {
                inspectedMemory = null
                scope.launch {
                    container.repository.deleteMemory(record.raw.id)
                    refreshVaultData()
                }
            },
            onOpenMedia = { viewerMemory = record },
            onDismiss = { inspectedMemory = null }
        )
    }

    viewerMemory?.let { record ->
        val file = container.resolveMediaFile(record.raw.mediaRelPath)
        if (file == null) {
            viewerMemory = null
        } else {
            FullScreenMediaViewer(
                file = file,
                stamp = "${record.raw.code} · ${record.raw.capturedDate} ${record.raw.capturedTime}",
                onDismiss = { viewerMemory = null }
            )
        }
    }
}
