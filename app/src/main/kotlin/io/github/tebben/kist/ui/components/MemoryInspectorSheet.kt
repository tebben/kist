package io.github.tebben.kist.ui.components

import io.github.tebben.kist.core.model.KistClock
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
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.platform.LocalContext
import io.github.tebben.kist.core.model.GeoMath
import io.github.tebben.kist.core.model.LocationSource
import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.ui.PlaceMapOpener
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.model.DuplicateMatch
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryMarkdown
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
    /** `(type, keepAsNote)`: a type, AUTO (`null, false`), or plain NOTE for a note (`null, true`). */
    onSetMediaType: (MediaType?, Boolean) -> Unit = { _, _ -> },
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

    val upcoming = EventDate.upcoming(record.derived.eventDates, KistClock.today())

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
                .padding(horizontal = 12.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            InspectorHeader(record)
            if (mediaFile != null && record.raw.kind != MemoryKind.FILE) {
                Box {
                    LocalMemoryThumbnail(
                        file = mediaFile,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .border(1.dp, colors.border, RoundedCornerShape(6.dp))
                            .clickable(onClick = onOpenMedia)
                    )
                    Text(
                        text = "FULL RES ↗",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.displayInk,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(colors.display.copy(alpha = 0.8f))
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }
            }

            if (mediaFile != null && record.raw.kind == MemoryKind.FILE) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.recessed)
                        .border(1.dp, colors.border, RoundedCornerShape(6.dp))
                        .clickable(onClick = onOpenMedia)
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    FileGlyph(color = colors.ink, size = 30.dp)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = record.raw.mediaName ?: mediaFile.name,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.ink,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Text(
                            text = "${record.raw.mediaExtension?.uppercase() ?: "FILE"} · ${formatKb(mediaFile.length())} · OPENS IN VIEWER APP",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.muted
                        )
                    }
                    Text("↗", style = MaterialTheme.typography.labelMedium, color = colors.ink, fontWeight = FontWeight.Bold)
                }
            }

            if (isEditing) {
                EditTextCard(
                    initialText = record.raw.text,
                    onSave = { text ->
                        isEditing = false
                        onEditText(text)
                    },
                    onCancel = { isEditing = false }
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val receiptFacts = record.derived.structuredFacts?.takeIf { record.mediaType == MediaType.RECEIPT }
                    val bodyStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 18.sp, lineHeight = 25.sp)
                    if (receiptFacts != null) {
                        Text(text = receiptFacts, style = bodyStyle, color = colors.ink)
                    } else {
                        // Markdown and plain line breaks rendered; links, phone numbers and dates are tappable.
                        MemoryText(text = record.raw.text, style = bodyStyle, color = colors.ink, onDateClick = onAddToCalendar)
                    }
                    if (record.raw.isEdited) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Led(color = colors.signal, size = 5.dp)
                            Text(
                                text = "EDITED ${record.raw.editedAtIso?.replace('T', ' ')?.take(16).orEmpty()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.muted
                            )
                            FieldTextAction(label = "REVERT", onClick = { onEditText(record.raw.rawText) })
                        }
                    }
                }
            }

            if (!isEditing) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val keyMod = Modifier.weight(1f).height(44.dp)
                    KeyCap(color = colors.signal, armed = false, onClick = { isEditing = true }, modifier = keyMod) { ink ->
                        Text("edit", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
                    }
                    if (mediaFile != null) {
                        KeyCap(color = colors.ink, armed = false, onClick = onOpenMedia, modifier = keyMod, showLed = false) { ink ->
                            Text("open ↗", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (upcoming.isNotEmpty()) {
                        KeyCap(color = colors.ledGreen, armed = false, onClick = { onAddToCalendar(upcoming.first()) }, modifier = keyMod) { ink ->
                            Text("+ cal", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
                        }
                    }
                    KeyCap(color = colors.danger, armed = false, onClick = { confirmDelete = true }, modifier = keyMod) { ink ->
                        Text("delete", style = MaterialTheme.typography.labelMedium, color = colors.danger, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (duplicates.isNotEmpty()) DuplicatesCard(duplicates, onOpenMemory)
            RawLayerCard(record, mediaFile, onOpenMedia)
            DerivedLayerCard(record)
            if (MediaType.choicesFor(record.raw.kind).isNotEmpty()) MediaTypeCard(record, onSetMediaType)
            AssignSpaceCard(record, spaces, onAssignSpace)
            if (upcoming.isNotEmpty()) UpcomingDatesCard(upcoming, onAddToCalendar)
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

/** Big slot number, type, capture stamp and Space: the memory's "patch" header. */
@Composable
private fun InspectorHeader(record: MemoryRecord) {
    val colors = LocalKistColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column {
            Text(text = "MEM", style = MaterialTheme.typography.labelSmall, color = colors.muted)
            val number = record.raw.code.substringAfterLast('·')
            Text(
                text = number,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = if (number.length <= 3) 40.sp else 32.sp,
                    lineHeight = 40.sp,
                    letterSpacing = (-1.5).sp
                ),
                color = colors.ink
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = listOfNotNull(
                    record.mediaType?.label ?: if (record.raw.kind == MemoryKind.FILE) "DOCUMENT" else "NOTE",
                    record.raw.mediaExtension?.uppercase()
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = colors.ink,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "${record.raw.capturedDate}  ${record.raw.capturedTime}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted
            )
        }
        SpaceInlineMarker(record.space)
    }
}

/**
 * Spec-sheet section: numbered mono header on a hairline (like a TE manual), contents as key/value rows.
 * No boxes; the hairline and the LED carry the structure.
 */
@Composable
private fun InspectorCard(content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalKistColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(width = 0.dp, color = Color.Transparent)
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
            content = content
        )
    }
}

private val SECTION_NUMBERS = mapOf(
    "SOURCE" to "01", "INDEX" to "02", "TYPE" to "03", "SPACE" to "04", "DATES" to "05", "DUPLICATE" to "!!", "EDIT" to "ED"
)

@Composable
private fun CardTitle(text: String, color: Color) {
    val colors = LocalKistColors.current
    val number = SECTION_NUMBERS.entries.firstOrNull { text.startsWith(it.key) }?.value
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (number != null) {
            Text(text = number, style = MaterialTheme.typography.labelSmall, color = colors.muted)
        }
        Led(color = color, size = 5.dp)
        Text(text = text, style = MaterialTheme.typography.labelSmall, color = colors.ink, fontWeight = FontWeight.Bold)
    }
}

/** Key/value line of a spec section: fixed mono key column, value wraps. */
@Composable
private fun SpecRow(key: String, value: String, valueMono: Boolean = true, valueColor: Color? = null) {
    val colors = LocalKistColors.current
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = key,
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
            modifier = Modifier.width(76.dp).padding(top = 2.dp)
        )
        Text(
            text = value,
            style = if (valueMono) MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium)
            else MaterialTheme.typography.bodyMedium,
            color = valueColor ?: colors.ink,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun RawLayerCard(record: MemoryRecord, mediaFile: File?, onOpenMedia: () -> Unit) {
    val colors = LocalKistColors.current
    InspectorCard {
        CardTitle(text = "SOURCE · IMMUTABLE", color = colors.ledGreen)
        if (record.raw.isEdited) SpecRow("ORIGINAL", record.raw.rawText, valueMono = false, valueColor = colors.muted)
        SpecRow("CAPTURED", "${record.raw.capturedDate} ${record.raw.capturedTime}")
        PlaceRows(record)
        record.raw.mediaName?.let { SpecRow("FILE", it) }
        SpecRow("ASSET", record.raw.mediaRelPath ?: "text-only", valueColor = colors.muted)
    }
}

/** Where it was captured: the place name, then coordinates and their source, with a hand-off to a maps app. */
@Composable
private fun PlaceRows(record: MemoryRecord) {
    val colors = LocalKistColors.current
    val context = LocalContext.current
    val label = PlaceLabels.display(record) ?: return
    val location = record.location
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            val isKnown = record.place?.knownPlaceId != null
            SpecRow("PLACE", if (isKnown) label.uppercase() else label, valueColor = if (isKnown) colors.ledGreen else null)
        }
        if (location != null) {
            FieldTextAction(label = "MAP", onClick = { PlaceMapOpener.open(context, location.latitude, location.longitude) })
        }
    }
    if (location != null) {
        val source = when (location.source) {
            LocationSource.EXIF -> "GPS IN PHOTO"
            LocationSource.DEVICE -> "PHONE" + (location.accuracyMeters?.let { " ± " + GeoMath.formatDistance(it) } ?: "")
        }
        SpecRow("GPS", GeoMath.formatCoordinates(location.latitude, location.longitude) + " · " + source, valueColor = colors.muted)
    }
}

@Composable
private fun EditTextCard(initialText: String, onSave: (String) -> Unit, onCancel: () -> Unit) {
    val colors = LocalKistColors.current
    var text by remember { mutableStateOf(initialText) }
    InspectorCard {
        CardTitle(text = "EDIT · ORIGINAL IS KEPT", color = colors.signal)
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
            CardTitle(text = "INDEX · RE-INDEXABLE", color = colors.signal)
            if (record.derived.isSpaceUserLocked) {
                Text(text = "SPACE LOCKED", style = MaterialTheme.typography.labelSmall, color = colors.muted)
            }
        }
        record.derived.mediaType?.let { SpecRow("DETECTED", it.label) }
        record.derived.summary?.let { SpecRow("SUMMARY", MemoryMarkdown.toPlainText(it), valueMono = false) }
        record.derived.structuredFacts?.let { SpecRow("FACTS", it) }
        record.derived.ocrText?.let { SpecRow("OCR", it.lines().filter(String::isNotBlank).take(6).joinToString(" / "), valueColor = colors.muted) }
        if (record.derived.tags.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("TAGS", style = MaterialTheme.typography.labelSmall, color = colors.muted, modifier = Modifier.width(76.dp).padding(top = 4.dp))
                Box(Modifier.weight(1f)) { TagRow(record.derived.tags) }
            }
        }
        SpecRow("PIPELINE", "v${record.derived.pipelineVersion} · ${record.derived.modelId}", valueColor = colors.muted)
    }
}

/**
 * Lets the user correct the detected type; the pick lives in an overlay and survives re-indexing. Notes get a NOTE
 * chip that keeps them plain even when they read like a recipe.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MediaTypeCard(record: MemoryRecord, onSetMediaType: (MediaType?, Boolean) -> Unit) {
    val colors = LocalKistColors.current
    val userType = record.raw.userMediaType
    val keepsNote = record.raw.userKeepsNote
    val userSet = userType != null || keepsNote
    InspectorCard {
        CardTitle(
            text = if (userSet) "TYPE · SET BY YOU" else "TYPE · DETECTED, TAP TO CORRECT",
            color = if (userSet) colors.signal else colors.muted
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            InspectorChip(label = "AUTO", selected = !userSet, onClick = { onSetMediaType(null, false) })
            if (record.raw.kind == MemoryKind.FACT) {
                InspectorChip(
                    label = "NOTE",
                    selected = record.mediaType == null,
                    onClick = { if (!keepsNote) onSetMediaType(null, true) }
                )
            }
            MediaType.choicesFor(record.raw.kind).forEach { type ->
                InspectorChip(
                    label = type.label,
                    selected = record.mediaType == type,
                    onClick = { if (userType != type) onSetMediaType(type, false) }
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
        CardTitle(text = "DATES · UPCOMING", color = colors.ledGreen)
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
        shape = RoundedCornerShape(4.dp),
        color = if (selected) colors.signal else colors.card,
        border = BorderStroke(1.dp, if (selected) colors.signal else colors.border)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = if (selected) colors.onKey else colors.ink,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssignSpaceCard(record: MemoryRecord, spaces: List<Space>, onAssignSpace: (Long) -> Unit) {
    val colors = LocalKistColors.current
    InspectorCard {
        CardTitle(text = "SPACE", color = Color(record.space.colorHex))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            spaces.forEach { space ->
                val selected = space.id == record.space.id
                Surface(
                    modifier = Modifier.clickable { onAssignSpace(space.id) },
                    shape = RoundedCornerShape(4.dp),
                    color = if (selected) colors.signal else colors.card,
                    border = BorderStroke(1.dp, if (selected) colors.signal else colors.border)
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
                            color = if (selected) colors.onKey else colors.ink
                        )
                    }
                }
            }
        }
    }
}

/** `12345` bytes -> `12,1 kB` (decimal comma). */
private fun formatKb(bytes: Long): String {
    val tenths = (bytes * 10 + 512) / 1024
    return "${tenths / 10},${tenths % 10} kB"
}
