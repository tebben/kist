package io.github.tebben.kist.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.tebben.kist.KistContainer
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.core.model.StreamPaging
import io.github.tebben.kist.core.model.VaultStats
import io.github.tebben.kist.ui.ask.AskSessionStore
import io.github.tebben.kist.ui.ask.AskState
import io.github.tebben.kist.ui.map.KistMapController
import io.github.tebben.kist.ui.vault.VaultState
import io.github.tebben.kist.ui.vault.VaultView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File

private const val ASK_SESSION_FILE = "ask_session.json"

/** Which tab is open, and the tabs to go back through (Stream is always the root). */
@Stable
internal class AppNavigation {
    var activeTab by mutableStateOf(KistTab.STREAM)
        private set
    var tabHistory by mutableStateOf<List<KistTab>>(emptyList())
        private set

    fun goTo(tab: KistTab) {
        tabHistory = if (tab == KistTab.STREAM) {
            emptyList()
        } else {
            (tabHistory.filterNot { it == tab || it == activeTab } + activeTab)
        }
        activeTab = tab
    }

    fun back() {
        val prev = tabHistory.lastOrNull() ?: KistTab.STREAM
        tabHistory = if (tabHistory.isNotEmpty()) tabHistory.dropLast(1) else emptyList()
        activeTab = prev
    }

    /** Straight to the Stream with no history, for the quick-capture widget. */
    fun resetToStream() {
        tabHistory = emptyList()
        activeTab = KistTab.STREAM
    }
}

/**
 * State shared by the three tabs and the sheets over them: navigation, the Spaces and known places every screen
 * filters by, the Stream window, vault stats, and the per-tab holders ([vault], [ask], [inspector]). [refresh] re-reads
 * all of it after a write.
 */
@Stable
internal class KistAppState(
    private val container: KistContainer,
    val scope: CoroutineScope,
    vaultViewState: androidx.compose.runtime.MutableState<VaultView>,
    vaultLastSearchKeyState: androidx.compose.runtime.MutableState<String?>,
    vaultListState: LazyListState,
    vaultDatesListState: LazyListState
) {
    private val repository = container.repository

    val navigation = AppNavigation()

    var spaces by mutableStateOf<List<Space>>(emptyList())
        private set
    var knownPlaces by mutableStateOf<List<KnownPlace>>(emptyList())
        private set
    var vaultStats by mutableStateOf(VaultStats(0, 0L, 1, 256))

    var streamMemories by mutableStateOf<List<MemoryRecord>>(emptyList())
        private set

    /** Stream window size: grows a page at a time while scrolling (see StreamPaging). */
    var streamLimit by mutableIntStateOf(StreamPaging.PAGE_SIZE)

    /** The memory the user just saved from the composer; the Stream scrolls to it once, then clears this. */
    var streamJumpToId by mutableStateOf<Long?>(null)
    var streamScrollToTopSignal by mutableIntStateOf(0)

    var isReindexing by mutableStateOf(false)
        private set

    val vault = VaultState(
        repository = repository,
        viewState = vaultViewState,
        lastSearchKeyState = vaultLastSearchKeyState,
        listState = vaultListState,
        datesListState = vaultDatesListState,
        mapController = KistMapController(),
        initialUserLocation = container.deviceLocator.cachedLocation()?.let { it.latitude to it.longitude }
    )

    val ask = AskState(
        store = AskSessionStore(File(container.appContext.filesDir, ASK_SESSION_FILE)),
        repository = repository,
        recallPipeline = container.recallPipeline,
        scope = scope,
        onSaved = { refresh() }
    )

    val inspector = InspectorState(
        repository = repository,
        enrichmentQueue = container.enrichmentQueue,
        scope = scope,
        refresh = { refresh() }
    )

    /** [includeVault] = false skips the Vault list, for change refreshes while it is off screen. */
    suspend fun refresh(includeVault: Boolean = true) {
        spaces = repository.listSpaces()
        knownPlaces = repository.listKnownPlaces()
        // Drop filters/scopes pointing at a deleted Space or place and pick up renamed/recolored ones.
        vault.dropMissing(spaces, knownPlaces)
        ask.syncScope(spaces)
        streamMemories = repository.listRecentMemories(streamLimit)
        if (includeVault) vault.loadAll()
        vaultStats = repository.getVaultStats()
    }

    suspend fun loadStreamWindow() {
        streamMemories = repository.listRecentMemories(streamLimit)
    }

    suspend fun refreshStats() {
        vaultStats = repository.getVaultStats()
    }

    fun startReindex() = runReindex { repository.reindexAll() }

    /** Local Engine's retry key: reads every memory with a recorded failure again. */
    fun startRetryFailed() = runReindex { repository.retryFailedMemories() }

    private fun runReindex(work: suspend () -> Unit) {
        if (isReindexing) return
        isReindexing = true
        scope.launch {
            work()
            refresh()
            isReindexing = false
        }
    }
}

@Composable
internal fun rememberKistAppState(container: KistContainer): KistAppState {
    val scope = rememberCoroutineScope()
    val vaultView = rememberSaveable { mutableStateOf(VaultView.LIST) }
    val vaultLastSearchKey = rememberSaveable { mutableStateOf<String?>(null) }
    val vaultListState = rememberLazyListState()
    val vaultDatesListState = rememberLazyListState()
    return remember(container) {
        KistAppState(container, scope, vaultView, vaultLastSearchKey, vaultListState, vaultDatesListState)
    }
}
