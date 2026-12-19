package io.github.tebben.kist.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.engine.EventResolver
import io.github.tebben.kist.core.model.DateSuggestion
import io.github.tebben.kist.core.model.DuplicateMatch
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.ui.map.MapBase
import io.github.tebben.kist.ui.theme.LocalKistColors
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.delay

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
 * Memory Inspector bottom sheet. Top to bottom: the pinned LCD heading, a failure strip when the read failed, the
 * media, the note with its tags, the AI band, then the spec block grouped what / when / where / how (`SPACE | TYPE`,
 * `DATE | EVENT`, `PLACE` with its map, the ADR 0002 `DETAILS` fold). The action keys stay pinned under the scroll.
 * The parts live in the `Inspector*.kt` files next to this one.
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

internal const val PICK_SPACE = "space"
internal const val PICK_TYPE = "type"
internal const val PICK_DATE = "date"
internal const val PICK_EVENT = "event"
