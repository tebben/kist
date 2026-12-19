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
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
import io.github.tebben.kist.core.model.DateSuggestion
import io.github.tebben.kist.core.model.DuplicateMatch
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.ModelRole
import io.github.tebben.kist.core.model.ModelStatus
import io.github.tebben.kist.core.model.SearchMode
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.core.model.StreamPaging
import io.github.tebben.kist.core.model.VaultFilter
import io.github.tebben.kist.core.model.VaultSearchResult
import io.github.tebben.kist.core.model.VaultStats
import io.github.tebben.kist.ui.ask.AnsweredAsk
import java.io.File
import io.github.tebben.kist.ui.ask.AskSession
import io.github.tebben.kist.ui.ask.AskSessionStore
import io.github.tebben.kist.core.engine.AskConversation
import io.github.tebben.kist.ui.ask.AskScreen
import io.github.tebben.kist.ui.ask.PendingAsk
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
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.engine.AgendaSection
import io.github.tebben.kist.core.engine.EventAgenda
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
import io.github.tebben.kist.ui.vault.VaultMapData
import io.github.tebben.kist.ui.vault.VaultMapPane
import io.github.tebben.kist.ui.map.KistMapController
import io.github.tebben.kist.ui.map.KistMapStyle
import io.github.tebben.kist.ui.map.MapBase
import io.github.tebben.kist.widget.QuickCaptureRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

private const val CHANGE_REFRESH_GAP_MS = 300L
private const val VAULT_SEARCH_DEBOUNCE_MS = 180L
internal const val UI_PREFS = "kist_ui"
private const val ASK_SESSION_FILE = "ask_session.json"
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
    val scope = rememberCoroutineScope()
    val dismissKeyboard = rememberKeyboardDismiss()

    var activeTab by remember { mutableStateOf(KistTab.STREAM) }
    var tabHistory by remember { mutableStateOf<List<KistTab>>(emptyList()) }
    var spaces by remember { mutableStateOf<List<Space>>(emptyList()) }
    var streamMemories by remember { mutableStateOf<List<MemoryRecord>>(emptyList()) }
    var vaultResult by remember { mutableStateOf(VaultSearchResult(emptyList())) }
    // Hoisted so the Vault keeps its scroll position across tab switches, the inspector, and refreshes.
    val vaultListState = rememberLazyListState()
    val streamScrollProgress = remember { mutableStateOf(0f) }
    val vaultScrollProgress = remember { mutableStateOf(0f) }
    val askScrollProgress = remember { mutableStateOf(0f) }
    var streamScrollToTopSignal by remember { mutableIntStateOf(0) }
    var vaultScrollToTopSignal by remember { mutableIntStateOf(0) }
    var vaultSearchVersion by remember { mutableIntStateOf(0) }
    var vaultLastSearchKey by rememberSaveable { mutableStateOf<String?>(null) }
    // Stream and Vault window sizes: each grows a page at a time while scrolling (see StreamPaging).
    var streamLimit by remember { mutableIntStateOf(StreamPaging.PAGE_SIZE) }
    var vaultLimit by remember { mutableIntStateOf(StreamPaging.PAGE_SIZE) }
    // The memory the user just saved from the composer; the Stream scrolls to it once, then clears this.
    var streamJumpToId by remember { mutableStateOf<Long?>(null) }
    var vaultStats by remember { mutableStateOf(VaultStats(0, 0L, 1, 256)) }

    // Read only inside the Stream branch below (ReadState), so typing recomposes the Stream screen, not the header.
    val draftTextState = remember { mutableStateOf("") }
    var draftMediaUri by remember { mutableStateOf<Uri?>(null) }

    var vaultSearchQuery by remember { mutableStateOf("") }
    var vaultSelectedSpaceId by remember { mutableStateOf<Long?>(null) }
    var vaultFilter by remember { mutableStateOf<VaultFilter?>(null) }
    var vaultKnownPlaceId by remember { mutableStateOf<Long?>(null) }
    var knownPlaces by remember { mutableStateOf<List<KnownPlace>>(emptyList()) }
    // Memory saved just before the one-time "save where you are?" question; it gets the location if allowed.
    var locationAskMemoryId by remember { mutableStateOf<Long?>(null) }
    var locationPermissionMemoryId by remember { mutableStateOf<Long?>(null) }
    var vaultSearchMode by remember { mutableStateOf(SearchMode.MIX) }
    // Vault LIST / MAP (ADR 0017) / DATES. The map and the dates load every match, not just the list's paged window.
    var vaultView by rememberSaveable { mutableStateOf(VaultView.LIST) }
    val vaultMapView = vaultView == VaultView.MAP
    var vaultDates by remember { mutableStateOf<List<AgendaSection>>(emptyList()) }
    val vaultDatesListState = rememberLazyListState()
    var vaultDatesFocusDay by remember { mutableStateOf<LocalDate?>(null) }
    var vaultDatesTodaySignal by remember { mutableIntStateOf(0) }
    var vaultMapData by remember { mutableStateOf(VaultMapData()) }
    var vaultMapFocusId by remember { mutableStateOf<Long?>(null) }
    var vaultUserLocation by remember {
        mutableStateOf(container.deviceLocator.cachedLocation()?.let { it.latitude to it.longitude })
    }
    val vaultMapController = remember { KistMapController() }
    val mapSettings by container.mapSettings.state.collectAsStateWithLifecycle()
    val uiPrefs = remember { container.appContext.getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE) }
    var headerStyle by remember {
        mutableStateOf(
            runCatching { HeaderStyle.valueOf(uiPrefs.getString(KEY_HEADER_STYLE, null) ?: "") }.getOrDefault(HeaderStyle.STRIP)
        )
    }
    var reindexBannerDismissed by remember { mutableStateOf(uiPrefs.getBoolean(KEY_REINDEX_BANNER_DISMISSED, false)) }
    var inspectedDuplicates by remember { mutableStateOf<List<DuplicateMatch>>(emptyList()) }
    var inspectedDateSuggestions by remember { mutableStateOf<List<DateSuggestion>>(emptyList()) }
    // Memories whose inline AI pass is running right now, for the cards' progress line.
    var aiInFlight by remember { mutableStateOf(setOf<Long>()) }

    var askScopeSpace by remember { mutableStateOf<Space?>(null) }
    var askQueryText by remember { mutableStateOf("") }
    // The one active conversation survives leaving the app and process death, and resets after 30 min idle.
    val askSessionStore = remember { AskSessionStore(File(container.appContext.filesDir, ASK_SESSION_FILE)) }
    var askSession by remember { mutableStateOf(askSessionStore.load().freshIfIdle(KistClock.millis())) }
    val askResults = askSession.answers
    fun updateAskSession(next: AskSession) {
        askSession = next
        askSessionStore.save(next)
    }
    fun expireIdleAsk() {
        val fresh = askSession.freshIfIdle(KistClock.millis())
        if (fresh !== askSession) updateAskSession(fresh)
    }
    var isQuerying by remember { mutableStateOf(false) }
    var isVaultSearching by remember { mutableStateOf(false) }
    var pendingAsk by remember { mutableStateOf<PendingAsk?>(null) }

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
    var isReindexing by remember { mutableStateOf(false) }
    val vectorUpdate by container.vectorUpdate.collectAsState()
    var inspectedMemory by remember { mutableStateOf<MemoryRecord?>(null) }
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

    /** Re-reads the loaded Vault window: browse pages by [vaultLimit]; a query returns its ranked hits. */
    suspend fun loadVault() {
        vaultResult = container.repository.searchVault(
            query = vaultSearchQuery,
            spaceId = vaultSelectedSpaceId,
            filter = vaultFilter,
            limit = vaultLimit,
            mode = vaultSearchMode,
            knownPlaceId = vaultKnownPlaceId
        )
    }

    /** Map data for the Vault MAP view: all matches, plus (while searching) every other memory as context. */
    suspend fun loadVaultMap() {
        val results = container.repository.searchVault(
            query = vaultSearchQuery,
            spaceId = vaultSelectedSpaceId,
            filter = vaultFilter,
            limit = null,
            mode = vaultSearchMode,
            knownPlaceId = vaultKnownPlaceId
        )
        val searching = vaultSearchQuery.isNotBlank()
        val others = if (searching) {
            container.repository.listLocatedMemories(spaceId = vaultSelectedSpaceId, knownPlaceId = vaultKnownPlaceId)
        } else {
            emptyList()
        }
        vaultMapData = VaultMapData(records = results.records, others = others, isSearching = searching)
    }

    /** Events for the Vault DATES view: every match of the current filters and search, as agenda sections. */
    suspend fun loadVaultDates() {
        val results = container.repository.searchVault(
            query = vaultSearchQuery,
            spaceId = vaultSelectedSpaceId,
            filter = vaultFilter,
            limit = null,
            mode = vaultSearchMode,
            knownPlaceId = vaultKnownPlaceId
        )
        val today = KistClock.today()
        vaultDates = withContext(Dispatchers.Default) {
            EventAgenda.sections(EventAgenda.resolveAll(results.records, today), today)
        }
    }

    /** [includeVault] = false skips the Vault list, for the pending poll while it is off screen. */
    suspend fun refreshVaultData(includeVault: Boolean = true) {
        spaces = container.repository.listSpaces()
        // Drop filters/scopes pointing at a deleted Space and pick up renamed/recolored ones.
        if (vaultSelectedSpaceId != null && spaces.none { it.id == vaultSelectedSpaceId }) {
            vaultSelectedSpaceId = null
        }
        askScopeSpace = askScopeSpace?.let { scoped -> spaces.firstOrNull { it.id == scoped.id } }
        knownPlaces = container.repository.listKnownPlaces()
        if (vaultKnownPlaceId != null && knownPlaces.none { it.id == vaultKnownPlaceId }) vaultKnownPlaceId = null
        streamMemories = container.repository.listRecentMemories(streamLimit)
        if (includeVault) {
            loadVault()
            if (vaultMapView) loadVaultMap()
            if (vaultView == VaultView.DATES) loadVaultDates()
        }
        vaultStats = container.repository.getVaultStats()
    }

    /** Heavy pass after a fast pass, flagged on the card while it runs. Returns `true` when AI-enriched now. */
    suspend fun afterFastPassTracked(memoryId: Long): Boolean {
        aiInFlight = aiInFlight + memoryId
        return try {
            container.enrichmentQueue.afterFastPass(memoryId)
        } finally {
            aiInFlight = aiInFlight - memoryId
        }
    }

    fun startReindex() {
        if (isReindexing) return
        isReindexing = true
        scope.launch {
            container.repository.reindexAll()
            refreshVaultData()
            isReindexing = false
        }
    }

    /** Local Engine's retry key: reads every memory with a recorded failure again. */
    fun startRetryFailed() {
        if (isReindexing) return
        isReindexing = true
        scope.launch {
            container.repository.retryFailedMemories()
            refreshVaultData()
            isReindexing = false
        }
    }

    /** The Inspector's RE-INDEX key; the card shows the AI veil while it runs. */
    fun reindexMemory(memoryId: Long) {
        if (memoryId in aiInFlight) return
        aiInFlight = aiInFlight + memoryId
        scope.launch {
            try {
                container.repository.reindexMemory(memoryId)?.let { updated ->
                    if (inspectedMemory?.raw?.id == memoryId) inspectedMemory = updated
                }
                refreshVaultData()
            } finally {
                aiInFlight = aiInFlight - memoryId
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshVaultData()
    }

    LaunchedEffect(models.map { it.status }) {
        vaultStats = container.repository.getVaultStats()
    }

    // Change refreshes skip the Vault list while it is off screen; catch up when it opens. Opening Ask starts
    // loading the models in the background, so the first question does not wait for multi-gigabyte weights.
    LaunchedEffect(activeTab) {
        if (activeTab == KistTab.VAULT) loadVault()
        if (activeTab == KistTab.ASK) container.prewarmAsk()
    }

    LaunchedEffect(streamLimit) {
        if (streamLimit > StreamPaging.PAGE_SIZE) {
            streamMemories = container.repository.listRecentMemories(streamLimit)
        }
    }

    LaunchedEffect(vaultSearchQuery, vaultSelectedSpaceId, vaultFilter, vaultSearchMode, vaultKnownPlaceId) {
        val hasQuery = vaultSearchQuery.isNotBlank()
        if (hasQuery) isVaultSearching = true
        try {
            // Let typing settle before embedding the query; a new keystroke cancels this effect.
            if (hasQuery) delay(VAULT_SEARCH_DEBOUNCE_MS)
            // New search terms start at rank 1 with a fresh window; plain refreshes (polling, edits, resume)
            // keep the scroll position and the pages already loaded.
            val searchKey = "$vaultSearchQuery|$vaultSelectedSpaceId|$vaultFilter|$vaultSearchMode|$vaultKnownPlaceId"
            val isNewSearch = vaultLastSearchKey != null && vaultLastSearchKey != searchKey
            if (isNewSearch) vaultLimit = StreamPaging.PAGE_SIZE
            loadVault()
            if (vaultMapView) loadVaultMap()
            if (vaultView == VaultView.DATES) loadVaultDates()
            if (isNewSearch) vaultSearchVersion++
            vaultLastSearchKey = searchKey
        } finally {
            isVaultSearching = false
        }
    }

    // Runs right after new search results compose so Vault always starts cleanly at rank 1.
    LaunchedEffect(vaultSearchVersion) {
        if (vaultSearchVersion > 0 && !vaultMapView) {
            vaultListState.scrollToItem(0)
        }
    }

    LaunchedEffect(vaultView) {
        if (vaultView == VaultView.DATES) loadVaultDates()
    }

    LaunchedEffect(vaultMapView) {
        if (vaultMapView) {
            loadVaultMap()
            container.deviceLocator.cachedLocation()?.let { vaultUserLocation = it.latitude to it.longitude }
            container.deviceLocator.currentLocation(timeoutMs = 5_000L)?.let {
                vaultUserLocation = it.latitude to it.longitude
            }
        } else {
            vaultMapFocusId = null
        }
    }

    LaunchedEffect(vaultLimit) {
        if (vaultLimit > StreamPaging.PAGE_SIZE) loadVault()
    }

    // Captures from the Share Sheet or the background worker land while Kist is in the background.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (pendingAsk == null) expireIdleAsk()
        scope.launch { refreshVaultData() }
    }

    val hasPendingMemories = streamMemories.any { it.derived.status == EnrichmentStatus.PENDING }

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
                    refreshVaultData(includeVault = activeTab == KistTab.VAULT)
                    delay(CHANGE_REFRESH_GAP_MS)
                }
        }
    }

    LaunchedEffect(inspectedMemory?.raw?.id, inspectedMemory?.derived?.status) {
        val id = inspectedMemory?.raw?.id
        inspectedDuplicates = if (id == null) emptyList() else container.repository.findDuplicates(id)
    }

    // Dates found in the text, file name or file (ADR 0022); OCR may still be running when the Inspector opens.
    LaunchedEffect(inspectedMemory?.raw?.id, inspectedMemory?.derived?.status, inspectedMemory?.raw?.capturedDate) {
        inspectedDateSuggestions = inspectedMemory?.let { container.repository.dateSuggestions(it) } ?: emptyList()
    }

    // Manual or background AI passes finished: pick up new captions, summaries, tags, and Spaces.
    LaunchedEffect(isEnrichingNow, heavyQueueState) {
        if (!isEnrichingNow && heavyQueueState != HeavyQueueState.RUNNING) refreshVaultData()
    }

    // Widget shortcut: surface the Stream composer; StreamScreen focuses it or opens the camera.
    LaunchedEffect(quickCapture?.id) {
        if (quickCapture != null) {
            tabHistory = emptyList()
            activeTab = KistTab.STREAM
            showEngineSheet = false
            inspectedMemory = null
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
            inspectedMemory = record
        }
    }

    val composerTouchZone = remember { ComposerTouchZone() }
    fun navigateToTab(tab: KistTab) {
        if (tab == activeTab) {
            when (tab) {
                KistTab.STREAM -> streamScrollToTopSignal++
                KistTab.VAULT -> when (vaultView) {
                    VaultView.LIST -> vaultScrollToTopSignal++
                    VaultView.DATES -> vaultDatesTodaySignal++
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
        tabHistory = if (tab == KistTab.STREAM) {
            emptyList()
        } else {
            (tabHistory.filterNot { it == tab || it == activeTab } + activeTab)
        }
        activeTab = tab
    }
    /** Vault DATES view at today, or at [day] (a Stream slot's calendar tile), with the current filters cleared. */
    fun openDates(day: LocalDate?) {
        vaultSearchQuery = ""
        vaultFilter = null
        vaultSelectedSpaceId = null
        vaultKnownPlaceId = null
        vaultView = VaultView.DATES
        vaultDatesFocusDay = day ?: KistClock.today()
        navigateToTab(KistTab.VAULT)
    }
    BackHandler(enabled = activeTab != KistTab.STREAM) {
        if (composerTouchZone.isFocused) {
            composerTouchZone.isFocused = false
            dismissKeyboard()
        }
        if (activeTab == KistTab.VAULT && vaultView != VaultView.LIST) {
            vaultView = VaultView.LIST
        } else {
            val prev = tabHistory.lastOrNull() ?: KistTab.STREAM
            tabHistory = if (tabHistory.isNotEmpty()) tabHistory.dropLast(1) else emptyList()
            activeTab = prev
        }
    }
    CompositionLocalProvider(
        LocalAiPassState provides AiPassState(
            memoryIds = aiInFlight,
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
                isQuerying -> "RECALL"
                isVaultSearching && activeTab == KistTab.VAULT -> "SEARCH"
                hasPendingMemories -> "READING"
                aiInFlight.isNotEmpty() || isEnrichingNow || heavyQueueState == HeavyQueueState.RUNNING -> "AI PASS"
                isReindexing -> "RE-INDEX"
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
                val ticker = when (activeTab) {
                    // Kept per list: this scope recomposes on every keystroke in the composer.
                    KistTab.STREAM -> remember(streamMemories) { streamTicker(streamMemories) }
                    KistTab.VAULT -> when {
                        vaultSearchQuery.isNotBlank() -> TickerLine(
                            "FIND",
                            "${vaultResult.records.size} hits for \u201c${vaultSearchQuery.trim()}\u201d · ${vaultSearchMode.label}"
                        )
                        else -> TickerLine(
                            "VAULT",
                            "%03d memories · %d %s".format(vaultStats.memoryCount, spaces.size, if (spaces.size == 1) "space" else "spaces")
                        )
                    }
                    KistTab.ASK -> askResults.lastOrNull()?.let { last ->
                        TickerLine(
                            "Q%02d".format(askResults.size),
                            last.result.question + (last.result.citations.firstOrNull()?.let { " → ${it.memoryCode}" } ?: "")
                        )
                    } ?: TickerLine("ASK", "Scope ${askScopeSpace?.name ?: "all spaces"} · answers cite sources")
                }
                val aiInstalled = models.any {
                    it.role == ModelRole.LLM_VISION && (it.status == ModelStatus.ACTIVE || it.status == ModelStatus.DOWNLOADED)
                }
                val ocrInstalled = models.any {
                    it.role == ModelRole.OCR && (it.status == ModelStatus.ACTIVE || it.status == ModelStatus.DOWNLOADED)
                }
                val aiWorking = isQuerying || aiInFlight.isNotEmpty() || isEnrichingNow ||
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
                val searching = activeTab == KistTab.VAULT && vaultSearchQuery.isNotBlank()
                Op1UnibodyHeader(
                    modeIndex = activeTab.ordinal,
                    modeColor = activeTab.color(),
                    counterLabel = when {
                        searching -> "HITS"
                        activeTab == KistTab.ASK -> "ASKED"
                        else -> "MEM"
                    },
                    counter = when {
                        searching -> vaultResult.records.size
                        activeTab == KistTab.ASK -> askResults.size
                        else -> vaultStats.memoryCount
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
                    onTickerClick = if (activeTab == KistTab.STREAM && ticker.key == "NEXT") {
                        { openDates(null) }
                    } else {
                        null
                    },
                    scrollProgress = { if (activeTab == KistTab.STREAM) streamScrollProgress.value else 0f }
                )
              Box(Modifier.weight(1f)) {
                when (activeTab) {
                    KistTab.STREAM -> ReadState(draftTextState) { draftText ->
                      StreamScreen(
                        memories = streamMemories,
                        loadedLimit = streamLimit,
                        onLoadMore = { streamLimit = StreamPaging.nextLimit(streamLimit) },
                        jumpToMemoryId = streamJumpToId,
                        onJumpHandled = { streamJumpToId = null },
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
                                    streamLimit = StreamPaging.limitToInclude(position, streamLimit)
                                }
                                refreshVaultData()
                                streamJumpToId = inserted.raw.id
                                // Notes and camera shots get the phone's location (opt-in); imported images keep
                                // their own GPS tags. The fix may take seconds, so it runs beside enrichment.
                                if (uriSnapshot == null || isInAppCameraUri(uriSnapshot)) {
                                    if (!container.locationSettings.current.askedAboutCaptureLocation) {
                                        locationAskMemoryId = inserted.raw.id
                                    } else {
                                        scope.launch {
                                            container.recordCaptureLocation(inserted.raw.id)
                                            refreshVaultData()
                                        }
                                    }
                                } else if (inserted.location != null) {
                                    container.afterLocated(listOf(inserted.raw.id))
                                }
                                container.repository.enrichMemory(inserted.raw.id)
                                refreshVaultData()
                                // Inline Gemma pass, or deferred to charging + idle per Local Engine setting.
                                if (afterFastPassTracked(inserted.raw.id)) {
                                    refreshVaultData()
                                }
                            }
                        },
                        onSelectMemory = { inspectedMemory = it },
                        onOpenMedia = ::openMedia,
                        onOpenEngine = { showEngineSheet = true },
                        resolveMediaFile = container::mediaFileFor,
                        quickCapture = quickCapture,
                        onConsumeQuickCapture = onConsumeQuickCapture,
                        memoryCount = vaultStats.memoryCount,
                        onScrollProgressChange = { streamScrollProgress.value = it },
                        scrollToTopSignal = streamScrollToTopSignal,
                        reindexCount = if (reindexBannerDismissed) 0 else vaultStats.undetectedMediaCount,
                        isReindexing = isReindexing && !reindexBannerDismissed,
                        onReindex = ::startReindex,
                        onDismissReindex = {
                            reindexBannerDismissed = true
                            uiPrefs.edit().putBoolean(KEY_REINDEX_BANNER_DISMISSED, true).apply()
                        }
                    )
                    }

                    KistTab.VAULT -> VaultScreen(
                        memories = vaultResult.records,
                        searchRanks = if (vaultResult.rankedByRelevance) vaultResult.ranks else emptyMap(),
                        listState = vaultListState,
                        loadedLimit = vaultLimit,
                        onLoadMore = { vaultLimit = StreamPaging.nextLimit(vaultLimit) },
                        totalMemoryCount = vaultStats.memoryCount,
                        spaces = spaces,
                        searchQuery = vaultSearchQuery,
                        selectedSpaceId = vaultSelectedSpaceId,
                        enginePillLabel = enginePillLabel,
                        isEngineDownloading = isEngineDownloading,
                        hasActiveEngine = hasActiveEngine,
                        onSearchQueryChange = { vaultSearchQuery = it },
                        onSelectSpace = { vaultSelectedSpaceId = it },
                        selectedFilter = vaultFilter,
                        knownPlaces = knownPlaces,
                        selectedKnownPlaceId = vaultKnownPlaceId,
                        onSelectKnownPlace = { vaultKnownPlaceId = it },
                        searchMode = vaultSearchMode,
                        onSearchModeChange = { vaultSearchMode = it },
                        isSearchInProgress = isVaultSearching,
                        onSelectFilter = { vaultFilter = it },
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
                        onOpenMedia = ::openMedia,
                        onOpenEngine = { showEngineSheet = true },
                        resolveMediaFile = container::mediaFileFor,
                        onScrollProgressChange = { vaultScrollProgress.value = it },
                        scrollToTopSignal = vaultScrollToTopSignal,
                        view = vaultView,
                        onSelectView = { picked ->
                            if (picked != VaultView.MAP) vaultMapFocusId = null
                            vaultView = picked
                        },
                        datesPane = { paneModifier ->
                            DatesPane(
                                sections = vaultDates,
                                isSearching = vaultSearchQuery.isNotBlank(),
                                listState = vaultDatesListState,
                                onSelectMemory = { inspectedMemory = it },
                                modifier = paneModifier,
                                focusDay = vaultDatesFocusDay,
                                onFocusConsumed = { vaultDatesFocusDay = null },
                                scrollToTodaySignal = vaultDatesTodaySignal
                            )
                        },
                        mapPane = { paneModifier ->
                            val offline by container.offlineAreas.state.collectAsStateWithLifecycle()
                            val paletteColors = LocalKistColors.current
                            VaultMapPane(
                                data = vaultMapData,
                                knownPlaces = knownPlaces,
                                base = MapBase(
                                    useTiles = mapSettings.onlineTiles || mapSettings.hasSavedAreas,
                                    online = mapSettings.onlineTiles
                                ),
                                fitKey = "$vaultSearchQuery|$vaultSelectedSpaceId|$vaultFilter|$vaultSearchMode|$vaultKnownPlaceId",
                                onOpenMemory = { inspectedMemory = it },
                                onOpenMedia = ::openMedia,
                                onShowList = { vaultView = VaultView.LIST },
                                resolveMediaFile = container::mediaFileFor,
                                modifier = paneModifier,
                                controller = vaultMapController,
                                focusMemoryId = vaultMapFocusId,
                                onFocusConsumed = { vaultMapFocusId = null },
                                userLocation = vaultUserLocation,
                                canSaveArea = mapSettings.onlineTiles,
                                saveProgress = offline.progress,
                                onSaveArea = {
                                    val bounds = vaultMapController.visibleBounds()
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
                        answers = askResults,
                        spaces = spaces,
                        selectedScopeSpace = askScopeSpace,
                        queryText = askQueryText,
                        isQuerying = isQuerying,
                        pendingAsk = pendingAsk,
                        onQueryTextChange = { askQueryText = it },
                        onSelectScope = { askScopeSpace = it },
                        onNewConversation = {
                                if (!isQuerying) updateAskSession(AskSession())
                        },
                        onSaveAnswer = { index ->
                            val target = askResults.getOrNull(index)
                            if (target != null && target.savedAs == null) {
                                scope.launch {
                                    val text = AskConversation.answerMemoryText(
                                        target.result.question,
                                        target.result.answer,
                                        target.result.citations.map { it.memoryCode to it.title }
                                    )
                                    val saved = container.repository.captureQuickMemory(rawText = text, spaceHintId = askScopeSpace?.id)
                                    if (saved != null) {
                                        val current = askSession
                                        updateAskSession(
                                            current.copy(
                                                answers = current.answers.mapIndexed { i, a ->
                                                    if (i == index && a.result == target.result) a.copy(savedAs = saved.raw.code) else a
                                                }
                                            )
                                        )
                                        refreshVaultData()
                                    }
                                }
                            }
                        },
                        onSubmitQuery = { question ->
                            val trimmed = question.trim()
                            if (trimmed.isNotEmpty() && !isQuerying) {
                                expireIdleAsk()
                                askQueryText = ""
                                isQuerying = true
                                pendingAsk = PendingAsk.start(trimmed)
                                val history = askSession.answers.map { it.toTurn() }
                                scope.launch {
                                    try {
                                        val res = container.recallPipeline.ask(
                                            question = trimmed,
                                            today = KistClock.today(),
                                            now = KistClock.time(),
                                            spaceId = askScopeSpace?.id,
                                            history = history,
                                            onProgress = { stage -> pendingAsk = pendingAsk?.advance(stage) },
                                            onPartialAnswer = { text -> pendingAsk = pendingAsk?.copy(partialAnswer = text) }
                                        )
                                        val answered = pendingAsk?.complete(res) ?: AnsweredAsk(res)
                                        updateAskSession(AskSession(askSession.answers + answered, KistClock.millis()))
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
                        loadSourceRecords = { ids -> container.repository.getRecordsByIds(ids) },
                        resolveMediaFile = container::mediaFileFor,
                        onScrollProgressChange = { askScrollProgress.value = it }
                    )
                }
              }
              if (!keyboardVisible) {
                  Keybed(
                      activeTab = activeTab,
                      onSelect = ::navigateToTab
                  )
              }
              }
              Op1UnibodySideRail(
                  accentColor = activeTab.color(),
                  scrollProgress = {
                      when (activeTab) {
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
                refreshVaultData()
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
                        refreshVaultData()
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
            summaryLanguage = summaryLanguage,
            onSelectSummaryLanguage = container.summaryLanguage::set,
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
            onReindexVault = ::startReindex,
            onRetryFailed = ::startRetryFailed,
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
                PlacesSection(container = container, onPlacesChanged = { scope.launch { refreshVaultData() } })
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
                    if (afterFastPassTracked(memoryId)) {
                        val enriched = container.repository.getRecordsByIds(listOf(memoryId)).firstOrNull()
                        if (enriched != null && inspectedMemory?.raw?.id == memoryId) inspectedMemory = enriched
                        refreshVaultData()
                    }
                }
            },
            duplicates = inspectedDuplicates,
            onSetMediaType = { type, keepAsNote ->
                scope.launch {
                    val memoryId = record.raw.id
                    container.repository.setUserMediaType(memoryId, type, keepAsNote)?.let { updated ->
                        if (inspectedMemory?.raw?.id == memoryId) inspectedMemory = updated
                    }
                    refreshVaultData()
                    // The caption prompt depends on the type, so re-run the AI pass too.
                    if (afterFastPassTracked(memoryId)) {
                        val enriched = container.repository.getRecordsByIds(listOf(memoryId)).firstOrNull()
                        if (enriched != null && inspectedMemory?.raw?.id == memoryId) inspectedMemory = enriched
                        refreshVaultData()
                    }
                }
            },
            onOpenMemory = { inspectedMemory = it },
            onReindex = { reindexMemory(record.raw.id) },
            reindexing = record.raw.id in aiInFlight,
            dateSuggestions = inspectedDateSuggestions,
            eventSuggestions = remember(record) {
                EventResolver.suggestions(record, EventResolver.resolve(record, KistClock.today())?.start?.date, KistClock.today())
            },
            onSetEvent = { start ->
                scope.launch {
                    val memoryId = record.raw.id
                    container.repository.setUserEvent(memoryId, start)?.let { updated ->
                        if (inspectedMemory?.raw?.id == memoryId) inspectedMemory = updated
                    }
                    refreshVaultData()
                }
            },
            onResetEvent = {
                scope.launch {
                    val memoryId = record.raw.id
                    container.repository.resetUserEvent(memoryId)?.let { updated ->
                        if (inspectedMemory?.raw?.id == memoryId) inspectedMemory = updated
                    }
                    refreshVaultData()
                }
            },
            remind = reminderSettings.takeIf { it.enabled }?.let { record.raw.id !in it.muted },
            onSetRemind = { on ->
                container.reminderScheduler.settings.setMuted(record.raw.id, !on)
                if (!on) container.reminderScheduler.dismiss(record.raw.id)
            },
            onSetDate = { date ->
                scope.launch {
                    val memoryId = record.raw.id
                    container.repository.setUserDate(memoryId, date)?.let { updated ->
                        if (inspectedMemory?.raw?.id == memoryId) inspectedMemory = updated
                    }
                    refreshVaultData()
                }
            },
            onAddToCalendar = { date -> CalendarHandoff.addEvent(context, record, date) },
            onDeleteMemory = {
                inspectedMemory = null
                scope.launch {
                    container.repository.deleteMemory(record.raw.id)
                    refreshVaultData()
                }
            },
            onOpenMedia = { openMedia(record) },
            onDismiss = { inspectedMemory = null },
            mapBase = MapBase(useTiles = mapSettings.onlineTiles || mapSettings.hasSavedAreas, online = mapSettings.onlineTiles),
            knownPlaces = knownPlaces,
            onShowOnMap = { shown ->
                // The full map, so the memory is on it whatever the Vault filters were.
                inspectedMemory = null
                vaultSearchQuery = ""
                vaultFilter = null
                vaultSelectedSpaceId = null
                vaultKnownPlaceId = null
                vaultMapFocusId = shown.raw.id
                vaultView = VaultView.MAP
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

