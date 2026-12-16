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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.core.model.VaultFilter
import io.github.tebben.kist.core.engine.SpaceTagging
import io.github.tebben.kist.ui.components.AskGlyph
import io.github.tebben.kist.ui.components.CloseGlyph
import io.github.tebben.kist.ui.components.KistMarkTile
import io.github.tebben.kist.ui.components.LocalEngineStatusPill
import io.github.tebben.kist.ui.components.MemoryCardView
import io.github.tebben.kist.ui.theme.KistSpacing
import io.github.tebben.kist.ui.theme.LocalKistColors
import java.io.File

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
    modifier: Modifier = Modifier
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
                        text = "${memories.size}",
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

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = KistSpacing.screenPad, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Hybrid FTS + Vector Search Box
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .background(colors.recessed)
                    .border(1.dp, colors.border, RoundedCornerShape(9.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AskGlyph(color = colors.muted, size = 16.dp)
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Search archive...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.muted
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.ink),
                        cursorBrush = SolidColor(colors.signal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clickable { onSearchQueryChange("") },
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

            // Dynamic Space Filter Chips + "+ SPACE" button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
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
                    .horizontalScroll(rememberScrollState()),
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
        }

        if (memories.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = KistSpacing.screenPad, vertical = 12.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.card)
                    .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No matching memories in your local archive.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = KistSpacing.screenPad,
                    end = KistSpacing.screenPad,
                    bottom = 14.dp
                ),
                verticalArrangement = Arrangement.spacedBy(KistSpacing.cardGap)
            ) {
                items(memories, key = { it.raw.id }) { record ->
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
