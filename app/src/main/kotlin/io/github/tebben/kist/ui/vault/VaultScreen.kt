package io.github.tebben.kist.ui.vault

import io.github.tebben.kist.ui.components.reelBucketFor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.CompositionLocalProvider
import io.github.tebben.kist.ui.components.LocalSearchRank
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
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
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.KnownPlace
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.ui.components.AskGlyph
import io.github.tebben.kist.ui.components.CloseGlyph
import io.github.tebben.kist.ui.components.MemoryCardView
import io.github.tebben.kist.ui.components.Op1DayTrackBar
import io.github.tebben.kist.ui.components.Op1OledTextField
import io.github.tebben.kist.ui.components.Op1OledTile
import io.github.tebben.kist.ui.components.Op1PillKey
import io.github.tebben.kist.ui.components.Op1SeamWidth
import io.github.tebben.kist.ui.components.Op1TileCorner
import io.github.tebben.kist.ui.components.ScrollDetentEffect
import io.github.tebben.kist.ui.components.op1Palette
import io.github.tebben.kist.ui.components.op1ReelBackground
import io.github.tebben.kist.ui.components.op1TopCatchlight
import io.github.tebben.kist.ui.components.registerComposerTouchZone
import io.github.tebben.kist.ui.components.rememberKeyboardDismiss
import io.github.tebben.kist.ui.components.rememberKistHaptics
import io.github.tebben.kist.ui.components.rememberScrollToDismissConnection
import io.github.tebben.kist.ui.theme.KistSpacing
import io.github.tebben.kist.ui.theme.LocalKistColors
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalFoundationApi::class)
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
    /** LIST, MAP (ADR 0017) or DATES: the map and the dates show the same filters and search. */
    view: VaultView = VaultView.LIST,
    onSelectView: ((VaultView) -> Unit)? = null,
    mapPane: (@Composable (Modifier) -> Unit)? = null,
    datesPane: (@Composable (Modifier) -> Unit)? = null,
    /** Reports 0..1 scroll progress so the right aluminum tape rail playhead tracks Vault scrolling live. */
    onScrollProgressChange: (Float) -> Unit = {},
    /** True while debounce + hybrid FTS/Vector/Photo search is actively running. */
    isSearchInProgress: Boolean = false,
    /** Incremented when tapping the already-active Vault tab to smoothly glide back to top. */
    scrollToTopSignal: Int = 0
) {
    val colors = LocalKistColors.current
    val haptics = rememberKistHaptics()
    ScrollDetentEffect(listState, haptics)
    var showCreateSpaceDialog by remember { mutableStateOf(false) }
    var editingSpace by remember { mutableStateOf<Space?>(null) }
    // The dock shows two filter keys; the chips of one of them fold out above the keys while it is open.
    var openFilter by remember { mutableStateOf<DockFilter?>(null) }
    val isMapView = view == VaultView.MAP
    val selectedSpace = spaces.firstOrNull { it.id == selectedSpaceId }
    val dismissKeyboard = rememberKeyboardDismiss()
    var isSearchFocused by remember { mutableStateOf(false) }
    val scrollDismissConnection = rememberScrollToDismissConnection(
        isInputFocused = { isSearchFocused },
        onDismiss = dismissKeyboard
    )

    val palette = op1Palette()
    Column(
        modifier = modifier.fillMaxSize().background(palette.seam),
        verticalArrangement = Arrangement.spacedBy(Op1SeamWidth)
    ) {

        val isSearching = searchQuery.isNotBlank()
        val leadingItems = if (memories.isNotEmpty() && searchRanks.isNotEmpty()) 1 else 0
        val currentMemoryCount by rememberUpdatedState(memories.size)
        val currentLimit by rememberUpdatedState(loadedLimit)
        val currentOnLoadMore by rememberUpdatedState(onLoadMore)
        LaunchedEffect(listState, leadingItems) {
            snapshotFlow {
                val info = listState.layoutInfo
                val lastCard = (info.visibleItemsInfo.lastOrNull()?.index ?: -1) - leadingItems
                val total = info.totalItemsCount
                val visibleCount = info.visibleItemsInfo.size
                val maxFirst = (total - visibleCount).coerceAtLeast(1)
                val firstSize = info.visibleItemsInfo.firstOrNull()?.size?.coerceAtLeast(1) ?: 1
                val exactFirst = listState.firstVisibleItemIndex +
                    (listState.firstVisibleItemScrollOffset.toFloat() / firstSize).coerceIn(0f, 1f)
                val progress = if (total <= visibleCount) 0f else (exactFirst / maxFirst).coerceIn(0f, 1f)
                lastCard to progress
            }
                .distinctUntilChanged()
                .collect { (lastCard, progress) ->
                    onScrollProgressChange(progress)
                    if (StreamPaging.shouldLoadMore(lastCard, currentMemoryCount, currentLimit)) currentOnLoadMore()
                }
        }
        LaunchedEffect(scrollToTopSignal) {
            if (scrollToTopSignal > 0 && !isMapView &&
                (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)
            ) {
                listState.animateScrollToItem(0)
            }
        }
        val today = KistClock.today()
        val vaultSections = remember(memories, searchRanks.isEmpty(), today) {
            if (searchRanks.isEmpty()) buildVaultSections(memories, today) else emptyList()
        }
        if (isMapView && mapPane != null) {
            mapPane(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(Op1TileCorner)))
        } else if (view == VaultView.DATES && datesPane != null) {
            datesPane(Modifier.weight(1f).fillMaxWidth().nestedScroll(scrollDismissConnection))
        } else LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(Op1TileCorner))
                .op1ReelBackground(palette)
                .nestedScroll(scrollDismissConnection),
            contentPadding = PaddingValues(0.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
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
                stickyHeader(key = "ranking_header", contentType = "header") {
                    RankingHeader(hitCount = memories.size)
                }
                items(memories, key = { it.raw.id }, contentType = { it.raw.kind }) { record ->
                    val rank = searchRanks[record.raw.id]
                    CompositionLocalProvider(LocalSearchRank provides rank) {
                        MemoryCardView(
                            record = record,
                            mediaFile = resolveMediaFile(record.raw.mediaRelPath),
                            showTags = true,
                            onClick = {
                                haptics.tick()
                                onSelectMemory(record)
                            },
                            onOpenMedia = {
                                haptics.tick()
                                onOpenMedia(record)
                            }
                        )
                    }
                }
            } else {
                vaultSections.forEach { section ->
                    stickyHeader(key = "vhdr-${section.key}", contentType = "header") {
                        Op1DayTrackBar(
                            title = section.title,
                            trailing = section.trailing,
                            accentTrailing = section.live,
                            accentColor = colors.find
                        )
                    }
                    items(section.records, key = { it.raw.id }, contentType = { it.raw.kind }) { record ->
                        MemoryCardView(
                            record = record,
                            mediaFile = resolveMediaFile(record.raw.mediaRelPath),
                            showTags = true,
                            onClick = {
                                haptics.tick()
                                onSelectMemory(record)
                            },
                            onOpenMedia = {
                                haptics.tick()
                                onOpenMedia(record)
                            }
                        )
                    }
                }
            }
        }

        // Unibody Vault dock: filter chip tray folds out smoothly directly above the modular 1.5.dp seam tiles.
        val isLightTile = palette.tileFlat.luminance() > 0.5f
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
            verticalArrangement = Arrangement.spacedBy(Op1SeamWidth)
        ) {
            if (openFilter == DockFilter.SPACES) Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Op1TileCorner))
                    .background(palette.tileFlat)
                    .op1TopCatchlight(isLightTile)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SpaceFilterChip(
                    label = "ALL",
                    dotColor = null,
                    selected = selectedSpaceId == null,
                    onClick = { haptics.tick(); onSelectSpace(null); openFilter = null }
                )
                spaces.forEach { space ->
                    SpaceFilterChip(
                        label = space.code,
                        dotColor = Color(space.colorHex),
                        selected = selectedSpaceId == space.id,
                        onClick = { haptics.tick(); onSelectSpace(space.id); openFilter = null }
                    )
                }
                if (selectedSpace != null) {
                    SpaceFilterChip(
                        label = "EDIT ${selectedSpace.code}",
                        dotColor = null,
                        selected = false,
                        accentInk = palette.ink,
                        onClick = { haptics.keyPress(); editingSpace = selectedSpace }
                    )
                }
                SpaceFilterChip(
                    label = "+ SPACE",
                    dotColor = null,
                    selected = false,
                    accentInk = colors.signal,
                    onClick = { haptics.keyPress(); showCreateSpaceDialog = true }
                )
            }

            if (openFilter == DockFilter.VIEW && onSelectView != null) Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Op1TileCorner))
                    .background(palette.tileFlat)
                    .op1TopCatchlight(isLightTile)
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VaultView.entries.forEach { option ->
                    SpaceFilterChip(
                        label = option.label,
                        dotColor = null,
                        selected = option == view,
                        onClick = {
                            haptics.tick()
                            onSelectView(option)
                            openFilter = null
                        }
                    )
                }
            }

            if (openFilter == DockFilter.TYPES) Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Op1TileCorner))
                    .background(palette.tileFlat)
                    .op1TopCatchlight(isLightTile)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VaultFilter.entries.forEach { filter ->
                    SpaceFilterChip(
                        label = filter.label,
                        dotColor = null,
                        selected = selectedFilter == filter,
                        onClick = {
                            haptics.tick()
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
                            haptics.tick()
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
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Op1SeamWidth),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterKey(
                    label = selectedSpace?.code ?: "ALL SPACES",
                    dotColor = selectedSpace?.let { Color(it.colorHex) },
                    active = selectedSpace != null,
                    open = openFilter == DockFilter.SPACES,
                    onClick = { openFilter = if (openFilter == DockFilter.SPACES) null else DockFilter.SPACES },
                    modifier = Modifier.weight(1f)
                )
                FilterKey(
                    label = typeLabel,
                    dotColor = null,
                    active = selectedFilter != null || selectedPlace != null,
                    open = openFilter == DockFilter.TYPES,
                    onClick = { openFilter = if (openFilter == DockFilter.TYPES) null else DockFilter.TYPES },
                    modifier = Modifier.weight(1f)
                )
                if (onSelectView != null) {
                    ViewKey(
                        view = view,
                        open = openFilter == DockFilter.VIEW,
                        onClick = { openFilter = if (openFilter == DockFilter.VIEW) null else DockFilter.VIEW }
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .registerComposerTouchZone(),
                horizontalArrangement = Arrangement.spacedBy(Op1SeamWidth),
                verticalAlignment = Alignment.CenterVertically
            ) {
                VaultSearchField(
                    query = searchQuery,
                    searchMode = searchMode,
                    isSearchInProgress = isSearchInProgress,
                    onQueryChange = onSearchQueryChange,
                    onFocusChanged = { isSearchFocused = it },
                    onSearchSubmit = dismissKeyboard,
                    modifier = Modifier.weight(1f)
                )
                SearchModeKey(
                    mode = searchMode,
                    onClick = { onSearchModeChange(searchMode.next()) }
                )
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
internal fun SpaceFilterChip(
    label: String,
    dotColor: Color?,
    selected: Boolean,
    onClick: () -> Unit,
    accentInk: Color? = null
) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    val isLight = palette.tileFlat.luminance() > 0.5f
    val shape = RoundedCornerShape(3.dp)
    val bg = when {
        selected -> colors.find
        else -> palette.mediaWell
    }
    val borderColor = when {
        selected -> colors.find
        accentInk != null -> accentInk.copy(alpha = 0.55f)
        else -> palette.seam.copy(alpha = if (isLight) 0.24f else 0.72f)
    }
    Row(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (dotColor != null) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(if (selected) colors.onKey else dotColor)
            )
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = when {
                selected -> colors.onKey
                accentInk != null -> accentInk
                else -> palette.inkMuted
            }
        )
    }
}

/** Hybrid FTS + vector OLED search window inside the OP-1 Vault deck. */
@Composable
internal fun VaultSearchField(
    query: String,
    searchMode: SearchMode,
    isSearchInProgress: Boolean,
    onQueryChange: (String) -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    onSearchSubmit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    val haptics = rememberKistHaptics()
    Op1OledTile(
        accentColor = colors.find,
        busy = isSearchInProgress,
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AskGlyph(color = colors.find, size = 15.dp)
            Box(modifier = Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(
                        text = "Search archive (${searchMode.label})...",
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                        color = colors.displayMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Op1OledTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    cursorColor = colors.find,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.displayInk, fontSize = 13.5.sp),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
                    onFocusChanged = onFocusChanged,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (isSearchInProgress) {
                Text(
                    text = "FIND…",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, letterSpacing = 0.6.sp),
                    color = colors.find,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
            if (query.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .semantics { contentDescription = "Clear search" }
                        .clickable {
                            haptics.tick()
                            onQueryChange("")
                        },
                    contentAlignment = Alignment.Center
                ) {
                    CloseGlyph(color = colors.displayMuted, size = 12.dp)
                }
            }
        }
    }
}

/**
 * One neumorphic key cycling MIX / FTS / VEC with three pinpoint LEDs and a mechanical detent haptic.
 */
@Composable
internal fun SearchModeKey(mode: SearchMode, onClick: () -> Unit) {
    val colors = LocalKistColors.current
    Op1PillKey(
        onClick = onClick,
        height = 48.dp,
        pillHeight = 36.dp,
        onHaptic = { it.navSwitch() },
        modifier = Modifier.width(72.dp)
    ) { ink ->
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = mode.label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = ink,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                SearchMode.entries.forEach { m ->
                    Box(
                        modifier = Modifier
                            .size(4.5.dp)
                            .clip(RoundedCornerShape(1.5.dp))
                            .background(if (m == mode) colors.find else ink.copy(alpha = 0.24f))
                    )
                }
            }
        }
    }
}

private enum class DockFilter { SPACES, TYPES, VIEW }

/**
 * Filter pill in the OP-1 Vault deck: folds its chips out above the aluminum bezel.
 */
@Composable
internal fun FilterKey(
    label: String,
    dotColor: Color?,
    active: Boolean,
    open: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    Op1PillKey(
        onClick = onClick,
        dotColor = dotColor ?: if (active || open) colors.find else null,
        dotBright = active || open,
        height = 40.dp,
        pillHeight = 30.dp,
        onHaptic = { it.tick() },
        modifier = modifier
    ) { ink ->
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            fontWeight = FontWeight.Bold,
            color = if (active) colors.find else ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        Text(text = if (open) "▴" else "▾", style = MaterialTheme.typography.labelSmall, color = ink)
    }
}

@Composable
private fun RankingHeader(hitCount: Int) {
    val colors = LocalKistColors.current
    Op1DayTrackBar(
        title = "$hitCount ${if (hitCount == 1) "HIT" else "HITS"}",
        trailing = "RANKED",
        accentTrailing = true,
        accentColor = colors.find
    )
}

@Composable
internal fun VaultEmptyState(text: String) {
    val palette = op1Palette()
    val isLight = palette.tileFlat.luminance() > 0.5f
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.seam)
            .padding(bottom = Op1SeamWidth)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Op1TileCorner))
                .background(palette.tileAlt)
                .op1TopCatchlight(isLight)
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.inkMuted
            )
        }
    }
}

private data class VaultReelSection(
    val key: String,
    val title: String,
    val trailing: String,
    val live: Boolean,
    val records: List<MemoryRecord>
)

private fun buildVaultSections(memories: List<MemoryRecord>, today: LocalDate): List<VaultReelSection> {
    if (memories.isEmpty()) return emptyList()
    data class Bucket(val key: String, val title: String, val live: Boolean, val records: MutableList<MemoryRecord> = mutableListOf())
    val buckets = linkedMapOf<String, Bucket>()
    memories.forEach { rec ->
        val day = runCatching { LocalDate.parse(rec.raw.capturedDate) }.getOrNull()
        val (k, title, live) = reelBucketFor(day, today)
        buckets.getOrPut(k) { Bucket(k, title, live) }.records.add(rec)
    }
    return buckets.values.map { bucket ->
        // No slot counts or LIVE REEL on day bars: they carried no meaning and competed with the memories.
        val trailing = ""
        VaultReelSection(
            key = bucket.key,
            title = bucket.title,
            trailing = trailing,
            live = bucket.live,
            records = bucket.records
        )
    }
}
