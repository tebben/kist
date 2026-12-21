package io.github.tebben.kist.ui.vault

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.tebben.kist.core.data.KistRepository
import io.github.tebben.kist.core.engine.AgendaSection
import io.github.tebben.kist.core.engine.EventAgenda
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.core.model.SearchMode
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.core.model.StreamPaging
import io.github.tebben.kist.core.model.VaultFilter
import io.github.tebben.kist.core.model.VaultSearchResult
import io.github.tebben.kist.ui.map.KistMapController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Everything browsing and search show and remember across pages: search terms and filters, the LIST / MAP / DATES
 * view, the paged result window, and the map and agenda data. [viewState] and [lastSearchKeyState] come from
 * `rememberSaveable`, so they survive configuration changes as before.
 */
@Stable
internal class VaultState(
    private val repository: KistRepository,
    viewState: MutableState<VaultView>,
    lastSearchKeyState: MutableState<String?>,
    /** Hoisted so the Vault keeps its scroll position across tab switches, the inspector, and refreshes. */
    val listState: LazyListState,
    val datesListState: LazyListState,
    val mapController: KistMapController,
    initialUserLocation: Pair<Double, Double>?
) {
    var result by mutableStateOf(VaultSearchResult(emptyList()))
    var query by mutableStateOf("")
    var spaceId by mutableStateOf<Long?>(null)
    var filter by mutableStateOf<VaultFilter?>(null)
    var knownPlaceId by mutableStateOf<Long?>(null)
    var searchMode by mutableStateOf(SearchMode.MIX)

    /** Vault LIST / MAP (ADR 0017) / DATES. The map and the dates load every match, not just the list's paged window. */
    var view by viewState
    val isMapView: Boolean get() = view == VaultView.MAP
    private var lastSearchKey by lastSearchKeyState

    /** Window size: grows a page at a time while scrolling (see StreamPaging). */
    var limit by mutableIntStateOf(StreamPaging.PAGE_SIZE)
    var searchVersion by mutableIntStateOf(0)
    var isSearching by mutableStateOf(false)

    var dates by mutableStateOf<List<AgendaSection>>(emptyList())
    var datesFocusDay by mutableStateOf<LocalDate?>(null)
    var datesTodaySignal by mutableIntStateOf(0)

    var mapData by mutableStateOf(VaultMapData())
    var mapFocusId by mutableStateOf<Long?>(null)
    var userLocation by mutableStateOf(initialUserLocation)

    /** Every input of a search; the map fits its pins again when it changes. */
    val searchKey: String get() = "$query|$spaceId|$filter|$searchMode|$knownPlaceId"

    /** Re-reads the loaded Vault window: browse pages by [limit]; a query returns its ranked hits. */
    suspend fun load() {
        result = repository.searchVault(
            query = query,
            spaceId = spaceId,
            filter = filter,
            limit = limit,
            mode = searchMode,
            knownPlaceId = knownPlaceId
        )
    }

    /** Map data for the Vault MAP view: all matches, plus (while searching) every other memory as context. */
    suspend fun loadMap() {
        val results = repository.searchVault(
            query = query,
            spaceId = spaceId,
            filter = filter,
            limit = null,
            mode = searchMode,
            knownPlaceId = knownPlaceId
        )
        val searching = query.isNotBlank()
        val others = if (searching) {
            repository.listLocatedMemories(spaceId = spaceId, knownPlaceId = knownPlaceId)
        } else {
            emptyList()
        }
        mapData = VaultMapData(records = results.records, others = others, isSearching = searching)
    }

    /** Events for the Vault DATES view: every match of the current filters and search, as agenda sections. */
    suspend fun loadDates() {
        val results = repository.searchVault(
            query = query,
            spaceId = spaceId,
            filter = filter,
            limit = null,
            mode = searchMode,
            knownPlaceId = knownPlaceId
        )
        val today = KistClock.today()
        dates = withContext(Dispatchers.Default) {
            EventAgenda.sections(EventAgenda.resolveAll(results.records, today), today)
        }
    }

    /** The list, plus the map or agenda when that view is open. */
    suspend fun loadAll() {
        load()
        if (isMapView) loadMap()
        if (view == VaultView.DATES) loadDates()
    }

    /**
     * Runs when the search terms or filters change. New terms start at rank 1 with a fresh window; plain refreshes
     * (polling, edits, resume) keep the scroll position and the pages already loaded.
     */
    suspend fun search() {
        val hasQuery = query.isNotBlank()
        if (hasQuery) isSearching = true
        try {
            // Let typing settle before embedding the query; a new keystroke cancels the caller's effect.
            if (hasQuery) delay(SEARCH_DEBOUNCE_MS)
            val key = searchKey
            val isNewSearch = lastSearchKey != null && lastSearchKey != key
            if (isNewSearch) limit = StreamPaging.PAGE_SIZE
            loadAll()
            if (isNewSearch) searchVersion++
            lastSearchKey = key
        } finally {
            isSearching = false
        }
    }

    /** Drops a Space or known-place filter that points at something deleted. */
    fun dropMissing(spaces: List<Space>, knownPlaces: List<KnownPlace>) {
        if (spaceId != null && spaces.none { it.id == spaceId }) spaceId = null
        if (knownPlaceId != null && knownPlaces.none { it.id == knownPlaceId }) knownPlaceId = null
    }

    fun selectView(picked: VaultView) {
        if (picked != VaultView.MAP) mapFocusId = null
        view = picked
    }

    /** DATES view at [day], with the current filters cleared. */
    fun showDates(day: LocalDate) {
        clearSearch()
        view = VaultView.DATES
        datesFocusDay = day
    }

    /** The full map centred on memory [memoryId], so it is on it whatever the filters were. */
    fun showOnMap(memoryId: Long) {
        clearSearch()
        mapFocusId = memoryId
        view = VaultView.MAP
    }

    private fun clearSearch() {
        query = ""
        filter = null
        spaceId = null
        knownPlaceId = null
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 180L
    }
}

/** The three views of the archive: the list, the map (ADR 0017) and the calendar of dated entries (ADR 0023). */
enum class VaultView { LIST, MAP, DATES }
