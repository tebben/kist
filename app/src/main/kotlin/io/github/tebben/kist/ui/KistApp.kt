package io.github.tebben.kist.ui

import androidx.compose.runtime.produceState
import io.github.tebben.kist.core.model.KistClock
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.tebben.kist.BuildConfig
import io.github.tebben.kist.KistContainer
import io.github.tebben.kist.core.engine.DefaultModelLifecycleManager
import io.github.tebben.kist.core.engine.HeavyQueueState
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.ModelRole
import io.github.tebben.kist.core.model.ModelStatus
import io.github.tebben.kist.core.model.StreamPaging
import io.github.tebben.kist.ui.ask.AskScreen
import io.github.tebben.kist.ui.components.AiPassState
import io.github.tebben.kist.ui.components.AskGlyph
import io.github.tebben.kist.ui.components.StatusState
import io.github.tebben.kist.ui.components.StatusWord
import io.github.tebben.kist.ui.components.FullScreenMediaViewer
import io.github.tebben.kist.ui.components.HeaderStyle
import io.github.tebben.kist.ui.components.Op1NavPillKey
import io.github.tebben.kist.ui.components.Op1SeamWidth
import io.github.tebben.kist.ui.components.Op1TileCorner
import io.github.tebben.kist.ui.components.Op1UnibodyHeader
import io.github.tebben.kist.ui.components.Op1UnibodySideRail
import io.github.tebben.kist.ui.components.TickerLine
import io.github.tebben.kist.ui.components.op1MicroGrain
import io.github.tebben.kist.ui.components.op1Palette
import io.github.tebben.kist.ui.components.op1RecessedBezel
import io.github.tebben.kist.core.engine.EventResolver
import io.github.tebben.kist.ui.components.LocalOpenEventDay
import io.github.tebben.kist.ui.vault.DatesPane
import io.github.tebben.kist.ui.vault.VaultView
import io.github.tebben.kist.ui.components.ComposerTouchZone
import io.github.tebben.kist.ui.components.LocalAiPassState
import io.github.tebben.kist.ui.components.LocalComposerTouchZone
import io.github.tebben.kist.ui.components.MemoryInspectorSheet
import io.github.tebben.kist.ui.components.StreamGlyph
import io.github.tebben.kist.ui.components.VaultGlyph
import io.github.tebben.kist.ui.components.dismissFocusOnTapOutside
import io.github.tebben.kist.ui.components.rememberKeyboardDismiss
import io.github.tebben.kist.ui.engine.RemindersSection
import io.github.tebben.kist.ui.engine.ModelMemorySection
import io.github.tebben.kist.ui.engine.EngineSection
import io.github.tebben.kist.ui.engine.AppLockCard
import io.github.tebben.kist.ui.engine.BackupCard
import io.github.tebben.kist.ui.engine.BackupDialogs
import io.github.tebben.kist.ui.engine.PlainExportCard
import io.github.tebben.kist.ui.engine.BackupUiState
import io.github.tebben.kist.ui.engine.PlacesSection
import io.github.tebben.kist.ui.stream.isInAppCameraUri
import io.github.tebben.kist.location.CaptureLocationPrompt
import io.github.tebben.kist.location.DeviceLocator
import io.github.tebben.kist.ui.engine.EnrichmentQueueUiState
import io.github.tebben.kist.ui.engine.LocalEngineSheet
import io.github.tebben.kist.ui.stream.StreamScreen
import io.github.tebben.kist.ui.theme.LocalKistColors
import io.github.tebben.kist.ui.vault.VaultScreen
import io.github.tebben.kist.ui.vault.VaultMapPane
import io.github.tebben.kist.ui.map.KistMapStyle
import io.github.tebben.kist.ui.map.MapBase
import io.github.tebben.kist.widget.QuickCaptureRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

private const val CHANGE_REFRESH_GAP_MS = 300L
internal const val UI_PREFS = "kist_ui"
internal const val KEY_REINDEX_BANNER_DISMISSED = "reindex_banner_dismissed_v4"
internal const val KEY_HEADER_STYLE = "header_style"
internal const val KEY_THEME_MODE = "theme_mode"

enum class KistTab(val label: String) {
    STREAM("Stream"),
    VAULT("Vault"),
    ASK("Ask")
}

/** Stream ticker: the soonest upcoming date in your memories, else the last thing you saved. */
private fun streamTicker(memories: List<MemoryRecord>): TickerLine {
    val today = KistClock.today()
    val next = memories
        .mapNotNull { record ->
            EventResolver.resolve(record, today)?.takeIf { it.isUpcoming(today) }?.let { it.start to record }
        }
        .minByOrNull { it.first }
    if (next != null) {
        val (date, record) = next
        val days = java.time.temporal.ChronoUnit.DAYS.between(today, date.date).coerceAtLeast(0)
        val whenLabel = when (days) {
            0L -> "today"
            1L -> "tomorrow"
            else -> "in $days d"
        }
        return TickerLine("NEXT", "${tickerTitle(record.raw.text)} · $whenLabel ${date.time?.toString() ?: ""}".trimEnd())
    }
    val last = memories.firstOrNull() ?: return TickerLine("EMPTY", "Drop your first memory below")
    return TickerLine("SAVED", "${last.raw.code} · ${last.raw.capturedTime}")
}

private val TICKER_DATE_TAIL = Regex("""\s+(on|at)?\s*\d{4}-\d{2}-\d{2}.*$""")

/** Reads [state] in its own recompose scope, so only [content] reruns when it changes. */
@Composable
private fun <T> ReadState(state: State<T>, content: @Composable (T) -> Unit) {
    content(state.value)
}

/** Short ticker title: the text up to its first comma or date, cut on a word boundary. */
private fun tickerTitle(text: String): String {
    val head = text.split(',', '\n').first().replace(TICKER_DATE_TAIL, "").trim()
    if (head.length <= 24) return head
    return head.take(24).substringBeforeLast(' ').trimEnd() + "…"
}

/** Function colour per tab: orange = capture, yellow = find, blue = ask. */
@Composable
fun KistTab.color(): Color {
    val c = LocalKistColors.current
    return when (this) {
        KistTab.STREAM -> c.signal
        KistTab.VAULT -> c.find
        KistTab.ASK -> c.ask
    }
}

/**
 * Unibody OP-1 bottom keybed row sitting directly inside the continuous 1.5.dp black seam frame:
 * 3 icon-only extruded pills (Stream, Vault, Ask) with Active Style B (coloured icon + pinpoint dot).
 */
@Composable
internal fun Keybed(activeTab: KistTab, onSelect: (KistTab) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Op1SeamWidth)
    ) {
        KistTab.entries.forEachIndexed { idx, tab ->
            val shape = when (idx) {
                0 -> RoundedCornerShape(topStart = Op1TileCorner, topEnd = Op1TileCorner, bottomStart = 4.dp, bottomEnd = Op1TileCorner)
                KistTab.entries.lastIndex -> RoundedCornerShape(topStart = Op1TileCorner, topEnd = Op1TileCorner, bottomStart = Op1TileCorner, bottomEnd = 4.dp)
                else -> RoundedCornerShape(Op1TileCorner)
            }
            Op1NavPillKey(
                accentColor = tab.color(),
                active = tab == activeTab,
                description = tab.label,
                onClick = { onSelect(tab) },
                cornerShape = shape,
                modifier = Modifier.weight(1f)
            ) { ink ->
                when (tab) {
                    KistTab.STREAM -> StreamGlyph(color = ink, size = 19.dp)
                    KistTab.VAULT -> VaultGlyph(color = ink, size = 19.dp)
                    KistTab.ASK -> AskGlyph(color = ink, size = 19.dp)
                }
            }
        }
    }
}

@Composable
fun KistApp(
    container: KistContainer,
    quickCapture: QuickCaptureRequest? = null,
    onConsumeQuickCapture: () -> Unit = {},
    /** A reminder notification was tapped: open this memory in the inspector. */
    openMemoryId: Long? = null,
    onConsumeOpenMemory: () -> Unit = {}
) {
    val colors = LocalKistColors.current
    val dismissKeyboard = rememberKeyboardDismiss()

    val state = rememberKistAppState(container)
    val scope = state.scope
    val nav = state.navigation
    val vault = state.vault
    val ask = state.ask
    val inspector = state.inspector

    val streamScrollProgress = remember { mutableStateOf(0f) }
    val vaultScrollProgress = remember { mutableStateOf(0f) }
    val askScrollProgress = remember { mutableStateOf(0f) }

    // Read only inside the Stream branch below (ReadState), so typing recomposes the Stream screen, not the header.
    val draftTextState = remember { mutableStateOf("") }
    var draftMediaUri by remember { mutableStateOf<Uri?>(null) }

    // Memory saved just before the one-time "save where you are?" question; it gets the location if allowed.
    var locationAskMemoryId by remember { mutableStateOf<Long?>(null) }
    var locationPermissionMemoryId by remember { mutableStateOf<Long?>(null) }
    val mapSettings by container.mapSettings.state.collectAsStateWithLifecycle()
    val uiPrefs = remember { container.appContext.getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE) }
    var headerStyle by remember {
        mutableStateOf(
            runCatching { HeaderStyle.valueOf(uiPrefs.getString(KEY_HEADER_STYLE, null) ?: "") }.getOrDefault(HeaderStyle.STRIP)
        )
    }
    var reindexBannerDismissed by remember { mutableStateOf(uiPrefs.getBoolean(KEY_REINDEX_BANNER_DISMISSED, false)) }

    var showEngineSheet by remember { mutableStateOf(false) }
    val backupState by container.backupController.state.collectAsState()
    val backupExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri -> container.backupController.onExportTargetPicked(uri) }
    val backupRestoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> container.backupController.onRestoreFilePicked(uri) }
    val plainExportState by container.plainExportController.state.collectAsState()
    val plainExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> container.plainExportController.onFolderPicked(uri) }
    val vectorUpdate by container.vectorUpdate.collectAsState()
    var viewerMemory by remember { mutableStateOf<MemoryRecord?>(null) }
    val context = LocalContext.current

    /** Images open in the in-app zoom viewer; PDF / text files open in an on-device viewer app. */
    fun openMedia(record: MemoryRecord) {
        if (record.raw.kind == MemoryKind.FILE) {
            container.resolveMediaFile(record.raw.mediaRelPath)?.let { VaultFileOpener.open(context, it) }
        } else {
            viewerMemory = record
        }
    }

    val models by container.modelManager.models.collectAsStateWithLifecycle()
    val installedModelsBytes by container.modelManager.installedModelsBytes.collectAsStateWithLifecycle()
    val hasHfToken by container.modelManager.hasHfToken.collectAsStateWithLifecycle()
    val enginePillLabel = remember(models) { DefaultModelLifecycleManager.computeStatusPillLabel(models) }
    val isEngineDownloading = models.any { it.status == ModelStatus.DOWNLOADING }
    val hasActiveEngine = models.any { it.status == ModelStatus.ACTIVE }
    val headerLocation by container.locationSettings.state.collectAsStateWithLifecycle()
    val headerLock by container.appLock.state.collectAsStateWithLifecycle()
    val enrichmentMode by container.enrichmentQueue.mode.collectAsStateWithLifecycle()
    val summaryLanguage by container.summaryLanguage.language.collectAsStateWithLifecycle()
    val isEnrichingNow by container.enrichmentQueue.isEnrichingNow.collectAsStateWithLifecycle()
    val heavyQueueState by container.enrichmentQueue.heavyQueueState
        .collectAsStateWithLifecycle(initialValue = HeavyQueueState.IDLE)

    LaunchedEffect(Unit) {
        state.refresh()
    }

    LaunchedEffect(models.map { it.status }) {
        state.refreshStats()
    }

    // Change refreshes skip the Vault list while it is off screen; catch up when it opens. Opening Ask starts
    // loading the models in the background, so the first question does not wait for multi-gigabyte weights.
    LaunchedEffect(nav.activeTab) {
        if (nav.activeTab == KistTab.VAULT) vault.load()
        if (nav.activeTab == KistTab.ASK) container.prewarmAsk()
    }

    LaunchedEffect(state.streamLimit) {
        if (state.streamLimit > StreamPaging.PAGE_SIZE) state.loadStreamWindow()
    }

    LaunchedEffect(vault.query, vault.spaceId, vault.filter, vault.searchMode, vault.knownPlaceId) {
        vault.search()
    }

    // Runs right after new search results compose so Vault always starts cleanly at rank 1.
    LaunchedEffect(vault.searchVersion) {
        if (vault.searchVersion > 0 && !vault.isMapView) {
            vault.listState.scrollToItem(0)
        }
    }

    LaunchedEffect(vault.view) {
        if (vault.view == VaultView.DATES) vault.loadDates()
    }

    LaunchedEffect(vault.isMapView) {
        if (vault.isMapView) {
            vault.loadMap()
            container.deviceLocator.cachedLocation()?.let { vault.userLocation = it.latitude to it.longitude }
            container.deviceLocator.currentLocation(timeoutMs = 5_000L)?.let {
                vault.userLocation = it.latitude to it.longitude
            }
        } else {
            vault.mapFocusId = null
        }
    }

    LaunchedEffect(vault.limit) {
        if (vault.limit > StreamPaging.PAGE_SIZE) vault.load()
    }

    // Captures from the Share Sheet or the background worker land while Kist is in the background.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        ask.onResume()
        scope.launch { state.refresh() }
    }

    val hasPendingMemories = state.streamMemories.any { it.derived.status == EnrichmentStatus.PENDING }

    // Every committed write (fast pass, AI pass, Share Sheet capture, worker) bumps repository.changes, so
    // cards move from READING… to their detected type without polling. Bursts are coalesced to one refresh
    // per CHANGE_REFRESH_GAP_MS, and nothing runs while Kist is in the background (ON_RESUME catches up).
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            container.repository.changes
                .drop(1)
                .conflate()
                .collect {
                    state.refresh(includeVault = nav.activeTab == KistTab.VAULT)
                    delay(CHANGE_REFRESH_GAP_MS)
                }
        }
    }

    val inspectedMemory = inspector.inspected
    LaunchedEffect(inspectedMemory?.raw?.id, inspectedMemory?.derived?.status) {
        inspector.loadDuplicates()
    }

    // Dates found in the text, file name or file (ADR 0022); OCR may still be running when the Inspector opens.
    LaunchedEffect(inspectedMemory?.raw?.id, inspectedMemory?.derived?.status, inspectedMemory?.raw?.capturedDate) {
        inspector.loadDateSuggestions()
    }

    // Manual or background AI passes finished: pick up new captions, summaries, tags, and Spaces.
    LaunchedEffect(isEnrichingNow, heavyQueueState) {
        if (!isEnrichingNow && heavyQueueState != HeavyQueueState.RUNNING) state.refresh()
    }

    // Widget shortcut: surface the Stream composer; StreamScreen focuses it or opens the camera.
    LaunchedEffect(quickCapture?.id) {
        if (quickCapture != null) {
            nav.resetToStream()
            showEngineSheet = false
            inspector.inspected = null
            viewerMemory = null
        }
    }

    LaunchedEffect(openMemoryId) {
        val id = openMemoryId ?: return@LaunchedEffect
        val record = container.repository.getRecordsByIds(listOf(id)).firstOrNull()
        onConsumeOpenMemory()
        if (record != null) {
            showEngineSheet = false
            viewerMemory = null
            inspector.inspected = record
        }
    }

    val composerTouchZone = remember { ComposerTouchZone() }
    fun navigateToTab(tab: KistTab) {
        if (tab == nav.activeTab) {
            when (tab) {
                KistTab.STREAM -> state.streamScrollToTopSignal++
                KistTab.VAULT -> when (vault.view) {
                    VaultView.LIST -> vault.scrollToTopSignal++
                    VaultView.DATES -> vault.datesTodaySignal++
                    VaultView.MAP -> Unit
                }
                KistTab.ASK -> Unit
            }
            return
        }
        if (composerTouchZone.isFocused) {
            composerTouchZone.isFocused = false
            dismissKeyboard()
        }
        nav.goTo(tab)
    }
    /** Vault DATES view at today, or at [day] (a Stream slot's calendar tile), with the current filters cleared. */
    fun openDates(day: LocalDate?) {
        vault.showDates(day ?: KistClock.today())
        navigateToTab(KistTab.VAULT)
    }
    BackHandler(enabled = nav.activeTab != KistTab.STREAM) {
        if (composerTouchZone.isFocused) {
            composerTouchZone.isFocused = false
            dismissKeyboard()
        }
        if (nav.activeTab == KistTab.VAULT && vault.view != VaultView.LIST) {
            vault.view = VaultView.LIST
        } else {
            nav.back()
        }
    }
    CompositionLocalProvider(
        LocalAiPassState provides AiPassState(
            memoryIds = inspector.aiInFlight,
            sweepRunning = isEnrichingNow || heavyQueueState == HeavyQueueState.RUNNING
        ),
        LocalComposerTouchZone provides composerTouchZone,
        LocalOpenEventDay provides { day -> openDates(day) }
    ) {
        val palette = op1Palette()
        val density = LocalDensity.current
        val imeBottom = WindowInsets.ime.getBottom(density)
        val navBottom = WindowInsets.navigationBars.getBottom(density)
        val keyboardVisible = imeBottom > navBottom

        // Unibody OP-1 Tape Deck shell: one continuous anodized bezel and one unbroken 1.5.dp black
        // modular seam frame from top OLED + ENG key through the scrolling reel down to the 3-key keybed.
        val isLightChassis = palette.chassis.luminance() > 0.5f
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.chassis)
                .op1MicroGrain(if (isLightChassis) 0.058f else 0.048f, coarse = true)
                .dismissFocusOnTapOutside(composerTouchZone, dismissKeyboard)
                .statusBarsPadding()
                .then(if (keyboardVisible) Modifier.imePadding() else Modifier.navigationBarsPadding())
        ) {
            val busyLabel = when {
                ask.isQuerying -> "RECALL"
                vault.isSearching && nav.activeTab == KistTab.VAULT -> "SEARCH"
                hasPendingMemories -> "READING"
                inspector.aiInFlight.isNotEmpty() || isEnrichingNow || heavyQueueState == HeavyQueueState.RUNNING -> "AI PASS"
                state.isReindexing -> "RE-INDEX"
                isEngineDownloading -> "DOWNLOAD"
                else -> null
            }
            val busy = busyLabel != null
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 7.dp, end = 5.dp, top = 4.dp, bottom = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .op1RecessedBezel(palette, cornerRadius = 6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.seam)
                        .padding(Op1SeamWidth),
                    verticalArrangement = Arrangement.spacedBy(Op1SeamWidth)
                ) {
                val toggleHeader = {
                    headerStyle = if (headerStyle == HeaderStyle.STRIP) HeaderStyle.PANEL else HeaderStyle.STRIP
                    uiPrefs.edit().putString(KEY_HEADER_STYLE, headerStyle.name).apply()
                }
                val ticker = when (nav.activeTab) {
                    // Kept per list: this scope recomposes on every keystroke in the composer.
                    KistTab.STREAM -> remember(state.streamMemories) { streamTicker(state.streamMemories) }
                    KistTab.VAULT -> when {
                        vault.query.isNotBlank() -> TickerLine(
                            "FIND",
                            "${vault.result.records.size} hits for \u201c${vault.query.trim()}\u201d · ${vault.searchMode.label}"
                        )
                        else -> TickerLine(
                            "VAULT",
                            "%03d memories · %d %s".format(state.vaultStats.memoryCount, state.spaces.size, if (state.spaces.size == 1) "space" else "spaces")
                        )
                    }
                    KistTab.ASK -> ask.answers.lastOrNull()?.let { last ->
                        TickerLine(
                            "Q%02d".format(ask.answers.size),
                            last.result.question + (last.result.citations.firstOrNull()?.let { " → ${it.memoryCode}" } ?: "")
                        )
                    } ?: TickerLine("ASK", "Scope ${ask.scopeSpace?.name ?: "all spaces"} · answers cite sources")
                }
                val aiInstalled = models.any {
                    it.role == ModelRole.LLM_VISION && (it.status == ModelStatus.ACTIVE || it.status == ModelStatus.DOWNLOADED)
                }
                val ocrInstalled = models.any {
                    it.role == ModelRole.OCR && (it.status == ModelStatus.ACTIVE || it.status == ModelStatus.DOWNLOADED)
                }
                val aiWorking = ask.isQuerying || inspector.aiInFlight.isNotEmpty() || isEnrichingNow ||
                    heavyQueueState == HeavyQueueState.RUNNING
                val statuses = listOf(
                    StatusWord(
                        "AI",
                        when {
                            aiInstalled && aiWorking -> StatusState.BUSY
                            aiInstalled -> StatusState.READY
                            else -> StatusState.OFF
                        }
                    ),
                    StatusWord("OCR", if (ocrInstalled) StatusState.READY else StatusState.OFF),
                    StatusWord("GPS", if (headerLocation.recordCaptureLocation) StatusState.ON else StatusState.OFF),
                    StatusWord("LOCK", if (headerLock.active) StatusState.ON else StatusState.OFF)
                )
                val headerClock by produceState(initialValue = headerClockText()) {
                    while (true) {
                        delay(60_000L - KistClock.millis() % 60_000L)
                        value = headerClockText()
                    }
                }
                val searching = nav.activeTab == KistTab.VAULT && vault.query.isNotBlank()
                Op1UnibodyHeader(
                    modeIndex = nav.activeTab.ordinal,
                    modeColor = nav.activeTab.color(),
                    counterLabel = when {
                        searching -> "HITS"
                        nav.activeTab == KistTab.ASK -> "ASKED"
                        else -> "MEM"
                    },
                    counter = when {
                        searching -> vault.result.records.size
                        nav.activeTab == KistTab.ASK -> ask.answers.size
                        else -> state.vaultStats.memoryCount
                    },
                    counterColor = if (searching) colors.find else colors.displayInk,
                    clock = headerClock,
                    dateStamp = KistClock.today().toString(),
                    ticker = ticker,
                    statuses = statuses,
                    busy = busy,
                    busyLabel = busyLabel,
                    engineReady = aiInstalled || ocrInstalled,
                    compact = headerStyle == HeaderStyle.STRIP,
                    onOpenEngine = { showEngineSheet = true },
                    onToggleStyle = toggleHeader,
                    onTickerClick = if (nav.activeTab == KistTab.STREAM && ticker.key == "NEXT") {
                        { openDates(null) }
                    } else {
                        null
                    },
                    scrollProgress = { if (nav.activeTab == KistTab.STREAM) streamScrollProgress.value else 0f }
                )
              Box(Modifier.weight(1f)) {
                when (nav.activeTab) {
                    KistTab.STREAM -> ReadState(draftTextState) { draftText ->
                      StreamScreen(
                        memories = state.streamMemories,
                        loadedLimit = state.streamLimit,
                        onLoadMore = { state.streamLimit = StreamPaging.nextLimit(state.streamLimit) },
                        jumpToMemoryId = state.streamJumpToId,
                        onJumpHandled = { state.streamJumpToId = null },
                        draftText = draftText,
                        draftMediaUri = draftMediaUri,
                        enginePillLabel = enginePillLabel,
                        isEngineDownloading = isEngineDownloading,
                        hasActiveEngine = hasActiveEngine,
                        onDraftTextChange = { draftTextState.value = it },
                        onDraftMediaChange = { draftMediaUri = it },
                        onSubmitCapture = {
                            val textSnapshot = draftTextState.value
                            val uriSnapshot = draftMediaUri
                            draftTextState.value = ""
                            draftMediaUri = null
                            scope.launch {
                                // The repository decides image vs. file; enrichment detects photo/screenshot/receipt/document.
                                val inserted = container.repository.captureQuickMemory(
                                    rawText = textSnapshot,
                                    mediaUri = uriSnapshot,
                                    scheduleAsyncEnrichment = true
                                )
                                if (inserted == null) {
                                    Toast.makeText(context, "Unsupported file type", Toast.LENGTH_SHORT).show()
                                    return@launch
                                }
                                // An old photo sorts by its EXIF date, possibly far below the loaded window.
                                container.repository.streamPositionOf(inserted.raw.id)?.let { position ->
                                    state.streamLimit = StreamPaging.limitToInclude(position, state.streamLimit)
                                }
                                state.refresh()
                                state.streamJumpToId = inserted.raw.id
                                // Notes and camera shots get the phone's location (opt-in); imported images keep
                                // their own GPS tags. The fix may take seconds, so it runs beside enrichment.
                                if (uriSnapshot == null || isInAppCameraUri(uriSnapshot)) {
                                    if (!container.locationSettings.current.askedAboutCaptureLocation) {
                                        locationAskMemoryId = inserted.raw.id
                                    } else {
                                        scope.launch {
                                            container.recordCaptureLocation(inserted.raw.id)
                                            state.refresh()
                                        }
                                    }
                                } else if (inserted.location != null) {
                                    container.afterLocated(listOf(inserted.raw.id))
                                }
                                container.repository.enrichMemory(inserted.raw.id)
                                state.refresh()
                                // Inline Gemma pass, or deferred to charging + idle per Local Engine setting.
                                if (inspector.afterFastPassTracked(inserted.raw.id)) {
                                    state.refresh()
                                }
                            }
                        },
                        onSelectMemory = { inspector.inspected = it },
                        onOpenMedia = ::openMedia,
                        onOpenEngine = { showEngineSheet = true },
                        resolveMediaFile = container::mediaFileFor,
                        quickCapture = quickCapture,
                        onConsumeQuickCapture = onConsumeQuickCapture,
                        memoryCount = state.vaultStats.memoryCount,
                        onScrollProgressChange = { streamScrollProgress.value = it },
                        scrollToTopSignal = state.streamScrollToTopSignal,
                        reindexCount = if (reindexBannerDismissed) 0 else state.vaultStats.undetectedMediaCount,
                        isReindexing = state.isReindexing && !reindexBannerDismissed,
                        onReindex = state::startReindex,
                        onDismissReindex = {
                            reindexBannerDismissed = true
                            uiPrefs.edit().putBoolean(KEY_REINDEX_BANNER_DISMISSED, true).apply()
                        }
                    )
                    }

                    KistTab.VAULT -> VaultScreen(
                        memories = vault.result.records,
                        searchRanks = if (vault.result.rankedByRelevance) vault.result.ranks else emptyMap(),
                        listState = vault.listState,
                        loadedLimit = vault.limit,
                        onLoadMore = { vault.limit = StreamPaging.nextLimit(vault.limit) },
                        totalMemoryCount = state.vaultStats.memoryCount,
                        spaces = state.spaces,
                        searchQuery = vault.query,
                        selectedSpaceId = vault.spaceId,
                        enginePillLabel = enginePillLabel,
                        isEngineDownloading = isEngineDownloading,
                        hasActiveEngine = hasActiveEngine,
                        onSearchQueryChange = { vault.query = it },
                        onSelectSpace = { vault.spaceId = it },
                        selectedFilter = vault.filter,
                        knownPlaces = state.knownPlaces,
                        selectedKnownPlaceId = vault.knownPlaceId,
                        onSelectKnownPlace = { vault.knownPlaceId = it },
                        searchMode = vault.searchMode,
                        onSearchModeChange = { vault.searchMode = it },
                        isSearchInProgress = vault.isSearching,
                        onSelectFilter = { vault.filter = it },
                        onCreateSpace = { name, description, colorHex ->
                            scope.launch {
                                val created = container.repository.createSpace(name, description, colorHex)
                                state.refresh()
                                vault.spaceId = created.id
                            }
                        },
                        onUpdateSpace = { spaceId, name, description, colorHex ->
                            scope.launch {
                                container.repository.updateSpace(spaceId, name, description, colorHex)
                                state.refresh()
                            }
                        },
                        onDeleteSpace = { spaceId ->
                            scope.launch {
                                container.repository.deleteSpace(spaceId)
                                state.refresh()
                            }
                        },
                        onSelectMemory = { inspector.inspected = it },
                        onOpenMedia = ::openMedia,
                        onOpenEngine = { showEngineSheet = true },
                        resolveMediaFile = container::mediaFileFor,
                        onScrollProgressChange = { vaultScrollProgress.value = it },
                        scrollToTopSignal = vault.scrollToTopSignal,
                        view = vault.view,
                        onSelectView = vault::selectView,
                        datesPane = { paneModifier ->
                            DatesPane(
                                sections = vault.dates,
                                isSearching = vault.query.isNotBlank(),
                                listState = vault.datesListState,
                                onSelectMemory = { inspector.inspected = it },
                                modifier = paneModifier,
                                focusDay = vault.datesFocusDay,
                                onFocusConsumed = { vault.datesFocusDay = null },
                                scrollToTodaySignal = vault.datesTodaySignal
                            )
                        },
                        mapPane = { paneModifier ->
                            val offline by container.offlineAreas.state.collectAsStateWithLifecycle()
                            val paletteColors = LocalKistColors.current
                            VaultMapPane(
                                data = vault.mapData,
                                knownPlaces = state.knownPlaces,
                                base = MapBase(
                                    useTiles = mapSettings.onlineTiles || mapSettings.hasSavedAreas,
                                    online = mapSettings.onlineTiles
                                ),
                                fitKey = "$vault.query|$vault.spaceId|$vault.filter|$vault.searchMode|$vault.knownPlaceId",
                                onOpenMemory = { inspector.inspected = it },
                                onOpenMedia = ::openMedia,
                                onShowList = { vault.view = VaultView.LIST },
                                resolveMediaFile = container::mediaFileFor,
                                modifier = paneModifier,
                                controller = vault.mapController,
                                focusMemoryId = vault.mapFocusId,
                                onFocusConsumed = { vault.mapFocusId = null },
                                userLocation = vault.userLocation,
                                canSaveArea = mapSettings.onlineTiles,
                                saveProgress = offline.progress,
                                onSaveArea = {
                                    val bounds = vault.mapController.visibleBounds()
                                    val saved = bounds != null && container.offlineAreas.save(
                                        bounds,
                                        KistMapStyle.json(KistMapStyle.palette(paletteColors), useTiles = true)
                                    )
                                    if (!saved) {
                                        Toast.makeText(context, "Zoom in to save a smaller area", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                        }
                    )

                    KistTab.ASK -> AskScreen(
                        answers = ask.answers,
                        spaces = state.spaces,
                        selectedScopeSpace = ask.scopeSpace,
                        queryText = ask.queryText,
                        isQuerying = ask.isQuerying,
                        pendingAsk = ask.pendingAsk,
                        onQueryTextChange = { ask.queryText = it },
                        onSelectScope = { ask.scopeSpace = it },
                        onNewConversation = ask::newConversation,
                        onSaveAnswer = ask::saveAnswer,
                        onSubmitQuery = ask::submit,
                        onCancelQuery = ask::cancel,
                        onClickCitation = inspector::open,
                        loadSourceRecords = { ids -> container.repository.getRecordsByIds(ids) },
                        resolveMediaFile = container::mediaFileFor,
                        onScrollProgressChange = { askScrollProgress.value = it }
                    )
                }
              }
              if (!keyboardVisible) {
                  Keybed(
                      activeTab = nav.activeTab,
                      onSelect = ::navigateToTab
                  )
              }
              }
              Op1UnibodySideRail(
                  accentColor = nav.activeTab.color(),
                  scrollProgress = {
                      when (nav.activeTab) {
                          KistTab.STREAM -> streamScrollProgress.value
                          KistTab.VAULT -> vaultScrollProgress.value
                          KistTab.ASK -> askScrollProgress.value
                      }
                  },
                  busy = busy
              )
            }
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result.values.any { it }
        container.locationSettings.setRecordCaptureLocation(granted)
        val memoryId = locationPermissionMemoryId
        locationPermissionMemoryId = null
        if (granted && memoryId != null) {
            scope.launch {
                container.recordCaptureLocation(memoryId)
                state.refresh()
            }
        }
    }
    locationAskMemoryId?.let { memoryId ->
        CaptureLocationPrompt(
            onAllow = {
                if (container.deviceLocator.hasPermission()) {
                    container.locationSettings.setRecordCaptureLocation(true)
                    locationAskMemoryId = null
                    scope.launch {
                        container.recordCaptureLocation(memoryId)
                        state.refresh()
                    }
                } else {
                    // Android's own prompt answers next; the result above records the choice.
                    locationPermissionMemoryId = memoryId
                    locationAskMemoryId = null
                    locationPermissionLauncher.launch(DeviceLocator.PERMISSIONS)
                }
            },
            onNotNow = {
                container.locationSettings.setRecordCaptureLocation(false)
                locationAskMemoryId = null
            }
        )
    }

    if (showEngineSheet) {
        LocalEngineSheet(
            models = models,
            stats = state.vaultStats,
            installedModelsBytes = installedModelsBytes,
            hasHfToken = hasHfToken,
            isReindexing = state.isReindexing,
            enrichmentQueue = EnrichmentQueueUiState(
                mode = enrichmentMode,
                queueState = heavyQueueState,
                pendingAiCount = state.vaultStats.pendingLlmEnrichmentCount,
                hasInstalledLlm = models.any {
                    it.role == ModelRole.LLM_VISION &&
                        (it.status == ModelStatus.DOWNLOADED || it.status == ModelStatus.ACTIVE)
                },
                isEnrichingNow = isEnrichingNow
            ),
            onSelectEnrichmentMode = { mode -> container.enrichmentQueue.setMode(mode) },
            onEnrichPending = { container.enrichmentQueue.enrichPendingNow() },
            summaryLanguage = summaryLanguage,
            onSelectSummaryLanguage = container.summaryLanguage::set,
            onDownloadModel = { modelId -> container.modelManager.startDownload(modelId) },
            onImportModelFiles = { modelId, uris -> container.modelManager.startSafImport(modelId, uris) },
            onCancelTransfer = { modelId -> container.modelManager.cancelTransfer(modelId) },
            onSelectModel = { modelId ->
                scope.launch {
                    container.modelManager.selectModel(modelId)
                    state.refreshStats()
                }
            },
            onLoadModel = { modelId ->
                scope.launch {
                    container.modelManager.loadModel(modelId)
                    state.refreshStats()
                }
            },
            onUnloadModel = { modelId ->
                scope.launch {
                    container.modelManager.unloadModel(modelId)
                    state.refreshStats()
                }
            },
            onUnloadHeavyModels = { scope.launch { container.modelManager.unloadHeavyModels() } },
            onDeleteModel = { modelId ->
                scope.launch {
                    container.modelManager.deleteModel(modelId)
                    state.refreshStats()
                }
            },
            onSaveHfToken = { token -> container.modelManager.saveHfToken(token) },
            onClearHfToken = { container.modelManager.clearHfToken() },
            onReindexVault = state::startReindex,
            onRetryFailed = state::startRetryFailed,
            vectorUpdateProgress = vectorUpdate,
            onUpdateSearchVectors = container::updateSearchVectors,
            headerStyle = headerStyle,
            onSelectHeaderStyle = { style ->
                headerStyle = style
                uiPrefs.edit().putString(KEY_HEADER_STYLE, style.name).apply()
            },
            themeMode = container.themeMode.collectAsState().value,
            onSelectThemeMode = container::setThemeMode,
            onDismiss = { showEngineSheet = false },
            securitySection = {
                val lockState by container.appLock.state.collectAsState()
                EngineSection(
                    number = "08",
                    title = "SECURITY",
                    led = if (lockState.active) LocalKistColors.current.ledGreen else LocalKistColors.current.muted,
                    value = if (lockState.active) "APP LOCK ON" else "APP LOCK OFF"
                ) {
                    AppLockCard(
                        state = lockState,
                        isDevBuild = BuildConfig.DEBUG,
                        onSetEnabled = container.appLock::setEnabled,
                        onSetTimeout = container.appLock::setTimeout
                    )
                }
            },
            placesSection = {
                PlacesSection(container = container, onPlacesChanged = { scope.launch { state.refresh() } })
            },
            backupSection = {
                val lastBackup by container.backupController.lastBackup.collectAsState()
                EngineSection(
                    number = "10",
                    title = "BACKUP & EXPORT",
                    led = when {
                        backupState is BackupUiState.Working || plainExportState is BackupUiState.Working ->
                            LocalKistColors.current.signal
                        lastBackup != null -> LocalKistColors.current.ledGreen
                        else -> LocalKistColors.current.muted
                    },
                    value = lastBackup?.let { "LAST " + it.atIso.take(10) } ?: "NO BACKUP YET"
                ) {
                    BackupCard(
                        lastBackup = lastBackup,
                        busy = backupState is BackupUiState.Working,
                        onExport = container.backupController::startExport,
                        onRestore = { backupRestoreLauncher.launch(arrayOf("*/*")) }
                    )
                    val lastPlainExport by container.plainExportController.lastExport.collectAsState()
                    PlainExportCard(
                        lastExport = lastPlainExport,
                        busy = plainExportState is BackupUiState.Working || backupState is BackupUiState.Working,
                        onExport = { plainExportLauncher.launch(null) },
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
            },
            remindersSection = { number -> RemindersSection(container = container, number = number) },
            idleUnloadLabel = container.modelIdleSetting.option.collectAsState().value.label,
            modelMemorySection = { number -> ModelMemorySection(container = container, number = number) }
        )
    }

    // Outside the sheet so progress and results stay visible if Local Engine is closed mid-backup.
    BackupDialogs(
        state = backupState,
        onExportPassphrase = { passphrase ->
            container.backupController.setExportPassphrase(passphrase)
            backupExportLauncher.launch(container.backupController.suggestedFileName)
        },
        onRestorePassphrase = container.backupController::unlockRestore,
        onConfirmRestore = container.backupController::confirmRestore,
        onDismiss = container.backupController::dismiss,
        currentAppId = context.packageName
    )
    BackupDialogs(
        state = plainExportState,
        onExportPassphrase = {},
        onRestorePassphrase = { _, _ -> },
        onConfirmRestore = {},
        onDismiss = container.plainExportController::dismiss,
        currentAppId = context.packageName
    )

    val reminderSettings by container.reminderScheduler.settings.state.collectAsStateWithLifecycle()
    inspectedMemory?.let { record ->
        MemoryInspectorSheet(
            record = record,
            spaces = state.spaces,
            mediaFile = container.resolveMediaFile(record.raw.mediaRelPath),
            onAssignSpace = { spaceId -> inspector.assignSpace(record, spaceId) },
            onEditText = { text -> inspector.editText(record, text) },
            duplicates = inspector.duplicates,
            onSetMediaType = { type, keepAsNote -> inspector.setMediaType(record, type, keepAsNote) },
            onOpenMemory = { inspector.inspected = it },
            onReindex = { inspector.reindex(record.raw.id) },
            reindexing = record.raw.id in inspector.aiInFlight,
            dateSuggestions = inspector.dateSuggestions,
            eventSuggestions = remember(record) {
                EventResolver.suggestions(record, EventResolver.resolve(record, KistClock.today())?.start?.date, KistClock.today())
            },
            onSetEvent = { start -> inspector.setEvent(record, start) },
            onResetEvent = { inspector.resetEvent(record) },
            remind = reminderSettings.takeIf { it.enabled }?.let { record.raw.id !in it.muted },
            onSetRemind = { on ->
                container.reminderScheduler.settings.setMuted(record.raw.id, !on)
                if (!on) container.reminderScheduler.dismiss(record.raw.id)
            },
            onSetDate = { date -> inspector.setDate(record, date) },
            onAddToCalendar = { date -> CalendarHandoff.addEvent(context, record, date) },
            onDeleteMemory = { inspector.delete(record) },
            onOpenMedia = { openMedia(record) },
            onDismiss = { inspector.inspected = null },
            mapBase = MapBase(useTiles = mapSettings.onlineTiles || mapSettings.hasSavedAreas, online = mapSettings.onlineTiles),
            knownPlaces = state.knownPlaces,
            onShowOnMap = { shown ->
                // The full map, so the memory is on it whatever the Vault filters were.
                inspector.inspected = null
                vault.showOnMap(shown.raw.id)
                navigateToTab(KistTab.VAULT)
            }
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

private fun headerClockText(): String =
    KistClock.time().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))

