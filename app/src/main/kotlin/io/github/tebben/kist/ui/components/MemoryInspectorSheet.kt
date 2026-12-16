package io.github.tebben.kist.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.model.DuplicateMatch
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.ui.theme.LocalKistColors
import java.io.File
import java.time.LocalDate

/**
 * Raw vs. Derived inspector. Edits are stored as a separate user overlay ([onEditText]); the original
 * capture stays visible in the raw layer. Saving the original text again reverts the edit.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryInspectorSheet(
    record: MemoryRecord,
    spaces: List<Space>,
    mediaFile: File?,
    onAssignSpace: (Long) -> Unit,
    onEditText: (String) -> Unit,
    onDeleteMemory: () -> Unit,
    onOpenMedia: () -> Unit,
    onDismiss: () -> Unit,
    duplicates: List<DuplicateMatch> = emptyList(),
    onSetMediaType: (MediaType?) -> Unit = {},
    onOpenMemory: (MemoryRecord) -> Unit = {},
    onAddToCalendar: (EventDate) -> Unit = {}
) {
    val colors = LocalKistColors.current
    var isEditing by remember(record.raw.id) { mutableStateOf(false) }
    var confirmDelete by remember(record.raw.id) { mutableStateOf(false) }

    // Open fully expanded: with a half-height resting state, an upward drag first moved the sheet and
    // then handed over to the inner scroll mid-gesture, which made the drawer jump. Now one drag
    // scrolls the content, and a downward drag at the top of the content closes the sheet.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.canvas,
        contentColor = colors.ink
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${record.raw.code} · INSPECTOR",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.ink,
                    fontWeight = FontWeight.Bold
                )
                SpaceInlineMarker(record.space)
            }

            RawLayerCard(record, mediaFile, onOpenMedia)
            if (isEditing) {
                EditTextCard(
                    initialText = record.raw.text,
                    onSave = { text ->
                        isEditing = false
                        onEditText(text)
                    },
                    onCancel = { isEditing = false }
                )
            } else if (record.raw.isEdited) {
                UserEditCard(record, onRevert = { onEditText(record.raw.rawText) })
            }
            if (duplicates.isNotEmpty()) DuplicatesCard(duplicates, onOpenMemory)
            DerivedLayerCard(record)
            if (MediaType.choicesFor(record.raw.kind).isNotEmpty()) MediaTypeCard(record, onSetMediaType)
            val upcoming = EventDate.upcoming(record.derived.eventDates, LocalDate.now())
            if (upcoming.isNotEmpty()) UpcomingDatesCard(upcoming, onAddToCalendar)
            AssignSpaceCard(record, spaces, onAssignSpace)

            if (!isEditing) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    FieldTextAction(label = "EDIT TEXT", color = colors.ink, onClick = { isEditing = true })
                    FieldTextAction(label = "DELETE MEMORY", color = colors.signal, onClick = { confirmDelete = true })
                }
            }
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = "Delete ${record.raw.code}?",
            message = "Removes the note, any attached image, and its search index from this " +
                "device. This cannot be undone.",
            confirmLabel = "DELETE",
            onConfirm = {
                confirmDelete = false
                onDeleteMemory()
            },
            onDismiss = { confirmDelete = false }
        )
    }
}

@Composable
private fun InspectorCard(content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalKistColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = content
    )
}

@Composable
private fun CardTitle(text: String, color: Color) {
    Text(text = text, style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.Bold)
}

@Composable
private fun RawLayerCard(record: MemoryRecord, mediaFile: File?, onOpenMedia: () -> Unit) {
    val colors = LocalKistColors.current
    InspectorCard {
        CardTitle(
            text = if (record.raw.isEdited) "RAW LAYER (ORIGINAL CAPTURE)" else "RAW LAYER (IMMUTABLE SOURCE)",
            color = colors.ledGreen
        )
        if (mediaFile != null && record.raw.kind == MemoryKind.FILE) {
            Text(
                text = "OPEN ${record.raw.mediaExtension?.uppercase() ?: "FILE"} IN VIEWER APP ↗",
                style = MaterialTheme.typography.labelSmall,
                color = colors.ink,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable(onClick = onOpenMedia)
            )
        } else if (mediaFile != null) {
            LocalMemoryThumbnail(
                file = mediaFile,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onOpenMedia)
            )
            Text(
                text = "TAP IMAGE FOR FULL RESOLUTION ↗",
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted
            )
        }
        Text(
            text = record.raw.rawText,
            style = MaterialTheme.typography.bodyMedium,
            color = if (record.raw.isEdited) colors.muted else colors.ink
        )
        Text(
            text = "CAPTURED: ${record.raw.capturedDate} ${record.raw.capturedTime}",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted
        )
        record.raw.exifLocation?.let { loc ->
            Text(text = "EXIF: $loc", style = MaterialTheme.typography.labelSmall, color = colors.muted)
        }
        record.raw.mediaName?.let { name ->
            Text(text = "FILE: $name", style = MaterialTheme.typography.labelSmall, color = colors.muted)
        }
        Text(
            text = "ASSET: ${record.raw.mediaRelPath ?: "text-only"}",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted
        )
    }
}

@Composable
private fun UserEditCard(record: MemoryRecord, onRevert: () -> Unit) {
    val colors = LocalKistColors.current
    InspectorCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CardTitle(text = "USER EDIT", color = colors.ink)
            FieldTextAction(label = "REVERT", onClick = onRevert)
        }
        Text(text = record.raw.text, style = MaterialTheme.typography.bodyMedium, color = colors.ink)
        record.raw.editedAtIso?.let { iso ->
            Text(
                text = "EDITED: ${iso.replace('T', ' ').take(16)}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted
            )
        }
    }
}

@Composable
private fun EditTextCard(initialText: String, onSave: (String) -> Unit, onCancel: () -> Unit) {
    val colors = LocalKistColors.current
    var text by remember { mutableStateOf(initialText) }
    InspectorCard {
        CardTitle(text = "EDIT TEXT (ORIGINAL IS KEPT)", color = colors.ink)
        FieldTextInput(value = text, onValueChange = { text = it }, placeholder = "Memory text", minLines = 3)
        FieldDialogActions(
            confirmLabel = "SAVE",
            confirmEnabled = text.isNotBlank() && text.trim() != initialText,
            onConfirm = { onSave(text) },
            onDismiss = onCancel
        )
    }
}

@Composable
private fun DerivedLayerCard(record: MemoryRecord) {
    val colors = LocalKistColors.current
    InspectorCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CardTitle(text = "DERIVED INDEX LAYER (RE-INDEXABLE)", color = colors.signal)
            if (record.derived.isSpaceUserLocked) {
                Text(text = "SPACE LOCKED", style = MaterialTheme.typography.labelSmall, color = colors.muted)
            }
        }
        record.derived.mediaType?.let { type ->
            Text(
                text = "DETECTED TYPE: ${type.label}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.ink,
                fontWeight = FontWeight.Bold
            )
        }
        record.derived.ocrText?.let { ocr ->
            Text(text = "OCR: $ocr", style = MaterialTheme.typography.labelSmall, color = colors.ink)
        }
        record.derived.summary?.let { summary ->
            Text(text = "Summary: $summary", style = MaterialTheme.typography.bodyMedium, color = colors.ink)
        }
        record.derived.structuredFacts?.let { facts ->
            Text(text = "Facts: $facts", style = MaterialTheme.typography.labelSmall, color = colors.muted)
        }
        if (record.derived.tags.isNotEmpty()) {
            TagRow(record.derived.tags)
        }
        Text(
            text = "PIPELINE v${record.derived.pipelineVersion} · ${record.derived.modelId}",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted
        )
    }
}

/** Lets the user correct the detected type; the pick lives in an overlay and survives re-indexing. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MediaTypeCard(record: MemoryRecord, onSetMediaType: (MediaType?) -> Unit) {
    val colors = LocalKistColors.current
    val userType = record.raw.userMediaType
    InspectorCard {
        CardTitle(
            text = if (userType != null) "TYPE · SET BY YOU" else "TYPE · DETECTED (TAP TO CORRECT)",
            color = colors.muted
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            InspectorChip(label = "AUTO", selected = userType == null, onClick = { onSetMediaType(null) })
            MediaType.choicesFor(record.raw.kind).forEach { type ->
                InspectorChip(
                    label = type.label,
                    selected = record.mediaType == type,
                    onClick = { if (userType != type) onSetMediaType(type) }
                )
            }
        }
    }
}

/** Future dates mentioned in the memory, each handed to the calendar app on tap (no calendar permission). */
@Composable
private fun UpcomingDatesCard(dates: List<EventDate>, onAddToCalendar: (EventDate) -> Unit) {
    val colors = LocalKistColors.current
    InspectorCard {
        CardTitle(text = "UPCOMING DATES", color = colors.muted)
        dates.forEach { date ->
            Text(
                text = "${date.label} · ADD TO CALENDAR ↗",
                style = MaterialTheme.typography.labelSmall,
                color = colors.ink,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable { onAddToCalendar(date) }
            )
        }
    }
}

/** Hint only: Kist never merges or deletes duplicates by itself. */
@Composable
private fun DuplicatesCard(duplicates: List<DuplicateMatch>, onOpenMemory: (MemoryRecord) -> Unit) {
    val colors = LocalKistColors.current
    InspectorCard {
        CardTitle(text = "POSSIBLE DUPLICATE", color = colors.signal)
        duplicates.forEach { match ->
            Text(
                text = "${match.record.raw.code} · ${match.record.raw.capturedDate} · ${match.reason.label} ↗",
                style = MaterialTheme.typography.labelSmall,
                color = colors.ink,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable { onOpenMemory(match.record) }
            )
        }
    }
}

@Composable
private fun InspectorChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalKistColors.current
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(7.dp),
        color = if (selected) colors.chipActiveBg else colors.recessed,
        border = BorderStroke(1.dp, if (selected) colors.chipActiveBg else colors.border)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = if (selected) colors.chipActiveInk else colors.ink,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssignSpaceCard(record: MemoryRecord, spaces: List<Space>, onAssignSpace: (Long) -> Unit) {
    val colors = LocalKistColors.current
    InspectorCard {
        CardTitle(text = "ASSIGN SPACE", color = colors.muted)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            spaces.forEach { space ->
                val selected = space.id == record.space.id
                Surface(
                    modifier = Modifier.clickable { onAssignSpace(space.id) },
                    shape = RoundedCornerShape(7.dp),
                    color = if (selected) colors.chipActiveBg else colors.recessed,
                    border = BorderStroke(1.dp, if (selected) colors.chipActiveBg else colors.border)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(RoundedCornerShape(1.5.dp))
                                .background(Color(space.colorHex))
                        )
                        Text(
                            text = space.name,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) colors.chipActiveInk else colors.ink
                        )
                    }
                }
            }
        }
    }
}
