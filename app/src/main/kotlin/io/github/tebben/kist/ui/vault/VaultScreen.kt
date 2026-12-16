package io.github.tebben.kist.ui.vault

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
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.engine.SpaceTagging
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.SearchRank
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.core.model.StreamPaging
import io.github.tebben.kist.core.model.VaultFilter
import io.github.tebben.kist.ui.components.AskGlyph
import io.github.tebben.kist.ui.components.CloseGlyph
import io.github.tebben.kist.ui.components.KistMarkTile
import io.github.tebben.kist.ui.components.LocalEngineStatusPill
import io.github.tebben.kist.ui.components.MemoryCardView
import io.github.tebben.kist.ui.theme.KistSpacing
import io.github.tebben.kist.ui.theme.LocalKistColors
import java.io.File
import kotlin.math.roundToInt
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
    totalMemoryCount: Int? = null
) {
    val colors = LocalKistColors.current
    var showCreateSpaceDialog by remember { mutableStateOf(false) }
    var editingSpace by remember { mutableStateOf<Space?>(null) }
    val selectedSpace = spaces.firstOrNull { it.id == selectedSpaceId }

    Column(modifier = modifier.fillMaxSize().background(colors.canvas)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = KistSpacing.screenPad, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KistMarkTile(borderColor = colors.border)
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "vault",
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.ink
                    )
                    Text(
                        text = vaultCountLabel(
                            shown = memories.size,
                            total = totalMemoryCount,
                            browsingAll = searchQuery.isBlank() && selectedSpaceId == null && selectedFilter == null,
                            hasMore = StreamPaging.hasMore(memories.size, loadedLimit)
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.muted,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }
            }
            LocalEngineStatusPill(
                label = enginePillLabel,
                isDownloading = isEngineDownloading,
                isLoaded = hasActiveEngine,
                onClick = onOpenEngine
            )
        }
        HorizontalDivider(thickness = 1.dp, color = colors.border)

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
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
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
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (rank != null) SearchRankStrip(rank)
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
        HorizontalDivider(thickness = 1.dp, color = colors.border)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.card)
                .padding(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Dynamic Space Filter Chips + "+ SPACE" button
            Row(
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
                    onClick = { onSelectSpace(null) }
                )
                spaces.forEach { space ->
                    SpaceFilterChip(
                        label = space.code,
                        dotColor = Color(space.colorHex),
                        selected = selectedSpaceId == space.id,
                        onClick = { onSelectSpace(space.id) }
                    )
                }
                if (selectedSpace != null) {
                    Surface(
                        modifier = Modifier.clickable { editingSpace = selectedSpace },
                        shape = RoundedCornerShape(7.dp),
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
                    shape = RoundedCornerShape(7.dp),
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
            Row(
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
                        onClick = { onSelectFilter(if (selectedFilter == filter) null else filter) }
                    )
                }
            }

            VaultSearchField(
                query = searchQuery,
                onQueryChange = onSearchQueryChange,
                modifier = Modifier.padding(horizontal = KistSpacing.screenPad)
            )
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
        shape = RoundedCornerShape(7.dp),
        color = if (selected) colors.chipActiveBg else colors.card,
        border = BorderStroke(1.dp, if (selected) colors.chipActiveBg else colors.border)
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
                color = if (selected) colors.chipActiveInk else colors.muted
            )
        }
    }
}

/** Hybrid FTS + vector search box, docked at the bottom of the Vault. */
@Composable
private fun VaultSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    val focusManager = LocalFocusManager.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(colors.recessed)
            .border(1.dp, if (query.isNotEmpty()) colors.muted else colors.border, RoundedCornerShape(9.dp))
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AskGlyph(color = colors.muted, size = 16.dp)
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
                cursorBrush = SolidColor(colors.signal),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clickable { onQueryChange("") },
                contentAlignment = Alignment.Center
            ) {
                CloseGlyph(color = colors.muted, size = 12.dp)
            }
        }
        Surface(
            shape = RoundedCornerShape(5.dp),
            color = colors.card,
            border = BorderStroke(1.dp, colors.border)
        ) {
            Text(
                text = "FTS + VEC",
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
            )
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

/**
 * Rank readout above a search hit: position, a segmented relevance meter, the score with a decimal
 * comma, and which index found it (FTS = words, VEC = meaning).
 */
@Composable
private fun SearchRankStrip(rank: SearchRank) {
    val colors = LocalKistColors.current
    val lit = (rank.relevance * RANK_METER_SEGMENTS).roundToInt().coerceIn(1, RANK_METER_SEGMENTS)
    val accent = if (rank.position == 1) colors.signal else colors.ink
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "#" + rank.position.toString().padStart(2, '0'),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = accent
        )
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            repeat(RANK_METER_SEGMENTS) { index ->
                Box(
                    modifier = Modifier
                        .size(width = 5.dp, height = 9.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(if (index < lit) accent else colors.border)
                )
            }
        }
        Text(
            text = formatRelevance(rank.relevance),
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted
        )
        Spacer(Modifier.weight(1f))
        MatchSourceTag(label = "FTS", active = rank.keywordMatch)
        MatchSourceTag(label = "VEC", active = rank.semanticScore != null)
    }
}

@Composable
private fun MatchSourceTag(label: String, active: Boolean) {
    val colors = LocalKistColors.current
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = if (active) colors.ink else colors.border,
        modifier = Modifier
            .border(1.dp, if (active) colors.muted else colors.border, RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp)
    )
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

/** Header count: the vault total while browsing everything, else what is shown (`60+` while more pages remain). */
private fun vaultCountLabel(shown: Int, total: Int?, browsingAll: Boolean, hasMore: Boolean): String = when {
    browsingAll && total != null -> "${maxOf(total, shown)}"
    hasMore -> "$shown+"
    else -> "$shown"
}

/** `0.8234` -> `0,82` (European decimal comma). */
private fun formatRelevance(relevance: Double): String {
    val hundredths = (relevance.coerceIn(0.0, 1.0) * 100).roundToInt()
    return "${hundredths / 100},${(hundredths % 100).toString().padStart(2, '0')}"
}

private const val RANK_METER_SEGMENTS = 8
