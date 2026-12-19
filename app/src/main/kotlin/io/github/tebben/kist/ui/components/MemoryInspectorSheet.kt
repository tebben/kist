package io.github.tebben.kist.ui.components

import java.time.LocalDate
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale
import io.github.tebben.kist.core.engine.EventResolver
import io.github.tebben.kist.core.model.MemoryEvent
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.heightIn
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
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
import io.github.tebben.kist.core.model.DateSuggestion
import io.github.tebben.kist.core.model.DuplicateMatch
import io.github.tebben.kist.core.model.EnrichmentFailure
import io.github.tebben.kist.core.model.EnrichmentStage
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

/** Machined anodized top handle bar of the sheet with subtle detent ticks and top bevel sheen. */
@Composable
internal fun SheetLid(palette: Op1Palette) {
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.chassisTopHighlight))
        Box(
            modifier = Modifier.fillMaxWidth().height(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(Modifier.size(width = 8.dp, height = 1.dp).background(palette.inkMuted.copy(alpha = 0.35f)))
                Box(
                    Modifier
                        .width(36.dp)
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(palette.seam.copy(alpha = 0.65f))
                )
                Box(Modifier.size(width = 8.dp, height = 1.dp).background(palette.inkMuted.copy(alpha = 0.35f)))
            }
        }
    }
}

private val SHEET_CORNER = 18.dp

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
    onShowOnMap: (MemoryRecord) -> Unit = {},
    /** Dates found for this memory (ADR 0022), offered as keys in the DATE picker. */
    dateSuggestions: List<DateSuggestion> = emptyList(),
    /** Moves the memory to a day; `null` returns it to the day it was saved. */
    onSetDate: (LocalDate?) -> Unit = {},
    /** Opens with the DATE picker unfolded (screenshots). */
    initiallyOpenPicker: String? = null,
    /** Reads just this memory again (OCR, type, AI, search); user overlays stay. */
    onReindex: () -> Unit = {},
    /** True while [onReindex] runs for this memory. */
    reindexing: Boolean = false,
    /** Opens with the DETAILS fold unfolded (screenshots). */
    initiallyOpenDetails: Boolean = false,
    /**
     * The user's fix of the memory's event (ADR 0023): a date, or `null` for "not an event". When set, an EVENT row
     * replaces the `N UPCOMING` dates fold.
     */
    onSetEvent: ((EventDate?) -> Unit)? = null,
    /** Drops the user's event fix, so Kist decides from the text again (undo of NOT AN EVENT, RESET of a date). */
    onResetEvent: () -> Unit = {},
    /** Dates offered in the EVENT DATE picker. */
    eventSuggestions: List<DateSuggestion> = emptyList(),
    /**
     * Reminders for this memory's event: `true` reminds, `false` silenced, `null` hides the REMIND line (reminders
     * are off in Local Engine).
     */
    remind: Boolean? = null,
    onSetRemind: (Boolean) -> Unit = {}
) {
    val colors = LocalKistColors.current
    val context = LocalContext.current
    var isEditing by remember(record.raw.id) { mutableStateOf(false) }
    var confirmDelete by remember(record.raw.id) { mutableStateOf(false) }
    var detailsOpen by remember(record.raw.id) { mutableStateOf(initiallyOpenDetails) }
    // SPACE and TYPE are one-line spec rows; at most one of them is open to pick from.
    var openPicker by remember(record.raw.id) { mutableStateOf(initiallyOpenPicker) }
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
    val event = remember(record) { EventResolver.resolve(record, KistClock.today()) }

    val palette = op1Palette()
    val lightTheme = colors.canvas.luminance() > 0.5f
    val edge = if (lightTheme) colors.muted.copy(alpha = 0.45f) else palette.chassisTopHighlight
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = SHEET_CORNER, topEnd = SHEET_CORNER),
        containerColor = palette.chassis,
        contentColor = palette.ink,
        scrimColor = Color.Black.copy(alpha = SHEET_SCRIM_ALPHA),
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.chassis)
                .op1MicroGrain(if (lightTheme) 0.058f else 0.048f, coarse = true)
                .then(if (lightTheme) Modifier.sheetEdge(edge) else Modifier)
                .navigationBarsPadding()
        ) {
            SheetLid(palette)
            // One continuous OP-1 modular seam frame housing the inlaid OLED readout, media bay,
            // reading surface, spec matrix, and pinned neumorphic action deck.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp)
                    .padding(bottom = 12.dp)
                    .op1RecessedBezel(palette, cornerRadius = 4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(palette.seam)
                    .padding(Op1SeamWidth),
                verticalArrangement = Arrangement.spacedBy(Op1SeamWidth)
            ) {
                InspectorHeader(record, palette, onDateClick = { openPicker = PICK_DATE })

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(Op1SeamWidth)
                ) {
                    // A failed read is said up front, with its fix, instead of behind the DETAILS fold.
                    record.derived.failure?.let { failure ->
                        FailureStrip(failure, palette, reindexing = reindexing, onReindex = onReindex)
                    }

                    if (mediaFile != null && record.raw.kind != MemoryKind.FILE) {
                        val fitHero = record.mediaType in FIT_HERO_TYPES
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.mediaWell)
                        ) {
                            LocalMemoryThumbnail(
                                file = mediaFile,
                                maxSidePx = ThumbnailCache.INSPECTOR_MAX_SIDE_PX,
                                contentScale = if (fitHero) ContentScale.Fit else ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(224.dp)
                                    .background(palette.mediaWell)
                                    .border(0.5.dp, Color.White.copy(alpha = 0.08f))
                                    .clickable(onClick = onOpenMedia)
                            )
                            Text(
                                text = "FULL RES ↗",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, letterSpacing = 0.8.sp),
                                color = colors.displayInk,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(10.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(colors.display.copy(alpha = 0.86f))
                                    .border(1.dp, palette.oledRim, RoundedCornerShape(3.dp))
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }

                    if (mediaFile != null && record.raw.kind == MemoryKind.FILE) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.tileFlat)
                                .clickable(onClick = onOpenMedia)
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            FileGlyph(color = palette.ink, size = 28.dp)
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = record.raw.mediaName ?: mediaFile.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.ink,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${record.raw.mediaExtension?.uppercase() ?: "FILE"} · ${formatKb(mediaFile.length())} · OPENS IN VIEWER APP",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.inkMuted
                                )
                            }
                            Text("↗", style = MaterialTheme.typography.labelMedium, color = palette.ink, fontWeight = FontWeight.Bold)
                        }
                    }

                    if (isEditing) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.tileFlat)
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            EditTextCard(
                                initialText = record.raw.text,
                                onSave = { text ->
                                    isEditing = false
                                    onEditText(text)
                                },
                                onCancel = { isEditing = false }
                            )
                        }
                    } else {
                        InspectorBodyContent(
                            record = record,
                            palette = palette,
                            onRevertEdit = { onEditText(record.raw.rawText) },
                            onAddToCalendar = onAddToCalendar
                        )
                    }

                    if (duplicates.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.tileAlt)
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            DuplicatesCard(duplicates, onOpenMemory)
                        }
                    }

                    InspectorSpecBlock(
                        record = record,
                        spaces = spaces,
                        palette = palette,
                        openPicker = openPicker,
                        onTogglePicker = { key -> openPicker = if (openPicker == key) null else key },
                        onClosePicker = { openPicker = null },
                        onAssignSpace = onAssignSpace,
                        onSetMediaType = onSetMediaType,
                        dateSuggestions = dateSuggestions,
                        onSetDate = onSetDate,
                        event = event,
                        upcoming = upcoming,
                        onSetEvent = onSetEvent,
                        onResetEvent = onResetEvent,
                        eventSuggestions = eventSuggestions,
                        remind = remind,
                        onSetRemind = onSetRemind,
                        onAddToCalendar = onAddToCalendar,
                        mapBase = mapBase,
                        knownPlaces = knownPlaces,
                        onShowOnMap = { onShowOnMap(record) },
                        detailsOpen = detailsOpen,
                        onToggleDetails = { detailsOpen = !detailsOpen },
                        reindexing = reindexing,
                        onReindex = onReindex
                    )
                }

                // Pinned OP-1 Field neumorphic action keys integrated directly into the same seam grid.
                if (!isEditing) {
                    InspectorActionBar(
                        hasMedia = mediaFile != null,
                        hasUpcoming = if (onSetEvent != null) event?.isUpcoming(KistClock.today()) == true else upcoming.isNotEmpty(),
                        copied = copied,
                        onEdit = { isEditing = true },
                        onOpenMedia = onOpenMedia,
                        onAddToCalendar = { (if (onSetEvent != null) event?.start else null)?.let(onAddToCalendar) ?: onAddToCalendar(upcoming.first()) },
                        onCopy = {
                            copyTextToClipboard(context, inspectorCopyText(record))
                            copied = true
                        },
                        onDelete = { confirmDelete = true }
                    )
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

/**
 * Top human-facing memory content split into calm modular tiles:
 * 1. Primary reading surface (`tileFlat`) for the user's own note / receipt facts, edit bar, place, map, and quiet tags.
 * 2. Separate muted sub-module (`tileAlt`) for secondary AI summary or OCR readout so machine text never crowds user text.
 */
@Composable
private fun InspectorBodyContent(
    record: MemoryRecord,
    palette: Op1Palette,
    onRevertEdit: () -> Unit,
    onAddToCalendar: (EventDate) -> Unit
) {
    val colors = LocalKistColors.current
    val bodyStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 17.5.sp, lineHeight = 25.sp)
    val hasUserText = record.raw.text.isNotBlank() && !CapturePlaceholders.isPlaceholder(record.raw.text)
    val receiptFacts = record.derived.structuredFacts
        ?.takeIf { record.mediaType == MediaType.RECEIPT && it.isNotBlank() }
    val llmSummary = record.derived.summary
        ?.takeIf { record.derived.status == EnrichmentStatus.LLM_INDEXED && it.isNotBlank() }
        ?.let { dedupeSummaryEcho(MemoryMarkdown.toPlainText(it)) }
    val ocrExcerpt = record.derived.ocrText
        ?.lines()
        ?.map(String::trim)
        ?.filter(String::isNotEmpty)
        ?.take(3)
        ?.joinToString(" · ")
        ?.takeIf { it.isNotEmpty() }

    val secondaryAiSummary: String? = when {
        receiptFacts != null &&
            llmSummary != null &&
            !sameContent(llmSummary, receiptFacts) &&
            (!hasUserText || !sameContent(llmSummary, record.raw.text)) -> llmSummary
        receiptFacts == null &&
            hasUserText &&
            llmSummary != null &&
            !sameContent(llmSummary, record.raw.text) -> llmSummary
        else -> null
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Op1SeamWidth)
    ) {
        val isLight = palette.tileFlat.luminance() > 0.5f
        // Primary reading module
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.tileFlat)
                .op1TopCatchlight(isLight)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when {
                receiptFacts != null -> {
                    Text(text = receiptFacts, style = bodyStyle, color = colors.ink)
                    if (hasUserText &&
                        !receiptFacts.contains(record.raw.text.trim(), ignoreCase = true) &&
                        !sameContent(record.raw.text, receiptFacts)
                    ) {
                        MemoryText(
                            text = record.raw.text,
                            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                            color = palette.ink.copy(alpha = 0.85f),
                            onDateClick = onAddToCalendar
                        )
                    }
                }
                hasUserText -> {
                    MemoryText(text = record.raw.text, style = bodyStyle, color = colors.ink, onDateClick = onAddToCalendar)
                }
                llmSummary != null -> {
                    LabeledInsightRow(tag = "AI", text = llmSummary, prominent = true)
                }
                ocrExcerpt != null -> {
                    LabeledInsightRow(tag = "OCR", text = ocrExcerpt, prominent = true)
                }
                else -> {
                    MemoryText(text = record.raw.text, style = bodyStyle, color = colors.muted, onDateClick = onAddToCalendar)
                }
            }

            if (record.raw.isEdited) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Led(color = colors.signal, size = 5.dp)
                    Text(
                        text = "EDITED ${record.raw.editedAtIso?.replace('T', ' ')?.take(16).orEmpty()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkMuted
                    )
                    FieldTextAction(label = "REVERT", onClick = onRevertEdit)
                }
            }

            if (record.derived.tags.isNotEmpty()) {
                TagRow(record.derived.tags)
            }
        }

        // Secondary AI insight lives in its own calm matte band so it never visually collides with the user's note.
        if (secondaryAiSummary != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.tileAlt)
                    .op1TopCatchlight(isLight)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                LabeledInsightRow(tag = "AI", text = secondaryAiSummary, prominent = false)
            }
        }
    }
}

@Composable
private fun LabeledInsightRow(tag: String, text: String, prominent: Boolean) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    val tagColor = if (tag == "AI") colors.signal else palette.inkMuted
    val textStyle = if (prominent) {
        MaterialTheme.typography.bodyMedium.copy(fontSize = 17.5.sp, lineHeight = 25.sp)
    } else {
        MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 21.sp)
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Led(color = tagColor, size = 5.dp)
            Text(
                text = tag,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, letterSpacing = 1.sp),
                color = tagColor,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            text = text,
            style = textStyle,
            color = if (prominent) colors.ink else palette.ink.copy(alpha = 0.78f)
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
            .height(112.dp)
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
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Op1SeamWidth)
    ) {
        Op1PillKey(
            onClick = onEdit,
            dotColor = colors.signal,
            dotBright = true,
            height = 48.dp,
            pillHeight = 34.dp,
            modifier = Modifier.weight(1f)
        ) { ink ->
            Text("edit", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }
        if (hasMedia) {
            Op1PillKey(
                onClick = onOpenMedia,
                height = 48.dp,
                pillHeight = 34.dp,
                modifier = Modifier.weight(1f)
            ) { ink ->
                Text("open ↗", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }
        }
        if (hasUpcoming) {
            Op1PillKey(
                onClick = onAddToCalendar,
                dotColor = colors.ledGreen,
                dotBright = true,
                height = 48.dp,
                pillHeight = 34.dp,
                modifier = Modifier.weight(1f)
            ) { ink ->
                Text("+ cal", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }
        }
        Op1PillKey(
            onClick = onCopy,
            dotColor = if (copied) colors.ledGreen else null,
            dotBright = copied,
            height = 48.dp,
            pillHeight = 34.dp,
            onHaptic = { it.confirm() },
            modifier = Modifier.weight(1f)
        ) { ink ->
            Text(
                text = if (copied) "copied" else "copy",
                style = MaterialTheme.typography.labelMedium,
                color = if (copied) colors.ledGreen else ink,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
        Op1PillKey(
            onClick = onDelete,
            dotColor = colors.danger,
            dotBright = true,
            height = 48.dp,
            pillHeight = 34.dp,
            onHaptic = { it.reject() },
            modifier = Modifier.weight(0.76f)
        ) {
            Text("del", style = MaterialTheme.typography.labelMedium, color = colors.danger, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }
    }
}

/**
 * Inlaid pitch-black OLED readout matching the main K·01 header glass window: 7-segment slot number with
 * ghost digits on the left, capture time & date on the right, and type / weekday / Space telemetry below.
 */
@Composable
private fun InspectorHeader(record: MemoryRecord, palette: Op1Palette, onDateClick: () -> Unit = {}) {
    val colors = LocalKistColors.current
    val number = record.raw.code.substringAfterLast('·')
    val type = listOfNotNull(
        record.mediaType?.label ?: if (record.raw.kind == MemoryKind.FILE) "DOCUMENT" else "NOTE",
        record.raw.mediaExtension?.uppercase()
    ).joinToString(" · ")
    val weekday = inspectorWeekday(record.raw.capturedDate)
    val oledShape = RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp, bottomStart = Op1TileCorner, bottomEnd = Op1TileCorner)
    val colonTransition = rememberInfiniteTransition(label = "inspector-clock-colon")
    val colonAlpha by colonTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.26f,
        animationSpec = infiniteRepeatable(tween(1_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "inspector-colon-alpha"
    )
    val timeParts = record.raw.capturedTime.split(":", limit = 2)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(oledShape)
            .background(colors.display)
            .op1OledGlass()
            .border(1.dp, palette.oledRim, oledShape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "MEM",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 1.sp),
                    color = colors.displayMuted
                )
                DotMatrixText(
                    text = number.padStart(4, '0'),
                    lit = colors.displayInk,
                    unlit = LcdGhost,
                    pitch = 3.0.dp,
                    dimLeadingZeros = true
                )
            }
            Spacer(Modifier.weight(1f))
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.clickable(onClick = onDateClick)
            ) {
                val timeStyle = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp, letterSpacing = 0.8.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (timeParts.size == 2) {
                        Text(text = timeParts[0], style = timeStyle, color = colors.displayInk, fontWeight = FontWeight.Bold)
                        Text(text = ":", style = timeStyle, color = colors.displayInk.copy(alpha = colonAlpha), fontWeight = FontWeight.Bold)
                        Text(text = timeParts[1], style = timeStyle, color = colors.displayInk, fontWeight = FontWeight.Bold)
                    } else {
                        Text(text = record.raw.capturedTime, style = timeStyle, color = colors.displayInk, fontWeight = FontWeight.Bold)
                    }
                }
                Text(
                    text = record.raw.capturedDate,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, letterSpacing = 0.6.sp),
                    color = colors.displayMuted
                )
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
            Op1OledModeGlyph(
                modeIndex = 0,
                accentColor = colors.signal,
                pinnedCell = (record.raw.id % 9L).toInt(),
                size = 13.dp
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
private fun DetailsContent(record: MemoryRecord, reindexing: Boolean, onReindex: () -> Unit) {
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
        if (record.raw.isRedated) {
            SpecRow("SAVED", "${record.raw.originalDate} ${record.raw.originalTime}", valueColor = colors.muted)
        }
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
        record.derived.failure?.let { failure ->
            SpecRow("FAILED", failureValue(failure), valueColor = colors.signal)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = if (reindexing) {
                    "Reading this memory again…"
                } else {
                    "Reads this memory again: text, type, AI and search. Your edits stay."
                },
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
                modifier = Modifier.weight(1f)
            )
            FieldTextAction(
                label = if (reindexing) "RE-INDEXING…" else "↻ RE-INDEX",
                color = colors.signal,
                enabled = !reindexing,
                onClick = onReindex
            )
        }
    }
}

/** `AI FAILED` / `READ FAILED` on the closed DETAILS row. */
internal fun failureNote(stage: EnrichmentStage): String = when (stage) {
    EnrichmentStage.INDEX -> "READ FAILED"
    EnrichmentStage.AI -> "AI FAILED"
}

/** `AI PASS · 2026-12-19 14:02 · No usable text`, short enough for one spec row. */
internal fun failureValue(failure: EnrichmentFailure): String {
    val step = when (failure.stage) {
        EnrichmentStage.INDEX -> "READ"
        EnrichmentStage.AI -> "AI PASS"
    }
    val stamp = failure.failedAtIso.take(16).replace('T', ' ')
    return listOf(step, stamp, failure.reason).filter { it.isNotBlank() }.joinToString(" · ")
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
private const val PICK_DATE = "date"
private const val PICK_EVENT = "event"

/** Flush modular spec matrix (SPACE, TYPE, DATES, DETAILS) living directly inside the OP-1 seam grid. */
@Composable
private fun SpecIndexCard(palette: Op1Palette, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.tileFlat)
            .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
        content = content
    )
}

@Composable
internal fun SpecRule() {
    HorizontalDivider(thickness = 1.dp, color = op1Palette().seam)
}

/**
 * Numbered spec row, like a line in a TE manual: `01 SPACE ■ Inbox ▾`. The current value reads off the closed
 * row; opening it shows [content] (the chips to pick from, or the details). [onToggle] `null` keeps it open.
 */
@Composable
internal fun SpecIndexRow(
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
    val palette = op1Palette()
    val haptics = rememberKistHaptics()
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (onToggle != null) {
                        Modifier.clickable {
                            haptics.tick()
                            onToggle()
                        }
                    } else Modifier
                )
                .heightIn(min = 42.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = number,
                style = MaterialTheme.typography.labelSmall,
                color = if (open && onToggle != null) colors.signal else palette.inkMuted
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = palette.ink,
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
                        color = palette.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                if (note != null) {
                    Text(text = note, style = MaterialTheme.typography.labelSmall, color = palette.inkMuted, maxLines = 1)
                }
            }
            trailing?.invoke()
            if (onToggle != null) {
                Text(
                    text = if (open) "▴" else "▾",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.inkMuted
                )
            }
        }
        if (open) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(palette.tileAlt)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) { content() }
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
internal fun InspectorChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    val haptics = rememberKistHaptics()
    Surface(
        modifier = Modifier.clickable {
            haptics.tick()
            onClick()
        },
        shape = RoundedCornerShape(4.dp),
        color = if (selected) colors.signal else palette.tileFlat,
        border = BorderStroke(1.dp, if (selected) colors.signal else palette.seam)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = if (selected) colors.onKey else palette.ink,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpaceChips(record: MemoryRecord, spaces: List<Space>, onAssignSpace: (Long) -> Unit) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    val haptics = rememberKistHaptics()
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        spaces.forEach { space ->
            val selected = space.id == record.space.id
            Surface(
                modifier = Modifier.clickable {
                    haptics.tick()
                    onAssignSpace(space.id)
                },
                shape = RoundedCornerShape(4.dp),
                color = if (selected) colors.signal else palette.tileFlat,
                border = BorderStroke(1.dp, if (selected) colors.signal else palette.seam)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                        color = if (selected) colors.onKey else palette.ink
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

/**
 * Cleans up occasional LLM caption/summary echoes stored as `"Sentence A · Sentence B"` where the two
 * `·`-separated clauses say essentially the same thing (≥65% word overlap). Multi-part structured facts
 * (store · total · date) have near-zero overlap and pass through untouched.
 */
internal fun dedupeSummaryEcho(summary: String): String {
    val parts = summary.split(" · ").map(String::trim).filter(String::isNotEmpty)
    if (parts.size < 2) return summary.trim()
    val kept = mutableListOf<String>()
    val keptWordSets = mutableListOf<Set<String>>()
    for (part in parts) {
        val words = summaryWords(part)
        val duplicateOfExisting = words.size >= 4 && keptWordSets.any { existing ->
            val overlap = words.intersect(existing).size
            val denom = minOf(words.size, existing.size).coerceAtLeast(1)
            overlap.toFloat() / denom >= 0.65f
        }
        if (!duplicateOfExisting) {
            kept += part
            keptWordSets += words
        }
    }
    return kept.joinToString(" · ")
}

private fun summaryWords(text: String): Set<String> =
    text.lowercase()
        .split(Regex("""[^\p{L}\p{N}]+"""))
        .filter { it.length >= 3 }
        .toSet()

/** `12345` bytes -> `12,1 kB` (decimal comma). */
private fun formatKb(bytes: Long): String {
    val tenths = (bytes * 10 + 512) / 1024
    return "${tenths / 10},${tenths % 10} kB"
}

private val FIT_HERO_TYPES = setOf(MediaType.RECEIPT, MediaType.DOCUMENT, MediaType.TICKET)

private val EVENT_TIME = Regex("""^([01]?\d|2[0-3])[:.]?([0-5]\d)$""")

/** `MON 21 DEC 20:00`, `FRI–SUN 15–17 JAN`, or `DUE 31 DEC`. */
private fun eventValue(event: MemoryEvent): String {
    val start = event.start.date
    fun wd(d: LocalDate) = d.dayOfWeek.getDisplayName(DateTextStyle.SHORT, Locale.ENGLISH).uppercase()
    val month = start.month.getDisplayName(DateTextStyle.SHORT, Locale.ENGLISH).uppercase()
    val end = event.endDate
    val day = if (end != null) "${wd(start)}–${wd(end)} ${start.dayOfMonth}–${end.dayOfMonth}" else "${wd(start)} ${start.dayOfMonth}"
    val year = if (start.year != KistClock.today().year) " ${start.year}" else ""
    val lead = if (event.isDue) "DUE ${start.dayOfMonth}" else day
    return listOfNotNull("$lead $month$year", event.start.time?.toString()).joinToString(" ")
}

/**
 * The memory's spec block, grouped as what / when / where / how: `SPACE | TYPE` and `DATE | EVENT` as paired cells,
 * then PLACE with its small map, then the DETAILS fold. A cell reads its value closed; tapping it opens its picker
 * full width under the pair, with any RESET / NOT AN EVENT / UNDO key on the picker's first line.
 */
@Composable
private fun InspectorSpecBlock(
    record: MemoryRecord,
    spaces: List<Space>,
    palette: Op1Palette,
    openPicker: String?,
    onTogglePicker: (String) -> Unit,
    onClosePicker: () -> Unit,
    onAssignSpace: (Long) -> Unit,
    onSetMediaType: (MediaType?, Boolean) -> Unit,
    dateSuggestions: List<DateSuggestion>,
    onSetDate: (LocalDate?) -> Unit,
    event: MemoryEvent?,
    upcoming: List<EventDate>,
    onSetEvent: ((EventDate?) -> Unit)?,
    onResetEvent: () -> Unit,
    eventSuggestions: List<DateSuggestion>,
    remind: Boolean?,
    onSetRemind: (Boolean) -> Unit,
    onAddToCalendar: (EventDate) -> Unit,
    mapBase: MapBase?,
    knownPlaces: List<KnownPlace>,
    onShowOnMap: () -> Unit,
    detailsOpen: Boolean,
    onToggleDetails: () -> Unit,
    reindexing: Boolean,
    onReindex: () -> Unit
) {
    val colors = LocalKistColors.current
    val today = KistClock.today()
    val hasType = MediaType.choicesFor(record.raw.kind).isNotEmpty()
    val typeUserSet = record.raw.userMediaType != null || record.raw.userKeepsNote
    val hasPlace = PlaceLabels.display(record) != null || (mapBase != null && record.location != null)
    val showDatesFold = onSetEvent == null && upcoming.size > 1
    // Numbers are fixed up front: a counter bumped while composing would drift on recomposition.
    val placeNumber = 5
    val detailsNumber = (if (hasPlace) placeNumber + 1 else placeNumber) + if (showDatesFold) 1 else 0

    SpecIndexCard(palette = palette) {
        // What: Space and type.
        SpecCellPair(
            palette = palette,
            first = SpecCellModel(
                key = PICK_SPACE, number = "01", label = "SPACE", led = Color(record.space.colorHex),
                value = record.space.name
            ),
            second = if (hasType) {
                SpecCellModel(
                    key = PICK_TYPE, number = "02", label = "TYPE",
                    led = if (typeUserSet) colors.signal else colors.muted,
                    value = typeValue(record),
                    note = if (typeUserSet) "SET BY YOU" else null
                )
            } else null,
            openKey = openPicker,
            onToggle = onTogglePicker
        )
        when (openPicker) {
            PICK_SPACE -> SpecPicker(palette) {
                SpaceChips(record, spaces) { id ->
                    onClosePicker()
                    onAssignSpace(id)
                }
            }
            PICK_TYPE -> SpecPicker(
                palette,
                actions = if (typeUserSet) {
                    { PickerKeys("SET BY YOU", "RESET" to { onClosePicker(); onSetMediaType(null, false) }) }
                } else null
            ) {
                TypeChips(record) { type, keepAsNote ->
                    onClosePicker()
                    onSetMediaType(type, keepAsNote)
                }
            }
        }

        // When: the day it belongs to, and the event it is about.
        SpecRule()
        val shownDate = runCatching { LocalDate.parse(record.raw.capturedDate) }.getOrDefault(today)
        val notEvent = record.raw.userEvent?.isNotEvent == true
        SpecCellPair(
            palette = palette,
            first = SpecCellModel(
                key = PICK_DATE, number = "03", label = "DATE",
                led = if (record.raw.isRedated) colors.signal else colors.muted,
                value = record.raw.capturedDate + (inspectorWeekday(record.raw.capturedDate)?.let { " $it" } ?: ""),
                note = when {
                    record.raw.isRedated -> "SET BY YOU"
                    dateSuggestions.isNotEmpty() -> "${dateSuggestions.size} FOUND"
                    else -> null
                }
            ),
            second = if (onSetEvent != null) {
                SpecCellModel(
                    key = PICK_EVENT, number = "04", label = "EVENT",
                    led = if (event?.isUpcoming(today) == true) colors.signal else colors.muted,
                    value = when {
                        notEvent -> "Not an event"
                        event != null -> eventValue(event)
                        else -> "\u2014"
                    },
                    note = if (event?.isSetByUser == true) "SET BY YOU" else null
                )
            } else null,
            openKey = openPicker,
            onToggle = onTogglePicker
        )
        when (openPicker) {
            PICK_DATE -> SpecPicker(
                palette,
                actions = if (record.raw.isRedated) {
                    { PickerKeys("SET BY YOU", "RESET" to { onClosePicker(); onSetDate(null) }) }
                } else null
            ) {
                MemoryDatePicker(
                    current = shownDate,
                    saved = runCatching { LocalDate.parse(record.raw.savedDate) }.getOrDefault(shownDate),
                    suggestions = dateSuggestions,
                    today = today,
                    onPick = { day ->
                        onClosePicker()
                        onSetDate(day)
                    }
                )
            }
            PICK_EVENT -> if (onSetEvent != null) {
                val setEvent: (EventDate?) -> Unit = { start ->
                    onClosePicker()
                    onSetEvent(start)
                }
                val reset = {
                    onClosePicker()
                    onResetEvent()
                }
                SpecPicker(
                    palette,
                    actions = when {
                        notEvent -> { { PickerKeys("NOT AN EVENT", "UNDO" to reset) } }
                        event?.isSetByUser == true -> {
                            { PickerKeys("SET BY YOU", "NOT AN EVENT" to { setEvent(null) }, "RESET" to reset) }
                        }
                        event != null -> { { PickerKeys("FOUND IN TEXT", "NOT AN EVENT" to { setEvent(null) }) } }
                        else -> null
                    }
                ) {
                    // REMIND only matters for an event that is still ahead, and only while reminders are on.
                    if (remind != null && event != null && event.isUpcoming(today)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "REMIND",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.muted,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            SlideSwitch(on = remind, onChange = onSetRemind, name = "Remind")
                        }
                    }
                    EventPicker(record, event, eventSuggestions, onSetEvent = setEvent)
                }
            }
        }
        if (showDatesFold) {
            SpecRule()
            SpecIndexRow(
                number = "05",
                label = "DATES",
                led = colors.ledGreen,
                value = null,
                note = "${upcoming.size} UPCOMING",
                open = true,
                onToggle = null
            ) { UpcomingDates(upcoming, onAddToCalendar) }
        }

        // Where: the place line and the small map under it.
        if (hasPlace) {
            SpecRule()
            PlaceSpecRow(
                number = "%02d".format(placeNumber + if (showDatesFold) 1 else 0),
                record = record,
                mapBase = mapBase,
                knownPlaces = knownPlaces,
                onShowOnMap = onShowOnMap
            )
        }

        // How: source and index, folded.
        SpecRule()
        SpecIndexRow(
            number = "%02d".format(detailsNumber),
            label = "DETAILS",
            led = if (record.derived.failure != null) colors.signal else colors.ledGreen,
            value = null,
            note = record.derived.failure?.let { failureNote(it.stage) } ?: "SOURCE & INDEX",
            open = detailsOpen,
            onToggle = onToggleDetails
        ) { DetailsContent(record, reindexing = reindexing, onReindex = onReindex) }
    }
}

private data class SpecCellModel(
    val key: String,
    val number: String,
    val label: String,
    val led: Color,
    val value: String,
    val note: String? = null
)

/** Two spec cells side by side on one seam; [second] `null` lets [first] run the full width. */
@Composable
private fun SpecCellPair(
    palette: Op1Palette,
    first: SpecCellModel,
    second: SpecCellModel?,
    openKey: String?,
    onToggle: (String) -> Unit
) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        SpecCell(first, open = openKey == first.key, palette = palette, onToggle = { onToggle(first.key) }, modifier = Modifier.weight(1f))
        if (second != null) {
            Box(Modifier.width(1.dp).fillMaxHeight().background(palette.seam))
            SpecCell(second, open = openKey == second.key, palette = palette, onToggle = { onToggle(second.key) }, modifier = Modifier.weight(1f))
        }
    }
}

/**
 * Half-width spec cell, like a labelled field on a TE spec plate: `03 DATE · SET BY YOU` over `● 2026-12-16 WED ▾`.
 * An open cell takes the picker's colour, so cell and picker read as one tab.
 */
@Composable
private fun SpecCell(
    cell: SpecCellModel,
    open: Boolean,
    palette: Op1Palette,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    val haptics = rememberKistHaptics()
    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(if (open) palette.tileAlt else Color.Transparent)
            .clickable {
                haptics.tick()
                onToggle()
            }
            .padding(start = 16.dp, end = 12.dp, top = 9.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text = cell.number, style = MaterialTheme.typography.labelSmall, color = if (open) colors.signal else palette.inkMuted)
            Text(text = cell.label, style = MaterialTheme.typography.labelSmall, color = palette.ink, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (cell.note != null) {
                Text(
                    text = cell.note,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.6.sp),
                    color = if (cell.note == "SET BY YOU") colors.signal else palette.inkMuted,
                    maxLines = 1
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Led(color = cell.led, size = 5.dp)
            Text(
                text = cell.value,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(text = if (open) "▴" else "▾", style = MaterialTheme.typography.labelMedium, color = palette.inkMuted)
        }
    }
}

/** The open cell's picker, full width under its pair; [actions] is its first line (RESET, UNDO, NOT AN EVENT). */
@Composable
private fun SpecPicker(
    palette: Op1Palette,
    actions: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.tileAlt)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        actions?.invoke()
        content()
    }
}

/** `SET BY YOU ............ NOT AN EVENT  RESET`: where the value came from, and the keys that change that. */
@Composable
private fun PickerKeys(source: String, vararg keys: Pair<String, () -> Unit>) {
    val colors = LocalKistColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(text = source, style = MaterialTheme.typography.labelSmall, color = colors.muted, modifier = Modifier.weight(1f))
        keys.forEach { (label, onClick) ->
            FieldTextAction(label = label, color = if (label == "NOT AN EVENT") colors.muted else colors.signal, onClick = onClick)
        }
    }
}

/** EVENT DATE picker (ADR 0023): the ADR 0022 day picker with future days allowed, plus a time. */
@Composable
private fun EventPicker(
    record: MemoryRecord,
    event: MemoryEvent?,
    suggestions: List<DateSuggestion>,
    onSetEvent: (EventDate?) -> Unit
) {
    val colors = LocalKistColors.current
    val today = KistClock.today()
    val detected = remember(record) { EventResolver.detect(record, today) }
    var timeText by remember(record.raw.id, event) { mutableStateOf(event?.start?.time?.toString().orEmpty()) }
    val current = event?.start?.date ?: today
    MemoryDatePicker(
        current = current,
        saved = detected?.start?.date ?: current,
        suggestions = suggestions,
        today = today,
        allowFuture = true,
        savedLabel = if (detected != null) "DETECTED" else "TODAY",
        alwaysSettable = true,
        beforeSet = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "TIME",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Op1OledTextField(
                    value = timeText,
                    onValueChange = { typed -> timeText = typed.filter { it.isDigit() || it == ':' || it == '.' }.take(5) },
                    cursorColor = colors.signal,
                    textStyle = MaterialTheme.typography.titleMedium.copy(color = colors.displayInk),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(96.dp)
                )
                FieldTextAction(label = "ALL DAY", color = if (timeText.isBlank()) colors.signal else colors.muted, onClick = { timeText = "" })
            }
        },
        onPick = { day ->
            val time = EVENT_TIME.find(timeText.trim())?.let { m ->
                java.time.LocalTime.of(m.groupValues[1].toInt(), m.groupValues[2].toInt())
            }
            onSetEvent(EventDate(day, time))
        }
    )
}

/** `05 PLACE ● HOME  MAPS APP ↗` over the small still map (tap opens the Vault map). */
@Composable
private fun PlaceSpecRow(
    number: String,
    record: MemoryRecord,
    mapBase: MapBase?,
    knownPlaces: List<KnownPlace>,
    onShowOnMap: () -> Unit
) {
    val palette = op1Palette()
    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = if (mapBase != null && record.location != null) 12.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(text = number, style = MaterialTheme.typography.labelSmall, color = palette.inkMuted)
            Text(
                text = "PLACE",
                style = MaterialTheme.typography.labelSmall,
                color = palette.ink,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(58.dp)
            )
            Box(Modifier.weight(1f)) { PlaceStrip(record) }
        }
        if (mapBase != null) {
            Box(Modifier.padding(horizontal = 16.dp)) {
                InspectorMiniMap(record, mapBase, knownPlaces, onShowOnMap = onShowOnMap)
            }
        }
    }
}

/** `● READ FAILED  IOException: cannot decode image  ↻ RE-INDEX`, at the top of the sheet. */
@Composable
private fun FailureStrip(failure: EnrichmentFailure, palette: Op1Palette, reindexing: Boolean, onReindex: () -> Unit) {
    val colors = LocalKistColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.tileAlt)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Led(color = colors.signal, size = 5.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = failureNote(failure.stage),
                style = MaterialTheme.typography.labelSmall,
                color = colors.signal,
                fontWeight = FontWeight.Bold
            )
            if (failure.reason.isNotBlank()) {
                Text(
                    text = failure.reason,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        FieldTextAction(
            label = if (reindexing) "RE-INDEXING…" else "↻ RE-INDEX",
            color = colors.signal,
            enabled = !reindexing,
            onClick = onReindex
        )
    }
}
