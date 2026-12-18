package io.github.tebben.kist.ui.components

import java.time.LocalDate
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.heightIn
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.DuplicateMatch
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.GeoMath
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.LocationSource
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryMarkdown
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.ui.PlaceMapOpener
import io.github.tebben.kist.ui.map.KistMap
import io.github.tebben.kist.ui.map.KistMapController
import io.github.tebben.kist.ui.map.MapBase
import io.github.tebben.kist.ui.map.MapContent
import io.github.tebben.kist.ui.map.MapPin
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.ui.theme.LocalKistColors
import kotlinx.coroutines.delay
import java.io.File

private const val SHEET_SCRIM_ALPHA = 0.72f

/** Lid band on top of the sheet: recessed tone with the drag handle, closed off by a hairline. */
@Composable
private fun SheetLid(line: Color) {
    val colors = LocalKistColors.current
    Column(Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier.fillMaxWidth().height(32.dp).background(colors.recessed),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .width(32.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(colors.muted.copy(alpha = 0.7f))
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(line))
    }
}

private val SHEET_CORNER = 28.dp // matches BottomSheetDefaults.ExpandedShape

/** Hairline along the sheet's rounded top edge and down both sides, drawn over the lid band. */
private fun Modifier.sheetEdge(color: Color): Modifier = drawWithContent {
    drawContent()
    val r = SHEET_CORNER.toPx()
    val stroke = 1.dp.toPx()
    val inset = stroke / 2
    val path = Path().apply {
        moveTo(inset, size.height)
        lineTo(inset, r)
        arcTo(Rect(inset, inset, inset + 2 * r, inset + 2 * r), 180f, 90f, false)
        lineTo(size.width - inset - r, inset)
        arcTo(Rect(size.width - inset - 2 * r, inset, size.width - inset, inset + 2 * r), 270f, 90f, false)
        lineTo(size.width - inset, size.height)
    }
    drawPath(path, color, style = Stroke(stroke))
}

/**
 * Memory Inspector bottom sheet: content, place, tags, actions, Space & Type controls up front, and a
 * collapsible ADR 0002 `DETAILS` spec row (source & index) at the bottom; the action keys stay pinned under the scroll.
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
    onAddToCalendar: (EventDate) -> Unit = {},
    /** Draws a small map under the place line (ADR 0017); `null` hides it. */
    mapBase: MapBase? = null,
    knownPlaces: List<KnownPlace> = emptyList(),
    /** Opens the Vault map on this memory. */
    onShowOnMap: (MemoryRecord) -> Unit = {}
) {
    val colors = LocalKistColors.current
    val context = LocalContext.current
    var isEditing by remember(record.raw.id) { mutableStateOf(false) }
    var confirmDelete by remember(record.raw.id) { mutableStateOf(false) }
    var detailsOpen by remember(record.raw.id) { mutableStateOf(false) }
    // SPACE and TYPE are one-line spec rows; at most one of them is open to pick from.
    var openPicker by remember(record.raw.id) { mutableStateOf<String?>(null) }
    var copied by remember(record.raw.id) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_500)
            copied = false
        }
    }

    // Open fully expanded: with a half-height resting state, an upward drag first moved the sheet and
    // then handed over to the inner scroll mid-gesture, which made the drawer jump. Now one drag
    // scrolls the content, and a downward drag at the top of the content closes the sheet.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val upcoming = EventDate.upcoming(record.derived.eventDates, KistClock.today())

    // The sheet shares the app's canvas tone, so a darker backdrop and a lid band set it apart instead of a
    // fill colour of its own. Light mode also gets a hairline outline; in dark mode it looked harsh.
    val lightTheme = colors.canvas.luminance() > 0.5f
    val edge = if (lightTheme) colors.muted.copy(alpha = 0.5f) else colors.border
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.canvas,
        contentColor = colors.ink,
        scrimColor = Color.Black.copy(alpha = SHEET_SCRIM_ALPHA),
        dragHandle = null
    ) {
        Column(Modifier.fillMaxWidth().then(if (lightTheme) Modifier.sheetEdge(edge) else Modifier)) {
            SheetLid(edge)
            // The readout spans the sheet and stays put while the memory scrolls under it.
            InspectorHeader(record)
            HorizontalDivider(thickness = 1.dp, color = colors.border)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp)
                    .padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (mediaFile != null && record.raw.kind != MemoryKind.FILE) {
                    val fitHero = record.mediaType in FIT_HERO_TYPES
                    Box {
                        LocalMemoryThumbnail(
                            file = mediaFile,
                            maxSidePx = ThumbnailCache.INSPECTOR_MAX_SIDE_PX,
                            contentScale = if (fitHero) ContentScale.Fit else ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.recessed)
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
                    InspectorBodyContent(
                        record = record,
                        onRevertEdit = { onEditText(record.raw.rawText) },
                        onAddToCalendar = onAddToCalendar,
                        mapBase = mapBase,
                        knownPlaces = knownPlaces,
                        onShowOnMap = onShowOnMap
                    )
                }

                if (duplicates.isNotEmpty()) DuplicatesCard(duplicates, onOpenMemory)

                val hasType = MediaType.choicesFor(record.raw.kind).isNotEmpty()
                // Numbers are fixed up front: a counter bumped while composing would drift on recomposition.
                val typeNumber = 2
                val datesNumber = if (hasType) 3 else 2
                val detailsNumber = datesNumber + if (upcoming.size > 1) 1 else 0
                val typeUserSet = record.raw.userMediaType != null || record.raw.userKeepsNote

                SpecIndexCard {
                    SpecIndexRow(
                        number = "01",
                        label = "SPACE",
                        led = Color(record.space.colorHex),
                        value = record.space.name,
                        open = openPicker == PICK_SPACE,
                        onToggle = { openPicker = if (openPicker == PICK_SPACE) null else PICK_SPACE }
                    ) {
                        SpaceChips(record, spaces) { id ->
                            openPicker = null
                            onAssignSpace(id)
                        }
                    }
                    if (hasType) {
                        SpecRule()
                        SpecIndexRow(
                            number = "%02d".format(typeNumber),
                            label = "TYPE",
                            led = if (typeUserSet) colors.signal else colors.muted,
                            value = typeValue(record),
                            note = if (typeUserSet) "SET BY YOU" else null,
                            open = openPicker == PICK_TYPE,
                            onToggle = { openPicker = if (openPicker == PICK_TYPE) null else PICK_TYPE },
                            trailing = if (typeUserSet) {
                                { FieldTextAction(label = "RESET", color = colors.signal, onClick = { onSetMediaType(null, false) }) }
                            } else null
                        ) {
                            TypeChips(record) { type, keepAsNote ->
                                openPicker = null
                                onSetMediaType(type, keepAsNote)
                            }
                        }
                    }
                    if (upcoming.size > 1) {
                        SpecRule()
                        SpecIndexRow(
                            number = "%02d".format(datesNumber),
                            label = "DATES",
                            led = colors.ledGreen,
                            value = null,
                            note = "${upcoming.size} UPCOMING",
                            open = true,
                            onToggle = null
                        ) { UpcomingDates(upcoming, onAddToCalendar) }
                    }
                    SpecRule()
                    SpecIndexRow(
                        number = "%02d".format(detailsNumber),
                        label = "DETAILS",
                        led = colors.ledGreen,
                        value = null,
                        note = "SOURCE & INDEX",
                        open = detailsOpen,
                        onToggle = { detailsOpen = !detailsOpen }
                    ) { DetailsContent(record) }
                }
            }
            // The action keys stay put under the scrolling sheet, within thumb reach.
            if (!isEditing) {
                HorizontalDivider(thickness = 1.dp, color = colors.border)
                InspectorActionBar(
                    hasMedia = mediaFile != null,
                    hasUpcoming = upcoming.isNotEmpty(),
                    copied = copied,
                    onEdit = { isEditing = true },
                    onOpenMedia = onOpenMedia,
                    onAddToCalendar = { onAddToCalendar(upcoming.first()) },
                    onCopy = {
                        copyTextToClipboard(context, inspectorCopyText(record))
                        copied = true
                    },
                    onDelete = { confirmDelete = true },
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 14.dp)
                )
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

/**
 * Top human-facing memory content: promotes receipt facts, user note, distinct AI summary, or OCR
 * excerpt up front instead of hiding them inside the details fold or echoing raw placeholders.
 */
@Composable
private fun InspectorBodyContent(
    record: MemoryRecord,
    onRevertEdit: () -> Unit,
    onAddToCalendar: (EventDate) -> Unit,
    mapBase: MapBase? = null,
    knownPlaces: List<KnownPlace> = emptyList(),
    onShowOnMap: (MemoryRecord) -> Unit = {}
) {
    val colors = LocalKistColors.current
    val bodyStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 18.sp, lineHeight = 25.sp)
    val hasUserText = record.raw.text.isNotBlank() && !CapturePlaceholders.isPlaceholder(record.raw.text)
    val receiptFacts = record.derived.structuredFacts
        ?.takeIf { record.mediaType == MediaType.RECEIPT && it.isNotBlank() }
    val llmSummary = record.derived.summary
        ?.takeIf { record.derived.status == EnrichmentStatus.LLM_INDEXED && it.isNotBlank() }
    val ocrExcerpt = record.derived.ocrText
        ?.lines()
        ?.map(String::trim)
        ?.filter(String::isNotEmpty)
        ?.take(3)
        ?.joinToString(" · ")
        ?.takeIf { it.isNotEmpty() }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            receiptFacts != null -> {
                Text(text = receiptFacts, style = bodyStyle, color = colors.ink)
                if (hasUserText &&
                    !receiptFacts.contains(record.raw.text.trim(), ignoreCase = true) &&
                    !sameContent(record.raw.text, receiptFacts)
                ) {
                    MemoryText(
                        text = record.raw.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.ink,
                        onDateClick = onAddToCalendar
                    )
                }
                if (llmSummary != null &&
                    !sameContent(llmSummary, receiptFacts) &&
                    (!hasUserText || !sameContent(llmSummary, record.raw.text))
                ) {
                    LabeledInsightRow(tag = "AI", text = MemoryMarkdown.toPlainText(llmSummary), prominent = false)
                }
            }
            hasUserText -> {
                MemoryText(text = record.raw.text, style = bodyStyle, color = colors.ink, onDateClick = onAddToCalendar)
                if (llmSummary != null && !sameContent(llmSummary, record.raw.text)) {
                    LabeledInsightRow(tag = "AI", text = MemoryMarkdown.toPlainText(llmSummary), prominent = false)
                }
            }
            llmSummary != null -> {
                LabeledInsightRow(tag = "AI", text = MemoryMarkdown.toPlainText(llmSummary), prominent = true)
            }
            ocrExcerpt != null -> {
                LabeledInsightRow(tag = "OCR", text = ocrExcerpt, prominent = true)
            }
            else -> {
                MemoryText(text = record.raw.text, style = bodyStyle, color = colors.muted, onDateClick = onAddToCalendar)
            }
        }

        if (record.raw.isEdited) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Led(color = colors.signal, size = 5.dp)
                Text(
                    text = "EDITED ${record.raw.editedAtIso?.replace('T', ' ')?.take(16).orEmpty()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
                FieldTextAction(label = "REVERT", onClick = onRevertEdit)
            }
        }

        PlaceStrip(record)
        if (mapBase != null) {
            InspectorMiniMap(record, mapBase, knownPlaces, onShowOnMap = { onShowOnMap(record) })
        }
        if (record.derived.tags.isNotEmpty()) TagRow(record.derived.tags)
    }
}

@Composable
private fun LabeledInsightRow(tag: String, text: String, prominent: Boolean) {
    val colors = LocalKistColors.current
    val tagColor = if (tag == "AI") colors.signal else colors.muted
    val textStyle = if (prominent) {
        MaterialTheme.typography.bodyMedium.copy(fontSize = 18.sp, lineHeight = 25.sp)
    } else {
        MaterialTheme.typography.bodyMedium
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .padding(top = if (prominent) 4.dp else 2.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(colors.recessed)
                .border(1.dp, colors.border, RoundedCornerShape(3.dp))
                .padding(horizontal = 5.dp, vertical = 2.dp)
        ) {
            Text(
                text = tag,
                style = MaterialTheme.typography.labelSmall,
                color = tagColor,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            text = text,
            style = textStyle,
            color = if (prominent) colors.ink else colors.muted,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun PlaceStrip(record: MemoryRecord) {
    val colors = LocalKistColors.current
    val context = LocalContext.current
    val label = PlaceLabels.display(record) ?: return
    val isKnown = record.place?.knownPlaceId != null
    val location = record.location
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Led(color = colors.ledGreen, size = 5.dp)
        Text(
            text = if (isKnown) label.uppercase() else label,
            style = MaterialTheme.typography.labelMedium,
            color = if (isKnown) colors.ledGreen else colors.ink,
            modifier = Modifier.weight(1f)
        )
        if (location != null) {
            FieldTextAction(
                label = "MAPS APP ↗",
                color = colors.signal,
                onClick = { PlaceMapOpener.open(context, location.latitude, location.longitude) }
            )
        }
    }
}

/**
 * Where the memory was saved: a small, still map with its pin (and known-place circles). Tap opens the Vault
 * map centred on it, with everything else nearby.
 */
@Composable
private fun InspectorMiniMap(
    record: MemoryRecord,
    base: MapBase,
    knownPlaces: List<KnownPlace>,
    onShowOnMap: () -> Unit
) {
    val location = record.location ?: return
    val colors = LocalKistColors.current
    val controller = remember(record.raw.id) { KistMapController() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(150.dp)
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
    ) {
        KistMap(
            content = MapContent(
                pins = listOf(MapPin(record.raw.id, location.latitude, location.longitude)),
                selectedIds = setOf(record.raw.id),
                zones = knownPlaces
            ),
            base = base,
            controller = controller,
            modifier = Modifier.fillMaxSize(),
            interactive = false,
            initialCenter = location.latitude to location.longitude,
            initialZoom = 14.5
        )
        // Transparent layer over the still map: the whole map is one button.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .semantics { contentDescription = "Show on the Vault map" }
                .clickable(onClick = onShowOnMap)
        )
        Text(
            text = "OPEN MAP ›",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = colors.ink,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(colors.card)
                .border(1.dp, colors.border, RoundedCornerShape(4.dp))
                .padding(horizontal = 6.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun InspectorActionBar(
    hasMedia: Boolean,
    hasUpcoming: Boolean,
    copied: Boolean,
    onEdit: () -> Unit,
    onOpenMedia: () -> Unit,
    onAddToCalendar: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        KeyCap(color = colors.signal, armed = false, onClick = onEdit, modifier = Modifier.weight(1f).height(44.dp)) { ink ->
            Text("edit", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }
        if (hasMedia) {
            KeyCap(color = colors.ink, armed = false, onClick = onOpenMedia, modifier = Modifier.weight(1f).height(44.dp), showLed = false) { ink ->
                Text("open ↗", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }
        }
        if (hasUpcoming) {
            KeyCap(color = colors.ledGreen, armed = false, onClick = onAddToCalendar, modifier = Modifier.weight(1f).height(44.dp)) { ink ->
                Text("+ cal", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }
        }
        KeyCap(
            color = if (copied) colors.ledGreen else colors.ink,
            armed = false,
            onClick = onCopy,
            modifier = Modifier.weight(1f).height(44.dp),
            showLed = copied
        ) { ink ->
            Text(
                text = if (copied) "copied" else "copy",
                style = MaterialTheme.typography.labelMedium,
                color = ink,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
        KeyCap(color = colors.danger, armed = false, onClick = onDelete, modifier = Modifier.weight(0.72f).height(44.dp)) {
            Text("del", style = MaterialTheme.typography.labelMedium, color = colors.danger, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }
    }
}

/**
 * The memory's readout: an LCD band across the sheet, like the app header, pinned above the scrolling content. Segment slot number with ghost digits, capture time
 * and date in segments on the right, then one line with the type, the weekday and the Space.
 */
@Composable
private fun InspectorHeader(record: MemoryRecord) {
    val colors = LocalKistColors.current
    val number = record.raw.code.substringAfterLast('·')
    val type = listOfNotNull(
        record.mediaType?.label ?: if (record.raw.kind == MemoryKind.FILE) "DOCUMENT" else "NOTE",
        record.raw.mediaExtension?.uppercase()
    ).joinToString(" · ")
    val weekday = inspectorWeekday(record.raw.capturedDate)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.display)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(text = "MEM", style = MaterialTheme.typography.labelSmall, color = colors.displayMuted)
                SegmentText(text = number.padStart(4), lit = colors.displayInk, height = 30.dp, ghost = LcdGhost)
            }
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                SegmentText(text = record.raw.capturedTime, lit = colors.displayInk, height = 14.dp)
                SegmentText(text = record.raw.capturedDate, lit = colors.displayMuted, height = 10.dp)
            }
        }
        HorizontalDivider(thickness = 1.dp, color = colors.displayDim)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = type,
                style = MaterialTheme.typography.labelSmall,
                color = colors.displayInk,
                fontWeight = FontWeight.Bold
            )
            if (weekday != null) {
                Text(text = weekday, style = MaterialTheme.typography.labelSmall, color = colors.displayMuted)
            }
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(Color(record.space.colorHex))
            )
            Text(
                text = record.space.code,
                style = MaterialTheme.typography.labelSmall,
                color = colors.displayInk,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

/** `2026-11-27` -> `FRI`; `null` when the stored date does not parse. */
internal fun inspectorWeekday(isoDate: String): String? =
    runCatching { LocalDate.parse(isoDate).dayOfWeek.name.take(3) }.getOrNull()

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

@Composable
private fun CardTitle(
    number: String?,
    text: String,
    color: Color,
    trailing: (@Composable () -> Unit)? = null
) {
    val colors = LocalKistColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (number != null) {
            Text(text = number, style = MaterialTheme.typography.labelSmall, color = colors.muted)
        }
        Led(color = color, size = 5.dp)
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = colors.ink,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
        trailing?.invoke()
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

/**
 * Read-off text in the details fold: the first [OCR_PREVIEW_LINES] lines with a `+N LINES` key, the whole
 * text on tap. A ticket PDF's text layer runs to dozens of short lines, and a silent cut looked like lost text.
 */
@Composable
private fun FullTextSpecRow(key: String, text: String) {
    val colors = LocalKistColors.current
    val lines = remember(text) { text.lines().map(String::trim).filter(String::isNotEmpty) }
    var expanded by remember(text) { mutableStateOf(false) }
    val hidden = lines.size - OCR_PREVIEW_LINES
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (hidden > 0) Modifier.clickable { expanded = !expanded } else Modifier),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        SpecRow(
            key,
            if (expanded) lines.joinToString("\n") else lines.take(OCR_PREVIEW_LINES).joinToString(" / "),
            valueColor = colors.muted
        )
        if (hidden > 0) {
            Text(
                text = if (expanded) "▴ SHOW LESS" else "▾ +$hidden LINES",
                style = MaterialTheme.typography.labelSmall,
                color = colors.ink,
                modifier = Modifier.padding(start = 86.dp)
            )
        }
    }
}

private const val OCR_PREVIEW_LINES = 8

@Composable
private fun EditTextCard(initialText: String, onSave: (String) -> Unit, onCancel: () -> Unit) {
    val colors = LocalKistColors.current
    var text by remember { mutableStateOf(initialText) }
    InspectorCard {
        CardTitle(number = "ED", text = "EDIT · ORIGINAL IS KEPT", color = colors.signal)
        FieldTextInput(value = text, onValueChange = { text = it }, placeholder = "Memory text", minLines = 3)
        FieldDialogActions(
            confirmLabel = "SAVE",
            confirmEnabled = text.isNotBlank() && text.trim() != initialText,
            onConfirm = { onSave(text) },
            onDismiss = onCancel
        )
    }
}

/**
 * Collapsible ADR 0002 technical audit fold: keeps raw-vs-derived provenance (`SOURCE · IMMUTABLE`
 * and `INDEX · RE-INDEXABLE`) one tap away without cluttering everyday reading or Inbox triage.
 */
@Composable
private fun DetailsContent(record: MemoryRecord) {
    val colors = LocalKistColors.current
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Led(color = colors.ledGreen, size = 5.dp)
            Text(
                text = "SOURCE · IMMUTABLE",
                style = MaterialTheme.typography.labelSmall,
                color = colors.ink,
                fontWeight = FontWeight.Bold
            )
        }
        if (record.raw.isEdited) {
            SpecRow("ORIGINAL", record.raw.rawText, valueMono = false, valueColor = colors.muted)
        }
        SpecRow("CAPTURED", "${record.raw.capturedDate} ${record.raw.capturedTime}")
        record.raw.mediaName?.let { SpecRow("FILE", it) }
        record.location?.let { location ->
            val source = when (location.source) {
                LocationSource.EXIF -> "GPS IN PHOTO"
                LocationSource.DEVICE -> "PHONE" + (location.accuracyMeters?.let { " ± " + GeoMath.formatDistance(it) } ?: "")
            }
            SpecRow(
                "GPS",
                GeoMath.formatCoordinates(location.latitude, location.longitude) + " · " + source,
                valueColor = colors.muted
            )
        }
        // Tells "the photo had no GPS" apart from "Kist lost it" when a place is missing.
        if (record.location == null && record.raw.kind != MemoryKind.FACT && record.raw.kind != MemoryKind.FILE) {
            SpecRow("GPS", "NONE IN PHOTO", valueColor = colors.muted)
        }
        SpecRow("ASSET", record.raw.mediaRelPath ?: "text-only", valueColor = colors.muted)

        HorizontalDivider(thickness = 1.dp, color = colors.border, modifier = Modifier.padding(vertical = 2.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Led(color = colors.signal, size = 5.dp)
                Text(
                    text = "INDEX · RE-INDEXABLE",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.ink,
                    fontWeight = FontWeight.Bold
                )
            }
            if (record.derived.isSpaceUserLocked) {
                Text(text = "SPACE LOCKED", style = MaterialTheme.typography.labelSmall, color = colors.muted)
            }
        }
        record.derived.mediaType?.let { SpecRow("DETECTED", it.label) }
        if (record.mediaType == MediaType.RECEIPT) {
            record.derived.structuredFacts?.takeIf { it.isNotBlank() }?.let { SpecRow("FACTS", it) }
        }
        if (record.derived.status == EnrichmentStatus.LLM_INDEXED) {
            record.derived.summary?.takeIf { it.isNotBlank() }?.let {
                SpecRow("SUMMARY", MemoryMarkdown.toPlainText(it), valueMono = false)
            }
        }
        if (record.derived.eventDates.isNotEmpty()) {
            SpecRow("DATES", record.derived.eventDates.joinToString(" · ") { it.label })
        }
        record.derived.ocrText?.takeIf { it.isNotBlank() }?.let { ocr ->
            // A file's text comes from its text layer, not OCR; both open in full on tap.
            FullTextSpecRow(if (record.raw.kind == MemoryKind.FILE) "TEXT" else "OCR", ocr)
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
private fun TypeChips(record: MemoryRecord, onSetMediaType: (MediaType?, Boolean) -> Unit) {
    val userType = record.raw.userMediaType
    val keepsNote = record.raw.userKeepsNote
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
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

/** `RECEIPT` -> `Receipt`; a note or file without a detected type reads `Note` / `Document`. */
private fun typeValue(record: MemoryRecord): String {
    val label = record.mediaType?.label ?: if (record.raw.kind == MemoryKind.FILE) "DOCUMENT" else "NOTE"
    return label.lowercase().replaceFirstChar { it.uppercase() }
}

private const val PICK_SPACE = "space"
private const val PICK_TYPE = "type"

/** One hairline box holding the numbered spec rows (SPACE, TYPE, DATES, DETAILS). */
@Composable
private fun SpecIndexCard(content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalKistColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(6.dp)),
        content = content
    )
}

@Composable
private fun SpecRule() {
    HorizontalDivider(thickness = 1.dp, color = LocalKistColors.current.border)
}

/**
 * Numbered spec row, like a line in a TE manual: `01 SPACE ■ Inbox ▾`. The current value reads off the closed
 * row; opening it shows [content] (the chips to pick from, or the details). [onToggle] `null` keeps it open.
 */
@Composable
private fun SpecIndexRow(
    number: String,
    label: String,
    led: Color,
    value: String?,
    open: Boolean,
    onToggle: (() -> Unit)?,
    note: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val colors = LocalKistColors.current
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (onToggle != null) Modifier.clickable(onClick = onToggle) else Modifier)
                .heightIn(min = 40.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = number,
                style = MaterialTheme.typography.labelSmall,
                color = if (open && onToggle != null) colors.signal else colors.muted
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.ink,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(58.dp)
            )
            Led(color = led, size = 5.dp)
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (value != null) {
                    Text(
                        text = value,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                if (note != null) {
                    Text(text = note, style = MaterialTheme.typography.labelSmall, color = colors.muted, maxLines = 1)
                }
            }
            trailing?.invoke()
            if (onToggle != null) {
                Text(
                    text = if (open) "▴" else "▾",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.muted
                )
            }
        }
        if (open) {
            Box(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp)) { content() }
        }
    }
}

/** Future dates mentioned in the memory, each handed to the calendar app on tap (no calendar permission). */
@Composable
private fun UpcomingDates(dates: List<EventDate>, onAddToCalendar: (EventDate) -> Unit) {
    val colors = LocalKistColors.current
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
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
        CardTitle(number = "!!", text = "POSSIBLE DUPLICATE", color = colors.signal)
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
private fun SpaceChips(record: MemoryRecord, spaces: List<Space>, onAssignSpace: (Long) -> Unit) {
    val colors = LocalKistColors.current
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

internal fun inspectorCopyText(record: MemoryRecord): String {
    val hasUserText = record.raw.text.isNotBlank() && !CapturePlaceholders.isPlaceholder(record.raw.text)
    if (hasUserText) return record.raw.text
    val receiptFacts = record.derived.structuredFacts?.takeIf { record.mediaType == MediaType.RECEIPT && it.isNotBlank() }
    val llmSummary = record.derived.summary?.takeIf { record.derived.status == EnrichmentStatus.LLM_INDEXED && it.isNotBlank() }
    return receiptFacts
        ?: llmSummary?.let(MemoryMarkdown::toPlainText)
        ?: record.derived.ocrText?.takeIf { it.isNotBlank() }
        ?: record.raw.text
}

private fun copyTextToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("Kist memory", text))
}

private fun sameContent(a: String, b: String): Boolean =
    MemoryMarkdown.toPlainText(a).trim().equals(MemoryMarkdown.toPlainText(b).trim(), ignoreCase = true)

/** `12345` bytes -> `12,1 kB` (decimal comma). */
private fun formatKb(bytes: Long): String {
    val tenths = (bytes * 10 + 512) / 1024
    return "${tenths / 10},${tenths % 10} kB"
}

private val FIT_HERO_TYPES = setOf(MediaType.RECEIPT, MediaType.DOCUMENT, MediaType.TICKET)
