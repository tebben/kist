package io.github.tebben.kist.ui.index

import android.content.Context
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.LocalIndication
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.tebben.kist.KistContainer
import io.github.tebben.kist.core.engine.EventResolver
import io.github.tebben.kist.core.engine.HeavyQueueState
import io.github.tebben.kist.core.model.EnrichmentStage
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.MemoryFile
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.ModelStatus
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.core.model.StreamPaging
import io.github.tebben.kist.core.model.VaultFilter
import io.github.tebben.kist.location.DeviceLocator
import io.github.tebben.kist.ui.CalendarHandoff
import io.github.tebben.kist.UI_PREFS
import io.github.tebben.kist.ui.VaultFileOpener
import io.github.tebben.kist.ui.components.ComposerTouchZone
import io.github.tebben.kist.ui.components.FullScreenMediaViewer
import io.github.tebben.kist.ui.components.ViewerCaption
import io.github.tebben.kist.ui.components.ViewerPhoto
import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.ui.components.LocalComposerTouchZone
import io.github.tebben.kist.ui.components.dismissFocusOnTapOutside
import io.github.tebben.kist.ui.components.reelBucketFor
import io.github.tebben.kist.ui.components.rememberKeyboardDismiss
import io.github.tebben.kist.ui.engine.SettingsHost
import io.github.tebben.kist.ui.map.KistMapStyle
import io.github.tebben.kist.ui.map.MapBase
import io.github.tebben.kist.ui.rememberKistAppState
import io.github.tebben.kist.ui.theme.LocalMapColors
import io.github.tebben.kist.ui.vault.VaultMapPane
import io.github.tebben.kist.ui.vault.VaultView
import io.github.tebben.kist.widget.QuickCaptureMode
import io.github.tebben.kist.widget.QuickCaptureRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.util.Locale

private const val CHANGE_REFRESH_GAP_MS = 300L
private const val KEY_RECENT_SEARCHES = "index_recent_searches"
private const val MAX_RECENT = 5

private enum class IxPage { LIST, CALENDAR, MAP }

/**
 * The Index interface: four pages, one bar. Save and Find are two sides of one list, Calendar and Map stand beside
 * them under the same bar; Spaces, types and Settings are on the Find page. State lives in the plain
 * holders of [rememberKistAppState].
 */
@Composable
fun IndexApp(
    container: KistContainer,
    darkTheme: Boolean,
    quickCapture: QuickCaptureRequest? = null,
    onConsumeQuickCapture: () -> Unit = {},
    openMemoryId: Long? = null,
    onConsumeOpenMemory: () -> Unit = {}
) {
    val colors = if (darkTheme) IndexDark else IndexLight
    CompositionLocalProvider(LocalIndexColors provides colors) {
        IndexAppContent(container, quickCapture, onConsumeQuickCapture, openMemoryId, onConsumeOpenMemory)
    }
}

@Composable
private fun IndexAppContent(
    container: KistContainer,
    quickCapture: QuickCaptureRequest?,
    onConsumeQuickCapture: () -> Unit,
    openMemoryId: Long?,
    onConsumeOpenMemory: () -> Unit
) {
    val c = LocalIndexColors.current
    val context = LocalContext.current
    val dismissKeyboard = rememberKeyboardDismiss()
    val state = rememberKistAppState(container)
    val scope = state.scope
    val vault = state.vault
    val ask = state.ask
    val inspector = state.inspector
    val uiPrefs = remember { container.appContext.getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE) }

    var page by rememberSaveable { mutableStateOf(IxPage.LIST) }
    var mode by rememberSaveable { mutableStateOf(BarMode.SAVE) }
    var draftText by rememberSaveable { mutableStateOf("") }
    var draftMedia by rememberSaveable(stateSaver = UriListSaver) { mutableStateOf(emptyList<Uri>()) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showUnplaced by remember { mutableStateOf(false) }
    var viewerMemory by remember { mutableStateOf<MemoryRecord?>(null) }
    // The photo open in the viewer, and the one the memory page shows after it closes.
    var viewerPhoto by remember { mutableIntStateOf(0) }
    // The photo a search hit was about, which its page opens on.
    var photoToOpen by remember { mutableIntStateOf(0) }
    var spaceEditor by remember { mutableStateOf<SpaceEdit?>(null) }
    var locationAskMemoryId by remember { mutableStateOf<Long?>(null) }
    var locationPermissionMemoryId by remember { mutableStateOf<Long?>(null) }

    // The map's phone position. Read fresh on every open: the one from an earlier open (or app start) can be hours
    // and kilometres old. Showing it needs only the Android permission; whether captures keep a location is a
    // separate choice (Settings, Places) that the map never changes.
    fun refreshPhoneLocation() {
        vault.userLocation = container.deviceLocator.cachedLocation()?.let { it.latitude to it.longitude }
    }
    suspend fun findPhone() {
        refreshPhoneLocation()
        container.deviceLocator.currentLocation(timeoutMs = 5_000L)?.let { vault.userLocation = it.latitude to it.longitude }
    }
    val mapPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) scope.launch { findPhone() }
    }
    var recent by remember { mutableStateOf(uiPrefs.getString(KEY_RECENT_SEARCHES, null)?.lines()?.filter { it.isNotBlank() } ?: emptyList()) }
    var barFocused by remember { mutableStateOf(false) }
    val barFocus = remember { FocusRequester() }
    val composerTouchZone = remember { ComposerTouchZone() }
    val listState = rememberLazyListState()
    val resultsState = rememberLazyListState()

    val models by container.modelManager.models.collectAsStateWithLifecycle()
    val mapSettings by container.mapSettings.state.collectAsStateWithLifecycle()
    val isEnrichingNow by container.enrichmentQueue.isEnrichingNow.collectAsStateWithLifecycle()
    val heavyQueueState by container.enrichmentQueue.heavyQueueState.collectAsStateWithLifecycle(initialValue = HeavyQueueState.IDLE)
    val inProgress by container.repository.inProgress.collectAsStateWithLifecycle()
    val reminderSettings by container.reminderScheduler.settings.state.collectAsStateWithLifecycle()

    fun rememberSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return
        recent = (listOf(trimmed) + recent.filterNot { it.equals(trimmed, ignoreCase = true) }).take(MAX_RECENT)
        uiPrefs.edit().putString(KEY_RECENT_SEARCHES, recent.joinToString("\n")).apply()
    }

    fun openMedia(record: MemoryRecord, file: MemoryFile) {
        if (file.isImage) {
            viewerPhoto = photosOf(record, container::resolveMediaFile).indexOfFirst { it.first.id == file.id }.coerceAtLeast(0)
            viewerMemory = record
        } else {
            container.resolveMediaFile(file.relPath)?.let { VaultFileOpener.open(context, it) }
        }
    }

    /** [found]: opened from the search results, so on the photo that matched. */
    fun openMemory(record: MemoryRecord, found: Boolean = false) {
        if (vault.query.isNotBlank()) rememberSearch(vault.query)
        dismissKeyboard()
        val matched = vault.result.ranks[record.raw.id]?.fileId.takeIf { found }
        photoToOpen = photosOf(record, container::resolveMediaFile).indexOfFirst { it.first.id == matched }.coerceAtLeast(0)
        viewerPhoto = photoToOpen
        inspector.inspected = record
    }

    // ---- data ----
    LaunchedEffect(Unit) { state.refresh() }
    LaunchedEffect(models.map { it.status }) { state.refreshStats() }
    LaunchedEffect(state.streamLimit) { if (state.streamLimit > StreamPaging.PAGE_SIZE) state.loadStreamWindow() }
    LaunchedEffect(vault.query, vault.spaceId, vault.filter, vault.searchMode, vault.knownPlaceId) { vault.search() }
    LaunchedEffect(vault.searchVersion) { if (vault.searchVersion > 0) resultsState.scrollToItem(0) }
    LaunchedEffect(vault.limit) { if (vault.limit > StreamPaging.PAGE_SIZE) vault.load() }
    LaunchedEffect(page) {
        vault.selectView(
            when (page) {
                IxPage.MAP -> VaultView.MAP
                IxPage.CALENDAR -> VaultView.DATES
                else -> VaultView.LIST
            }
        )
    }
    LaunchedEffect(vault.view) { if (vault.view == VaultView.DATES) vault.loadDates() }
    LaunchedEffect(vault.isMapView, vault.mapFollowsSearch) { if (vault.isMapView) vault.loadMap() }
    LaunchedEffect(vault.isMapView) {
        if (vault.isMapView) {
            findPhone()
        } else {
            vault.mapFocusId = null
        }
    }
    LaunchedEffect(mode) { if (mode == BarMode.FIND) container.prewarmAsk() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        ask.onResume()
        scope.launch { state.refresh() }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            container.repository.changes.drop(1).conflate().collect {
                state.refresh()
                delay(CHANGE_REFRESH_GAP_MS)
            }
        }
    }
    val inspected = inspector.inspected
    LaunchedEffect(inspected?.raw?.id) { inspector.loadLinks() }
    LaunchedEffect(inspected?.raw?.id) {
        if (inspected != null) viewerPhoto = photoToOpen
        photoToOpen = 0
    }
    LaunchedEffect(inspected?.raw?.id) { inspector.loadSuggestions() }
    LaunchedEffect(inspected?.raw?.id, inspected?.derived?.status) { inspector.loadDuplicates() }
    LaunchedEffect(inspected?.raw?.id, inspected?.derived?.status, inspected?.raw?.capturedDate) { inspector.loadDateSuggestions() }
    LaunchedEffect(isEnrichingNow, heavyQueueState) {
        if (!isEnrichingNow && heavyQueueState != HeavyQueueState.RUNNING) state.refresh()
    }
    LaunchedEffect(openMemoryId) {
        val id = openMemoryId ?: return@LaunchedEffect
        val record = container.repository.getRecordsByIds(listOf(id)).firstOrNull()
        onConsumeOpenMemory()
        if (record != null) {
            showSettings = false
            viewerMemory = null
            inspector.inspected = record
        }
    }

    // ---- capture ----
    val picker = rememberAttachmentPicker { picked ->
        val (kept, left) = withinLimit(draftMedia, picked)
        draftMedia = kept
        overLimitWords(left)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    }

    LaunchedEffect(quickCapture?.id) {
        val request = quickCapture ?: return@LaunchedEffect
        onConsumeQuickCapture()
        page = IxPage.LIST
        mode = BarMode.SAVE
        showSettings = false
        inspector.inspected = null
        viewerMemory = null
        when (request.mode) {
            QuickCaptureMode.NOTE -> runCatching { barFocus.requestFocus() }
            QuickCaptureMode.CAMERA -> picker.camera()
            QuickCaptureMode.GALLERY -> picker.photos()
        }
    }

    fun submitCapture() {
        val textSnapshot = draftText
        val mediaSnapshot = draftMedia
        if (textSnapshot.isBlank() && mediaSnapshot.isEmpty()) return
        draftText = ""
        draftMedia = emptyList()
        dismissKeyboard()
        scope.launch {
            val result = try {
                container.repository.captureMemory(rawText = textSnapshot, mediaUris = mediaSnapshot, scheduleAsyncEnrichment = true)
            } catch (e: SQLiteException) {
                Log.w("IndexApp", "Capture failed", e)
                null
            }
            val inserted = result?.record
            if (inserted == null) {
                // Back in the bar as it was, in front of anything typed since.
                draftText = listOf(textSnapshot, draftText).filter { it.isNotBlank() }.joinToString("\n")
                draftMedia = withinLimit(mediaSnapshot, draftMedia).first
                val reason = when {
                    result == null || mediaSnapshot.isEmpty() -> "Could not save. Is the phone's storage full?"
                    mediaSnapshot.size == 1 -> "Kist could not read this attachment. Nothing was saved."
                    else -> "Kist could not read these attachments. Nothing was saved."
                }
                Toast.makeText(context, reason, Toast.LENGTH_LONG).show()
                return@launch
            }
            missedWords(result.missedFiles)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
            container.repository.streamPositionOf(inserted.raw.id)?.let { position ->
                state.streamLimit = StreamPaging.limitToInclude(position, state.streamLimit)
            }
            state.refresh()
            vault.spaceId = null
            vault.filter = null
            listState.scrollToItem(0)
            if (mediaSnapshot.isEmpty() || (inserted.location == null && mediaSnapshot.any(::isInAppCameraUri))) {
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
            if (inspector.afterFastPassTracked(inserted.raw.id)) state.refresh()
        }
    }

    // ---- what the list shows ----
    val conversation = ask.answers.isNotEmpty() || ask.pendingAsk != null
    val finding = mode == BarMode.FIND
    val narrowed = vault.spaceId != null || vault.filter != null || vault.knownPlaceId != null
    val searching = finding && vault.query.isNotBlank()

    fun narrowedLabel() = narrowLabel(state.spaces.firstOrNull { it.id == vault.spaceId }?.name, vault.filter, state.knownPlaces.firstOrNull { it.id == vault.knownPlaceId }?.name)

    fun selectMode(next: BarMode) {
        // Coming back from Calendar or Map, a page is as you left it; only a second tap on it acts on it.
        val returning = page != IxPage.LIST
        page = IxPage.LIST
        if (next == mode && returning) return
        if (next == mode) {
            if (next == BarMode.SAVE) scope.launch { listState.animateScrollToItem(0) }
            runCatching { barFocus.requestFocus() }
            return
        }
        dismissKeyboard()
        if (next == BarMode.SAVE) {
            // Save is the stream as it was written; narrowing belongs to Find and is left behind with it.
            vault.query = ""
            vault.spaceId = null
            vault.filter = null
            vault.knownPlaceId = null
        }
        mode = next
    }

    fun selectPage(next: BarPage) {
        when (next) {
            BarPage.SAVE -> selectMode(BarMode.SAVE)
            BarPage.FIND -> selectMode(BarMode.FIND)
            BarPage.CALENDAR -> {
                dismissKeyboard()
                // A second tap glides back to today, as a second tap on Save goes back to the top.
                if (page == IxPage.CALENDAR) vault.datesTodaySignal++ else vault.showDates(KistClock.today())
                page = IxPage.CALENDAR
            }
            BarPage.MAP -> {
                dismissKeyboard()
                if (page != IxPage.MAP) {
                    refreshPhoneLocation()
                    vault.mapFollowsSearch = true
                }
                page = IxPage.MAP
            }
        }
    }

    fun askNow(question: String) {
        val trimmed = question.trim()
        // One question at a time: while Kist answers, the next one stays in the field.
        if (trimmed.isEmpty() || ask.isQuerying) return
        rememberSearch(trimmed)
        dismissKeyboard()
        vault.query = ""
        ask.queryText = ""
        ask.submit(trimmed)
    }

    // Work started anywhere counts (Share Sheet, background workers, edits), not only what this screen started.
    val readingCount = (state.streamMemories.filter { it.derived.status == EnrichmentStatus.PENDING }.map { it.raw.id } +
        inProgress.filterValues { it == EnrichmentStage.INDEX }.keys).toSet().size
    val summarising = inProgress.containsValue(EnrichmentStage.AI) || inspector.aiInFlight.isNotEmpty() ||
        isEnrichingNow || heavyQueueState == HeavyQueueState.RUNNING
    val status = when {
        ask.isQuerying -> "Answering"
        state.isReindexing -> "Re-indexing"
        readingCount == 1 -> "Reading 1 item"
        readingCount > 1 -> "Reading $readingCount items"
        summarising -> "Summarising"
        models.any { it.status == ModelStatus.DOWNLOADING } -> "Downloading model"
        else -> null
    }

    val barPage = when (page) {
        IxPage.CALENDAR -> BarPage.CALENDAR
        IxPage.MAP -> BarPage.MAP
        IxPage.LIST -> if (finding) BarPage.FIND else BarPage.SAVE
    }

    BackHandler(enabled = inspected != null || page != IxPage.LIST || finding || narrowed) {
        when {
            inspected != null -> inspector.back()
            page != IxPage.LIST -> page = IxPage.LIST
            finding && vault.query.isNotBlank() -> vault.query = ""
            narrowed -> {
                vault.spaceId = null
                vault.filter = null
                vault.knownPlaceId = null
            }
            else -> selectMode(BarMode.SAVE)
        }
    }

    val density = LocalDensity.current
    val keyboardVisible = WindowInsets.ime.getBottom(density) > WindowInsets.navigationBars.getBottom(density)

    CompositionLocalProvider(
        LocalComposerTouchZone provides composerTouchZone,
        LocalMemoryWork provides inProgress,
        LocalIndication provides remember(c) { IxIndication(c.ink.copy(alpha = 0.10f)) }
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(c.bg)
                .dismissFocusOnTapOutside(composerTouchZone, dismissKeyboard)
                .statusBarsPadding()
                .then(if (keyboardVisible) Modifier.imePadding() else Modifier.navigationBarsPadding())
        ) {
            Column(Modifier.fillMaxSize()) {
            // The pages stand side by side under one bar, so changing page is a cut and the bar stays where it is.
            Box(Modifier.weight(1f)) {
            when (page) {
                IxPage.CALENDAR -> Column(Modifier.fillMaxSize().background(c.bg)) {
                    PageHeader("", "Calendar", onBack = {})
                    IndexCalendar(
                        sections = vault.dates,
                        listState = vault.datesListState,
                        onOpen = { inspector.inspected = it },
                        resolveMediaFile = container::mediaFileFor,
                        modifier = Modifier.weight(1f),
                        focusDay = vault.datesFocusDay,
                        onFocusConsumed = { vault.datesFocusDay = null },
                        todaySignal = vault.datesTodaySignal
                    )
                }

                IxPage.MAP -> Column(Modifier.fillMaxSize().background(c.bg)) {
                    PageHeader("", "Map", onBack = {})
                    IxRule()
                    // Find's search narrows the pins too; say so, or memories seem to be missing.
                    if (vault.mapFollowsSearch && (searching || narrowed)) {
                        val label = listOf(vault.query.trim().takeIf { it.isNotEmpty() }?.let { "“$it”" }.orEmpty(), narrowedLabel()).filter { it.isNotEmpty() }.joinToString(" · ")
                        NarrowStrip(label, onClear = { vault.mapFollowsSearch = false })
                    }
                    val offline by container.offlineAreas.state.collectAsStateWithLifecycle()
                    val paletteColors = LocalMapColors.current
                    VaultMapPane(
                        data = vault.mapData,
                        knownPlaces = state.knownPlaces,
                        base = MapBase(useTiles = mapSettings.onlineTiles || mapSettings.hasSavedAreas, online = mapSettings.onlineTiles),
                        fitKey = vault.mapKey,
                        onOpenMemory = { inspector.inspected = it },
                        onShowList = { showUnplaced = true },
                        resolveMediaFile = container::mediaFileFor,
                        modifier = Modifier.weight(1f),
                        controller = vault.mapController,
                        focusMemoryId = vault.mapFocusId,
                        onFocusConsumed = { vault.mapFocusId = null },
                        userLocation = vault.userLocation,
                        onFindMe = {
                            if (container.deviceLocator.hasPermission()) {
                                scope.launch { findPhone() }
                            } else {
                                mapPermissionLauncher.launch(DeviceLocator.PERMISSIONS)
                            }
                        },
                        canSaveArea = mapSettings.onlineTiles,
                        saveProgress = offline.progress,
                        onSaveArea = {
                            val bounds = vault.mapController.visibleBounds()
                            val saved = bounds != null && container.offlineAreas.save(bounds, KistMapStyle.json(KistMapStyle.palette(paletteColors), useTiles = true))
                            if (!saved) Toast.makeText(context, "Zoom in to save a smaller area", Toast.LENGTH_SHORT).show()
                        }
                    )
                }

                IxPage.LIST -> Column(Modifier.fillMaxSize().background(c.bg)) {
                    val counts by produceState<IndexCounts?>(initialValue = null, key1 = state.dataVersion, key2 = finding) {
                        if (finding) value = withContext(Dispatchers.Default) {
                            val all = container.repository.listAllMemories()
                            val today = KistClock.today()
                            IndexCounts(
                                bySpace = all.groupingBy { it.space.id }.eachCount(),
                                byType = VaultFilter.entries.associateWith { type -> all.count { type.matches(it, today) } },
                                upcoming = all.count { EventResolver.resolve(it, today)?.isUpcoming(today) == true },
                                located = all.count { it.location != null }
                            )
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        when {
                            finding && (searching || narrowed) -> FindResults(
                                query = vault.query,
                                browsing = if (narrowed) narrowedLabel() else null,
                                space = state.spaces.firstOrNull { it.id == vault.spaceId },
                                onClearBrowse = {
                                    vault.spaceId = null
                                    vault.filter = null
                                    vault.knownPlaceId = null
                                },
                                canLoadMore = !searching && vault.result.records.size >= vault.limit,
                                onLoadMore = { vault.limit = StreamPaging.nextLimit(vault.limit) },
                                // While typing, the last hits stay; a type or Space just picked starts empty, not with another list.
                                records = if (vault.isResultCurrent || searching) vault.result.records else emptyList(),
                                searching = vault.isSearching || !vault.isResultCurrent,
                                filter = vault.filter,
                                onSelectFilter = { vault.filter = it },
                                onOpen = { openMemory(it, found = true) },
                                resolveMediaFile = container::mediaFileFor,
                                listState = resultsState,
                                ranks = vault.result.ranks,
                                onAsk = { askNow(vault.query) }
                            )
                            finding && conversation -> AnswerThread(
                                answers = ask.answers,
                                pending = ask.pendingAsk,
                                onOpenSource = { id -> inspector.open(id) { Toast.makeText(context, "That memory has been deleted", Toast.LENGTH_SHORT).show() } },
                                onSave = ask::saveAnswer
                            )
                            finding -> FindHome(
                                memoryCount = state.vaultStats.memoryCount,
                                spaces = state.spaces,
                                counts = counts,
                                onSettings = { showSettings = true },
                                onBrowseSpace = { vault.spaceId = it },
                                onNewSpace = { spaceEditor = SpaceEdit(null) },
                                onEditSpace = { spaceEditor = SpaceEdit(it) },
                                recent = recent,
                                onAsk = ::askNow,
                                onSearch = { vault.query = it },
                                onClearRecent = {
                                    recent = emptyList()
                                    uiPrefs.edit().remove(KEY_RECENT_SEARCHES).apply()
                                },
                                onBrowse = { type -> vault.filter = type }
                            )
                            !state.isLoaded -> Unit
                            else -> EntryList(
                                records = state.streamMemories,
                                narrowedTo = null,
                                onClearNarrow = {},
                                next = state.nextEvent?.let(::nextUp),
                                onOpenCalendar = {
                                    vault.showDates(KistClock.today())
                                    page = IxPage.CALENDAR
                                },
                                onOpen = { openMemory(it) },
                                resolveMediaFile = container::mediaFileFor,
                                listState = listState,
                                memoryCount = state.vaultStats.memoryCount,
                                loadedLimit = state.streamLimit,
                                onLoadMore = { state.streamLimit = StreamPaging.nextLimit(state.streamLimit) },
                                empty = state.vaultStats.memoryCount == 0
                            )
                        }
                    }
                }
            }
            }
            val hits = remember(vault.result, searching, finding) {
                if (finding && searching) closeMatches(vault.result.records, vault.result.ranks).size else null
            }
            IndexBar(
                page = barPage,
                onSelectPage = ::selectPage,
                // While an answer is being written the page above shows it; the bar does not repeat it.
                status = status.takeUnless { ask.isQuerying && finding && page == IxPage.LIST },
                draftText = draftText,
                onDraftTextChange = { draftText = it },
                draftMedia = draftMedia,
                onRemoveMedia = { draftMedia = draftMedia - it },
                onCamera = picker.camera,
                onPhotos = picker.photos,
                onFile = picker.files,
                onSave = ::submitCapture,
                find = FindBarState(
                    text = if (conversation) ask.queryText else vault.query,
                    onTextChange = { if (conversation) ask.queryText = it else vault.query = it },
                    placeholder = if (conversation) "Ask a follow-up…" else "Search or ask…",
                    onAsk = { askNow(if (conversation) ask.queryText else vault.query) },
                    onSubmit = {
                        val text = if (conversation) ask.queryText else vault.query
                        if (conversation || looksLikeQuestion(text)) askNow(text) else {
                            rememberSearch(text)
                            dismissKeyboard()
                        }
                    },
                    busy = ask.isQuerying,
                    onStop = ask::cancel,
                    // The same close matches the page's headline counts.
                    hits = hits
                ),
                focusRequester = barFocus,
                onFocusChange = {
                    barFocused = it
                    composerTouchZone.isFocused = it
                },
                onNewQuestion = if (finding && conversation && !ask.isQuerying) ask::newConversation else null
            )
            }

            // The memory page covers whatever is under it, so Back always returns to where you were.
            var lastInspected by remember { mutableStateOf(inspected) }
            if (inspected != null) lastInspected = inspected
            AnimatedVisibility(
                visible = inspected != null,
                enter = slideInHorizontally(IxMotion.page()) { it },
                exit = slideOutHorizontally(IxMotion.page()) { it }
            ) {
                val record = inspected ?: lastInspected ?: return@AnimatedVisibility
                val pages = rememberSaveableStateHolder()
                // Following a link and coming back leaves each page where it was scrolled to.
                pages.SaveableStateProvider(inspector.visitKey) {
                    MemoryPage(
                        record = record,
                        spaces = state.spaces,
                        resolveMediaFile = container::resolveMediaFile,
                        remind = reminderSettings.takeIf { it.enabled }?.let { record.raw.id !in it.muted },
                        onBack = { inspector.back() },
                        page = barPage,
                        onSelectPage = { next ->
                            // The page you came from is right under the memory, so its own word only closes it.
                            val from = barPage
                            inspector.inspected = null
                            if (next != from) selectPage(next)
                        },
                        onOpenMedia = { openMedia(record, it) },
                        shownPhoto = viewerPhoto,
                        edits = MemoryEdits(
                            onSave = { changes ->
                                inspector.save(record, changes) { result ->
                                    missedWords(result.missedFiles)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                                    if (record.location == null && result.record?.location != null) container.afterLocated(listOf(record.raw.id))
                                }
                            },
                            dateSuggestions = inspector.dateSuggestions
                        ),
                        onSetRemind = { on ->
                            container.reminderScheduler.settings.setMuted(record.raw.id, !on)
                            if (!on) container.reminderScheduler.dismiss(record.raw.id)
                        },
                        onAddToCalendar = { CalendarHandoff.addEvent(context, record, it) },
                        onShowOnMap = {
                            inspector.inspected = null
                            vault.showOnMap(record.raw.id)
                            page = IxPage.MAP
                        },
                        onReindex = { inspector.reindex(record.raw.id) },
                        onDelete = { inspector.delete(record) },
                        onSplit = { inspector.split(record) },
                        reindexing = record.raw.id in inspector.aiInFlight || record.raw.id in inProgress,
                        aiWaitsForCharger = heavyQueueState == HeavyQueueState.WAITING_FOR_CHARGING_IDLE &&
                            record.raw.id !in inProgress &&
                            (record.derived.status == EnrichmentStatus.INDEXED || record.derived.status == EnrichmentStatus.OCR_INDEXED),
                        mapBase = MapBase(useTiles = mapSettings.onlineTiles || mapSettings.hasSavedAreas, online = mapSettings.onlineTiles),
                        knownPlaces = state.knownPlaces,
                        links = MemoryLinks(
                            linked = inspector.linkedTo(record.raw.id),
                            suggested = inspector.suggestedFor(record.raw.id),
                            mediaFile = { container.mediaFileFor(it.raw.mediaRelPath) },
                            search = { container.repository.searchVault(query = it, limit = StreamPaging.PAGE_SIZE) },
                            onOpen = inspector::follow,
                            onOpenCode = { id ->
                                inspector.followCode(id) {
                                    Toast.makeText(context, "There is no ${EuropeanFormat.formatMemoryCode(id)}", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onLink = { inspector.link(record.raw.id, it) },
                            onUnlink = { inspector.unlink(record.raw.id, it) },
                            onDismiss = { inspector.dismissSuggestion(record.raw.id, it) }
                        )
                    )
                }
            }
        }

        if (showUnplaced) {
            val unplaced = vault.mapData.records.filter { it.location == null }
            IxDialog(onDismiss = { showUnplaced = false }) {
                Text("Not on the map", style = Ix.heavy(26f, -0.03f), color = c.ink)
                Text("Saved without a place, so there is no pin for them.", style = Ix.body, color = c.ink2, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
                IxRule()
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    itemsIndexed(unplaced, key = { _, record -> record.raw.id }) { index, record ->
                        EntryRow(
                            record = record,
                            mediaFile = container.mediaFileFor(record.raw.mediaRelPath),
                            onClick = {
                                showUnplaced = false
                                inspector.inspected = record
                            },
                            modifier = Modifier.layout { measurable, constraints ->
                                // The sheet has its own margins; the row's are let out so its text lines up with the title.
                                val extra = 32.dp.roundToPx()
                                val placeable = measurable.measure(constraints.copy(maxWidth = constraints.maxWidth + extra, minWidth = constraints.maxWidth + extra))
                                layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
                            },
                            ranked = true,
                            divider = index > 0
                        )
                    }
                }
            }
        }
    }

    spaceEditor?.let { edit ->
        IndexSpaceEditor(
            existing = edit.space,
            onSave = { name, description, colorHex ->
                spaceEditor = null
                scope.launch {
                    if (edit.space == null) container.repository.createSpace(name, description, colorHex)
                    else container.repository.updateSpace(edit.space.id, name, description, colorHex)
                    state.refresh()
                }
            },
            onDelete = edit.space?.let { space ->
                {
                    spaceEditor = null
                    scope.launch {
                        container.repository.deleteSpace(space.id)
                        state.refresh()
                    }
                }
            },
            onDismiss = { spaceEditor = null }
        )
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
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
        IndexLocationPrompt(
            onAllow = {
                if (container.deviceLocator.hasPermission()) {
                    container.locationSettings.setRecordCaptureLocation(true)
                    locationAskMemoryId = null
                    scope.launch {
                        container.recordCaptureLocation(memoryId)
                        state.refresh()
                    }
                } else {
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

    SettingsHost(
        container = container,
        state = state,
        visible = showSettings,
        onDismiss = { showSettings = false }
    )

    viewerMemory?.let { record ->
        val photos = remember(record) { photosOf(record, container::resolveMediaFile) }
        if (photos.isEmpty()) {
            viewerMemory = null
        } else {
            FullScreenMediaViewer(
                photos = photos.map { (photo, file) -> ViewerPhoto(file, photo.reading?.caption?.takeIf { photos.size > 1 }) },
                start = viewerPhoto,
                stamp = "${record.raw.code} · ${IxDates.fullOf(record.raw.capturedDate)} ${record.raw.capturedTime}",
                caption = ViewerCaption(
                    headline = IxDates.parse(record.raw.capturedDate)?.let(IxDates::long) ?: record.raw.capturedDate,
                    line = listOfNotNull(record.raw.capturedTime, PlaceLabels.display(record), record.raw.code).joinToString(" · ")
                ),
                onDismiss = { at ->
                    viewerPhoto = at
                    viewerMemory = null
                }
            )
        }
    }
}

/** The photos of [record] that are still on this phone, in their order. */
private fun photosOf(record: MemoryRecord, resolve: (String?) -> File?): List<Pair<MemoryFile, File>> =
    record.files.filter { it.isImage }.mapNotNull { photo -> resolve(photo.relPath)?.let { photo to it } }

private class SpaceEdit(val space: io.github.tebben.kist.core.model.Space?)

/** The wordmark with the entry count: the first line of the list, which scrolls away with it. */
@Composable
private fun Wordmark(memoryCount: Int) {
    val c = LocalIndexColors.current
    Row(Modifier.fillMaxWidth().background(c.bg).padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
            Text("Kist", style = Ix.heavy(40f, -0.05f), color = c.ink)
            Box(Modifier.padding(start = 3.dp, bottom = 9.dp).size(8.dp).background(c.accent))
        }
        Text("${groupedCount(memoryCount)} ${if (memoryCount == 1) "entry" else "entries"}", style = Ix.label.copy(letterSpacing = 0.sp, fontSize = 12.5.sp), color = c.ink3, maxLines = 1, modifier = Modifier.padding(bottom = 7.dp))
    }
}

/** The next dated thing in the archive: `NEXT  Tandarts, controle   Tue 12-22 · 09:40`. */
private data class NextUp(val title: String, val whenLabel: String, val soon: Boolean)

/** The memory of [memories] whose event comes first from [today] on. */
internal fun nextEventIn(memories: List<MemoryRecord>, today: LocalDate): MemoryRecord? =
    memories.mapNotNull { record -> entryEvent(record, today)?.takeIf { it.isUpcoming(today) }?.let { it to record } }
        .minByOrNull { it.first.start }?.second

private fun nextUp(record: MemoryRecord): NextUp? {
    val today = KistClock.today()
    val event = entryEvent(record, today)?.takeIf { it.isUpcoming(today) } ?: return null
    val day = event.start.date
    // Within a day it is said in words, and the strip turns orange.
    val soon = !day.isAfter(today.plusDays(1))
    val label = (if (soon) countdownWords(day, today) else IxDates.day(day, today)) + (event.start.time?.let { " · $it" } ?: "")
    return NextUp(rowText(record, event, null).title, label, soon)
}

private fun narrowLabel(space: String?, filter: VaultFilter?, place: String?): String =
    listOfNotNull(space, filter?.let(::filterWord), place?.let { "at $it" }).joinToString(" · ")

/** Says what a page is narrowed to, with the way back to everything. */
@Composable
private fun NarrowStrip(label: String, onClear: () -> Unit) {
    val c = LocalIndexColors.current
    Row(
        Modifier.fillMaxWidth().background(c.strip).clickable(onClickLabel = "Show everything", onClick = onClear).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("ONLY", style = Ix.label.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(600)), color = c.accent)
        Text(label, style = Ix.title.copy(fontSize = 15.5.sp), color = c.onStrip, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("SHOW ALL", style = Ix.label, color = c.onStrip)
        IxIcon(IxGlyph.CLOSE, c.onStrip, 14.dp)
    }
}

/** The next dated thing, one tap from Calendar. It stays when nothing is coming up, in grey, so the page keeps its shape. */
@Composable
private fun NextStrip(next: NextUp?, onOpenCalendar: () -> Unit) {
    val c = LocalIndexColors.current
    val soon = next?.soon == true
    val ink = if (soon) c.onAccent else c.onStrip
    val quiet = c.onStrip.copy(alpha = 0.6f)
    Row(
        Modifier.fillMaxWidth().background(if (soon) c.accent else c.strip).clickable(onClickLabel = "Open calendar", onClick = onOpenCalendar).padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val labelColor = when {
            next == null -> quiet
            soon -> c.onAccent
            else -> c.accent
        }
        Text("NEXT", style = Ix.label.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(600)), color = labelColor)
        Text(next?.title ?: "Nothing planned", style = Ix.title.copy(fontSize = 15.5.sp), color = if (next == null) quiet else ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (next != null) Text(next.whenLabel, style = Ix.label.copy(letterSpacing = 0.sp, fontSize = 12.5.sp), color = ink.copy(alpha = 0.8f), maxLines = 1)
    }
}

/** The one list: entries under heavy day headings, newest first, with the next dated thing pinned on top. */
@Composable
private fun EntryList(
    records: List<MemoryRecord>,
    narrowedTo: String?,
    onClearNarrow: () -> Unit,
    next: NextUp?,
    onOpenCalendar: () -> Unit,
    onOpen: (MemoryRecord) -> Unit,
    resolveMediaFile: (String?) -> File?,
    listState: androidx.compose.foundation.lazy.LazyListState,
    memoryCount: Int,
    loadedLimit: Int,
    onLoadMore: () -> Unit,
    empty: Boolean
) {
    val c = LocalIndexColors.current
    val today = KistClock.today()
    val sections = remember(records, today) {
        val buckets = linkedMapOf<String, Pair<String, MutableList<MemoryRecord>>>()
        records.forEach { record ->
            val day = runCatching { LocalDate.parse(record.raw.capturedDate) }.getOrNull()
            val bucket = reelBucketFor(day, today)
            buckets.getOrPut(bucket.key) { bucket.title to mutableListOf() }.second.add(record)
        }
        buckets.map { (key, value) -> Triple(key, value.first, value.second.toList()) }
    }
    val currentCount by rememberUpdatedState(records.size)
    val currentLimit by rememberUpdatedState(loadedLimit)
    val currentLoadMore by rememberUpdatedState(onLoadMore)
    LaunchedEffect(listState) {
        snapshotFlow { (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) to listState.layoutInfo.totalItemsCount }
            .distinctUntilChanged()
            .collect { (last, total) ->
                if (currentCount >= currentLimit && total > 0 && last >= total - 6) currentLoadMore()
            }
    }
    Column(Modifier.fillMaxSize()) {
        if (narrowedTo != null) {
            NarrowStrip(narrowedTo, onClearNarrow)
        }
        if (records.isEmpty()) {
            if (empty) {
                // The first page of an empty archive is the name itself, and one line on what to do.
                Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                    Box(Modifier.weight(1f))
                    PosterWordmark()
                    IxRule(Modifier.padding(top = 14.dp), thick = 3.dp)
                    Text("Write a note below, or add a photo or file.", style = Ix.heavy(26f, -0.03f).copy(lineHeight = 30.sp), color = c.ink, modifier = Modifier.padding(top = 14.dp))
                    Text("Kist reads it on this phone and files it for you.", style = Ix.reading, color = c.ink2, modifier = Modifier.padding(top = 8.dp, bottom = 28.dp))
                }
                return@Column
            }
            if (narrowedTo == null) Wordmark(memoryCount)
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 28.dp)) {
                Text(if (empty) "Nothing here yet." else "Nothing matches.", style = Ix.heavy(38f), color = c.ink)
                Text(
                    if (empty) "Write a note below, or add a photo or file. Kist reads it on this phone and files it for you."
                    else "No entries in this selection. Tap Show all above to see everything.",
                    style = Ix.reading,
                    color = c.ink2,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }
            return@Column
        }
        fun headingOf(key: String, title: String, first: MemoryRecord): Pair<String, String?> {
            val day = runCatching { LocalDate.parse(first.raw.capturedDate) }.getOrNull()
            val trailing = if ((key == "today" || key == "yesterday") && day != null) IxDates.long(day) else null
            return title.lowercase(Locale.ENGLISH).replaceFirstChar { it.titlecase(Locale.ENGLISH) } to trailing
        }
        // Where each day's heading sits in the list, to know which day is under the top edge while scrolling.
        val lead = if (narrowedTo == null) 2 else 1
        val headingIndexes = remember(sections, lead) {
            var index = lead
            sections.map { section -> index.also { index += 1 + section.third.size } }
        }
        val pinned by remember(sections, headingIndexes) {
            derivedStateOf {
                val first = listState.firstVisibleItemIndex
                val at = headingIndexes.indexOfLast { it <= first }
                // The full heading is still on screen: nothing to pin yet.
                if (at < 0 || first < lead || (headingIndexes[at] == first && listState.firstVisibleItemScrollOffset < 24)) -1 else at
            }
        }
        Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 20.dp)) {
                item(key = "wordmark") { Wordmark(memoryCount) }
                if (narrowedTo == null) {
                    item(key = "next") { NextStrip(next, onOpenCalendar) }
                }
                sections.forEach { (key, title, sectionRecords) ->
                    item(key = "day-$key") {
                        val monthOf = if (key.startsWith("ym-")) IxDates.parse(sectionRecords.first().raw.capturedDate) else null
                        if (monthOf != null) {
                            MonthHeading(IxDates.month(monthOf), monthOf.year.toString(), sectionRecords.size, remember(sectionRecords) { dayCounts(sectionRecords) })
                            } else {
                            val (heading, trailing) = headingOf(key, title, sectionRecords.first())
                            DayHeading(heading, trailing)
                        }
                    }
                    sectionRecords.forEachIndexed { index, record ->
                        item(key = record.raw.id) {
                            EntryRow(
                                record = record,
                                mediaFile = resolveMediaFile(record.raw.mediaRelPath),
                                onClick = { onOpen(record) },
                                // A new entry pushes the others down in one move; nothing fades.
                                modifier = Modifier.animateItem(fadeInSpec = null, placementSpec = IxMotion.page(), fadeOutSpec = null),
                                divider = index > 0
                            )
                        }
                    }
                }
                // Everything is loaded: the list ends the way a printed index does.
                if (records.size >= memoryCount) {
                    item(key = "colophon") { Colophon(memoryCount, records.lastOrNull()?.let { IxDates.parse(it.raw.capturedDate) }) }
                }
            }
            IxFastScroll(listState) { index ->
                val at = headingIndexes.indexOfLast { it <= index }.coerceAtLeast(0)
                sections.getOrNull(at)?.let { (key, title, sectionRecords) ->
                    val month = if (key.startsWith("ym-")) IxDates.parse(sectionRecords.first().raw.capturedDate) else null
                    month?.let { "${IxDates.month(it)} ${it.year}" } ?: headingOf(key, title, sectionRecords.first()).first
                }
            }
            sections.getOrNull(pinned)?.let { (key, title, sectionRecords) ->
                val (heading, trailing) = headingOf(key, title, sectionRecords.first())
                DayHeadingCompact(heading, trailing ?: sectionRecords.size.toString())
            }
        }
    }
}
