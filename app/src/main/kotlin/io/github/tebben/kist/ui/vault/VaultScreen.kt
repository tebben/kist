package io.github.tebben.kist.ui.vault

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.CompositionLocalProvider
import io.github.tebben.kist.ui.components.LocalSearchRank
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.engine.SpaceTagging
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.SearchMode
import io.github.tebben.kist.core.model.SearchRank
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.core.model.StreamPaging
import io.github.tebben.kist.core.model.VaultFilter
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.ui.components.AskGlyph
import io.github.tebben.kist.ui.components.CloseGlyph
import io.github.tebben.kist.ui.components.MemoryCardView
import io.github.tebben.kist.ui.components.rememberKeyboardDismiss
import io.github.tebben.kist.ui.components.rememberScrollToDismissConnection
import io.github.tebben.kist.ui.theme.KistSpacing
import io.github.tebben.kist.ui.theme.LocalKistColors
import java.io.File
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
fun VaultScreen(
    memories: List<MemoryRecord>,
    spaces: List<Space>,
    searchQuery: String,
    selectedSpaceId: Long?,
    enginePillLabel: String,
    isEngineDownloading: Boolean,
    hasActiveEngine: Boolean,
    onSearchQueryChange: (String) -> Unit,
    onSelectSpace: (Long?) -> Unit,
    selectedFilter: VaultFilter?,
    onSelectFilter: (VaultFilter?) -> Unit,
    onCreateSpace: (name: String, description: String, colorHex: Long) -> Unit,
    onUpdateSpace: (spaceId: Long, name: String, description: String, colorHex: Long) -> Unit,
    onDeleteSpace: (spaceId: Long) -> Unit,
    onSelectMemory: (MemoryRecord) -> Unit,
    onOpenMedia: (MemoryRecord) -> Unit,
    onOpenEngine: () -> Unit,
    resolveMediaFile: (String?) -> File?,
    modifier: Modifier = Modifier,
    searchRanks: Map<Long, SearchRank> = emptyMap(),
    listState: LazyListState = rememberLazyListState(),
    /** Size of the loaded browse window; the Vault asks for the next page as the user nears its end. */
    loadedLimit: Int = Int.MAX_VALUE,
    onLoadMore: () -> Unit = {},
    /** Memories in the whole vault, shown in the header while browsing everything. */
    totalMemoryCount: Int? = null,
    searchMode: SearchMode = SearchMode.MIX,
    onSearchModeChange: (SearchMode) -> Unit = {},
    /** Known places (Home, Work, ...): filter chips, since their names stay out of search (ADR 0013). */
    knownPlaces: List<KnownPlace> = emptyList(),
    selectedKnownPlaceId: Long? = null,
    onSelectKnownPlace: (Long?) -> Unit = {},
    /** LIST or MAP (ADR 0017): the map shows the same filters and search by place. */
    isMapView: Boolean = false,
    onToggleMapView: (() -> Unit)? = null,
    mapPane: (@Composable (Modifier) -> Unit)? = null
) {
    val colors = LocalKistColors.current
    var showCreateSpaceDialog by remember { mutableStateOf(false) }
    var editingSpace by remember { mutableStateOf<Space?>(null) }
    // The dock shows two filter keys; the chips of one of them fold out above the keys while it is open.
    var openFilter by remember { mutableStateOf<DockFilter?>(null) }
    val selectedSpace = spaces.firstOrNull { it.id == selectedSpaceId }
    val dismissKeyboard = rememberKeyboardDismiss()
    var isSearchFocused by remember { mutableStateOf(false) }
    val scrollDismissConnection = rememberScrollToDismissConnection(
        isInputFocused = { isSearchFocused },
        onDismiss = dismissKeyboard
    )

    Column(modifier = modifier.fillMaxSize().background(colors.canvas)) {

        val isSearching = searchQuery.isNotBlank()
        val leadingItems = if (memories.isNotEmpty() && searchRanks.isNotEmpty()) 1 else 0
        val currentMemoryCount by rememberUpdatedState(memories.size)
        val currentLimit by rememberUpdatedState(loadedLimit)
        val currentOnLoadMore by rememberUpdatedState(onLoadMore)
        LaunchedEffect(listState, leadingItems) {
            snapshotFlow { (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) - leadingItems }
                .distinctUntilChanged()
                .collect { lastCard ->
                    if (StreamPaging.shouldLoadMore(lastCard, currentMemoryCount, currentLimit)) currentOnLoadMore()
                }
        }
        if (isMapView && mapPane != null) {
            mapPane(Modifier.weight(1f).fillMaxWidth())
        } else LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .nestedScroll(scrollDismissConnection),
            contentPadding = PaddingValues(
                start = KistSpacing.screenPad,
                end = KistSpacing.screenPad,
                top = 12.dp,
                bottom = 14.dp
            ),
            verticalArrangement = Arrangement.spacedBy(KistSpacing.cardGap)
        ) {
            // The empty state lives inside the list so the LazyColumn (and its scroll state) is never torn down.
            if (memories.isEmpty()) {
                item(key = "empty") {
                    VaultEmptyState(
                        text = if (isSearching) {
                            "No matches for \u201c${searchQuery.trim()}\u201d in your local archive."
                        } else {
                            "No matching memories in your local archive."
                        }
                    )
                }
            } else if (searchRanks.isNotEmpty()) {
                item(key = "ranking_header") {
                    RankingHeader(hitCount = memories.size)
                }
            }
            items(memories, key = { it.raw.id }, contentType = { it.raw.kind }) { record ->
                val rank = searchRanks[record.raw.id]
                CompositionLocalProvider(LocalSearchRank provides rank) {
                    MemoryCardView(
                        record = record,
                        mediaFile = resolveMediaFile(record.raw.mediaRelPath),
                        showTags = true,
                        onClick = { onSelectMemory(record) },
                        onOpenMedia = { onOpenMedia(record) }
                    )
                }
            }
        }

        // Search dock: filters and the search field sit at the bottom, within thumb reach,
        // and ride up with the keyboard (the parent applies imePadding).
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.canvas)
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Dynamic Space Filter Chips + "+ SPACE" button
            if (openFilter == DockFilter.SPACES) Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = KistSpacing.screenPad),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SpaceFilterChip(
                    label = "ALL",
                    dotColor = null,
                    selected = selectedSpaceId == null,
                    onClick = { onSelectSpace(null); openFilter = null }
                )
                spaces.forEach { space ->
                    SpaceFilterChip(
                        label = space.code,
                        dotColor = Color(space.colorHex),
                        selected = selectedSpaceId == space.id,
                        onClick = { onSelectSpace(space.id); openFilter = null }
                    )
                }
                if (selectedSpace != null) {
                    Surface(
                        modifier = Modifier.clickable { editingSpace = selectedSpace },
                        shape = RoundedCornerShape(4.dp),
                        color = colors.card,
                        border = BorderStroke(1.dp, colors.border)
                    ) {
                        Text(
                            text = "EDIT ${selectedSpace.code}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = colors.ink,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                        )
                    }
                }
                Surface(
                    modifier = Modifier.clickable { showCreateSpaceDialog = true },
                    shape = RoundedCornerShape(4.dp),
                    color = colors.card,
                    border = BorderStroke(1.dp, colors.signal)
                ) {
                    Text(
                        text = "+ SPACE",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.signal,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                    )
                }
            }

            // Type / Upcoming filter: tapping the active chip clears it.
            if (openFilter == DockFilter.TYPES) Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = KistSpacing.screenPad),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VaultFilter.entries.forEach { filter ->
                    SpaceFilterChip(
                        label = filter.label,
                        dotColor = null,
                        selected = selectedFilter == filter,
                        onClick = {
                            onSelectFilter(if (selectedFilter == filter) null else filter)
                            openFilter = null
                        }
                    )
                }
                knownPlaces.forEach { place ->
                    SpaceFilterChip(
                        label = "@" + place.name.uppercase(),
                        dotColor = null,
                        selected = selectedKnownPlaceId == place.id,
                        onClick = {
                            onSelectKnownPlace(if (selectedKnownPlaceId == place.id) null else place.id)
                            openFilter = null
                        }
                    )
                }
            }

            val selectedPlace = knownPlaces.firstOrNull { it.id == selectedKnownPlaceId }
            val typeLabel = listOfNotNull(selectedFilter?.label, selectedPlace?.let { "@" + it.name.uppercase() })
                .joinToString(" · ").ifEmpty { "ALL TYPES" }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = KistSpacing.screenPad),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterKey(
                        label = selectedSpace?.code ?: "ALL SPACES",
                        dotColor = selectedSpace?.let { Color(it.colorHex) },
                        active = selectedSpace != null,
                        open = openFilter == DockFilter.SPACES,
                        onClick = { openFilter = if (openFilter == DockFilter.SPACES) null else DockFilter.SPACES },
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    FilterKey(
                        label = typeLabel,
                        dotColor = null,
                        active = selectedFilter != null || selectedPlace != null,
                        open = openFilter == DockFilter.TYPES,
                        onClick = { openFilter = if (openFilter == DockFilter.TYPES) null else DockFilter.TYPES },
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                if (onToggleMapView != null) ListMapSwitch(isMapView = isMapView, onToggle = onToggleMapView)
            }

            Row(
                modifier = Modifier.padding(horizontal = KistSpacing.screenPad),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VaultSearchField(
                    query = searchQuery,
                    onQueryChange = onSearchQueryChange,
                    onFocusChanged = { isSearchFocused = it },
                    onSearchSubmit = dismissKeyboard,
                    modifier = Modifier.weight(1f)
                )
                SearchModeKey(mode = searchMode, onClick = { onSearchModeChange(searchMode.next()) })
            }
        }
    }

    if (showCreateSpaceDialog) {
        SpaceEditorDialog(
            existing = null,
            onSave = { name, description, colorHex ->
                showCreateSpaceDialog = false
                onCreateSpace(name, description, colorHex)
            },
            onDelete = null,
            onDismiss = { showCreateSpaceDialog = false }
        )
    }

    editingSpace?.let { space ->
        SpaceEditorDialog(
            existing = space,
            onSave = { name, description, colorHex ->
                editingSpace = null
                onUpdateSpace(space.id, name, description, colorHex)
            },
            onDelete = if (space.code == SpaceTagging.INBOX_CODE) {
                null
            } else {
                {
                    editingSpace = null
                    onDeleteSpace(space.id)
                }
            },
            onDismiss = { editingSpace = null }
        )
    }
}

@Composable
private fun SpaceFilterChip(
    label: String,
    dotColor: Color?,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalKistColors.current
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(4.dp),
        color = if (selected) colors.find else colors.card,
        border = BorderStroke(1.dp, if (selected) colors.find else colors.border)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(RoundedCornerShape(1.5.dp))
                        .background(dotColor)
                )
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (selected) colors.onKey else colors.muted
            )
        }
    }
}

/** Hybrid FTS + vector search box, docked at the bottom of the Vault. */
@Composable
private fun VaultSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    onSearchSubmit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.recessed)
            .border(1.dp, if (query.isNotEmpty()) colors.find else colors.border, RoundedCornerShape(8.dp))
            .heightIn(min = 46.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AskGlyph(color = colors.find, size = 16.dp)
        Box(modifier = Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(
                    text = "Search archive...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.ink),
                cursorBrush = SolidColor(colors.find),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { onFocusChanged(it.isFocused) }
            )
        }
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .semantics { contentDescription = "Clear search" }
                    .clickable { onQueryChange("") },
                contentAlignment = Alignment.Center
            ) {
                CloseGlyph(color = colors.muted, size = 12.dp)
            }
        }
    }
}

/**
 * One key that cycles the search index like a mode button on a sampler: MIX (words + meaning fused),
 * FTS (exact words) and VEC (meaning only). Three LEDs show the position; yellow because it is a find control.
 */
@Composable
private fun SearchModeKey(mode: SearchMode, onClick: () -> Unit) {
    val colors = LocalKistColors.current
    Column(
        modifier = Modifier
            .width(64.dp)
            .height(46.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)
    ) {
        Text(
            text = mode.label,
            style = MaterialTheme.typography.labelMedium,
            color = colors.ink,
            fontWeight = FontWeight.Bold
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            SearchMode.entries.forEach { m ->
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(if (m == mode) colors.find else colors.border)
                )
            }
        }
    }
}

private enum class DockFilter { SPACES, TYPES }

/**
 * Filter key in the Vault dock: reads off the current pick (`ALL SPACES`, `■ TRIPS`, `RECEIPTS · @HOME`) and
 * folds its chips out above the dock. Yellow while a filter is set, because it narrows what you find.
 */
@Composable
private fun FilterKey(
    label: String,
    dotColor: Color?,
    active: Boolean,
    open: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    val ink = if (active) colors.onKey else colors.ink
    Row(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) colors.find else colors.card)
            .border(1.dp, if (active || open) colors.find else colors.border, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (dotColor != null) {
            Box(Modifier.size(6.dp).clip(RoundedCornerShape(1.5.dp)).background(dotColor))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        Text(text = if (open) "▴" else "▾", style = MaterialTheme.typography.labelSmall, color = ink)
    }
}

/** LIST / MAP slide switch: the lit half is the view that is showing; one tap flips it. */
@Composable
private fun ListMapSwitch(isMapView: Boolean, onToggle: () -> Unit) {
    val colors = LocalKistColors.current
    Row(
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
            .semantics { contentDescription = if (isMapView) "Show list" else "Show map" }
            .clickable(onClick = onToggle)
    ) {
        listOf("LIST" to !isMapView, "MAP" to isMapView).forEach { (label, lit) ->
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(52.dp)
                    .background(if (lit) colors.find else Color.Transparent),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (lit) colors.onKey else colors.muted
                )
            }
        }
    }
}

@Composable
private fun RankingHeader(hitCount: Int) {
    val colors = LocalKistColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "$hitCount ${if (hitCount == 1) "HIT" else "HITS"}",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = colors.ink
        )
        Text(
            text = "RANKED BY RELEVANCE",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted
        )
    }
}

@Composable
private fun VaultEmptyState(text: String) {
    val colors = LocalKistColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )
    }
}
