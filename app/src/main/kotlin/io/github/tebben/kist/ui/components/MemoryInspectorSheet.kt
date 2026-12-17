package io.github.tebben.kist.ui.components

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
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
import io.github.tebben.kist.ui.theme.LocalKistColors
import kotlinx.coroutines.delay
import java.io.File

/** Prototype switch for the sheet look; screenshot tests flip it to compare options. */
internal enum class InspectorSheetStyle { CURRENT, DIM, RAISED, LID, PLAIN, SLIM }

internal var inspectorSheetStyle: InspectorSheetStyle = InspectorSheetStyle.CURRENT

/** Draws a hairline along the sheet's rounded top edge and down both sides. */
private fun Modifier.sheetTopEdge(color: Color): Modifier = drawBehind {
    if (color.alpha == 0f) return@drawBehind
    val r = 28.dp.toPx()
    val stroke = 1.dp.toPx()
    val inset = stroke / 2
    val path = androidx.compose.ui.graphics.Path().apply {
        moveTo(inset, size.height)
        lineTo(inset, r)
        arcTo(androidx.compose.ui.geometry.Rect(inset, inset, inset + 2 * r, inset + 2 * r), 180f, 90f, false)
        lineTo(size.width - inset - r, inset)
        arcTo(androidx.compose.ui.geometry.Rect(size.width - inset - 2 * r, inset, size.width - inset, inset + 2 * r), 270f, 90f, false)
        lineTo(size.width - inset, size.height)
    }
    drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
}

/** Plain lid: a recessed band with only the drag handle, a hairline under it. */
@Composable
private fun PlainLid(slim: Boolean) {
    val colors = LocalKistColors.current
    Column(Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (slim) 20.dp else 32.dp)
                .background(colors.recessed),
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.width(32.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(colors.muted.copy(alpha = 0.7f)))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
        Spacer(Modifier.height(12.dp))
    }
}

/** Option C header: a recessed lid band with a ribbed grip and a label, like the top plate of an instrument. */
@Composable
private fun InspectorLid(record: MemoryRecord) {
    val colors = LocalKistColors.current
    Column(Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.recessed)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.align(Alignment.CenterStart),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Led(color = colors.ledGreen, size = 5.dp)
                Text(
                    text = "INSPECT · ${record.raw.code}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.ink,
                    fontWeight = FontWeight.Bold
                )
            }
            Column(
                modifier = Modifier.align(Alignment.Center),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                repeat(3) { Box(Modifier.width(28.dp).height(1.dp).background(colors.muted)) }
            }
            Text(
                text = "▾ CLOSE",
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
                modifier = Modifier.align(Alignment.CenterEnd)
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
        Spacer(Modifier.height(12.dp))
    }
}

/**
 * Memory Inspector bottom sheet: content, place, tags, actions, Space & Type controls up front, and a
 * collapsible ADR 0002 `DETAILS · SOURCE & INDEX` audit drawer at the bottom.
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
    val context = LocalContext.current
    var isEditing by remember(record.raw.id) { mutableStateOf(false) }
    var confirmDelete by remember(record.raw.id) { mutableStateOf(false) }
    var detailsOpen by remember(record.raw.id) { mutableStateOf(false) }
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

    val style = inspectorSheetStyle
    val container = if (style == InspectorSheetStyle.RAISED) colors.card else colors.canvas
    val edge = when (style) {
        InspectorSheetStyle.CURRENT -> Color.Transparent
        InspectorSheetStyle.DIM -> colors.border
        else -> colors.muted.copy(alpha = 0.6f)
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = container,
        contentColor = colors.ink,
        scrimColor = when (style) {
            InspectorSheetStyle.CURRENT -> androidx.compose.material3.BottomSheetDefaults.ScrimColor
            else -> Color.Black.copy(alpha = 0.72f)
        },
        dragHandle = if (style == InspectorSheetStyle.CURRENT) {
            { androidx.compose.material3.BottomSheetDefaults.DragHandle() }
        } else null
    ) {
      Column(Modifier.fillMaxWidth().background(container).sheetTopEdge(edge)) {
        if (style == InspectorSheetStyle.LID) InspectorLid(record)
        else if (style == InspectorSheetStyle.PLAIN || style == InspectorSheetStyle.SLIM) PlainLid(slim = style == InspectorSheetStyle.SLIM)
        else if (style != InspectorSheetStyle.CURRENT) {
            Box(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 18.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(32.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(colors.muted.copy(alpha = 0.7f)))
            }
        }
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
                    onAddToCalendar = onAddToCalendar
                )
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
                    onDelete = { confirmDelete = true }
                )
            }

            if (duplicates.isNotEmpty()) DuplicatesCard(duplicates, onOpenMemory)

            var sectionIndex = 1
            fun nextNumber(): String = "%02d".format(sectionIndex++)

            AssignSpaceCard(
                number = nextNumber(),
                record = record,
                spaces = spaces,
                onAssignSpace = onAssignSpace
            )
            if (MediaType.choicesFor(record.raw.kind).isNotEmpty()) {
                MediaTypeCard(
                    number = nextNumber(),
                    record = record,
                    onSetMediaType = onSetMediaType
                )
            }
            if (upcoming.size > 1) {
                UpcomingDatesCard(
                    number = nextNumber(),
                    dates = upcoming,
                    onAddToCalendar = onAddToCalendar
                )
            }
            DetailsFoldCard(
                number = nextNumber(),
                record = record,
                open = detailsOpen,
                onToggle = { detailsOpen = !detailsOpen }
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
    onAddToCalendar: (EventDate) -> Unit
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
                label = "MAP ↗",
                color = colors.signal,
                onClick = { PlaceMapOpener.open(context, location.latitude, location.longitude) }
            )
        }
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
    onDelete: () -> Unit
) {
    val colors = LocalKistColors.current
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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

/** Prototype switch for the details fold look; screenshot tests flip it to compare options. */
internal enum class DetailsFoldStyle { CURRENT, RAISED, KEYCAP, TAB }

internal var detailsFoldStyle: DetailsFoldStyle = DetailsFoldStyle.CURRENT

/**
 * Collapsible ADR 0002 technical audit fold: keeps raw-vs-derived provenance (`SOURCE · IMMUTABLE`
 * and `INDEX · RE-INDEXABLE`) one tap away without cluttering everyday reading or Inbox triage.
 */
@Composable
private fun DetailsFoldCard(number: String, record: MemoryRecord, open: Boolean, onToggle: () -> Unit) {
    when (detailsFoldStyle) {
        DetailsFoldStyle.CURRENT -> DetailsFoldCurrent(number, record, open, onToggle)
        DetailsFoldStyle.RAISED -> DetailsFoldRaised(number, record, open, onToggle)
        DetailsFoldStyle.KEYCAP -> DetailsFoldKeycap(number, record, open, onToggle)
        DetailsFoldStyle.TAB -> DetailsFoldTab(number, record, open, onToggle)
    }
}

@Composable
private fun DetailsFoldCurrent(number: String, record: MemoryRecord, open: Boolean, onToggle: () -> Unit) {
    val colors = LocalKistColors.current
    InspectorCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(text = number, style = MaterialTheme.typography.labelSmall, color = colors.muted)
            Led(color = colors.ledGreen, size = 5.dp)
            Text(
                text = "DETAILS · SOURCE & INDEX",
                style = MaterialTheme.typography.labelSmall,
                color = colors.ink,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (open) "▴" else "▾",
                style = MaterialTheme.typography.labelMedium,
                color = colors.muted
            )
        }
        if (open) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.card)
                    .border(1.dp, colors.border, RoundedCornerShape(6.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) { DetailsFoldBody(record) }
        }
    }
}

/** Option A: the whole fold is one raised plate (card tone + hairline), header and body inside it. */
@Composable
private fun DetailsFoldRaised(number: String, record: MemoryRecord, open: Boolean, onToggle: () -> Unit) {
    val colors = LocalKistColors.current
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .clip(shape)
            .background(colors.recessed)
            .border(1.dp, colors.border, shape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(text = number, style = MaterialTheme.typography.labelSmall, color = colors.muted)
            Led(color = colors.ledGreen, size = 5.dp)
            Text(
                text = "DETAILS · SOURCE & INDEX",
                style = MaterialTheme.typography.labelSmall,
                color = colors.ink,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (open) "HIDE ▴" else "SHOW ▾",
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted
            )
        }
        if (open) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
            Column(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) { DetailsFoldBody(record) }
        }
    }
}

/** Option B: a full-width keycap that latches (ink fill) while open; the body sits in a recessed well under it. */
@Composable
private fun DetailsFoldKeycap(number: String, record: MemoryRecord, open: Boolean, onToggle: () -> Unit) {
    val colors = LocalKistColors.current
    val keyShape = RoundedCornerShape(8.dp)
    val fill = if (open) colors.chipActiveBg else colors.card
    val ink = if (open) colors.chipActiveInk else colors.ink
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clip(keyShape)
                .background(fill)
                .border(1.dp, if (open) colors.chipActiveBg else colors.border, keyShape)
                .clickable(onClick = onToggle)
        ) {
            Text(
                text = number,
                style = MaterialTheme.typography.labelSmall,
                color = ink.copy(alpha = 0.6f),
                modifier = Modifier.align(Alignment.TopStart).padding(start = 8.dp, top = 5.dp)
            )
            Led(
                color = colors.ledGreen,
                size = 5.dp,
                modifier = Modifier.align(Alignment.TopEnd).padding(end = 8.dp, top = 8.dp)
            )
            Row(
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "DETAILS · SOURCE & INDEX",
                    style = MaterialTheme.typography.labelMedium,
                    color = ink,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Text(text = if (open) "▴" else "▾", style = MaterialTheme.typography.labelMedium, color = ink)
            }
        }
        if (open) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.recessed)
                    .border(1.dp, colors.border, RoundedCornerShape(6.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) { DetailsFoldBody(record) }
        }
    }
}

/**
 * Option C: a spec-sheet panel with a filled index tab on its top edge, like a section tab in a printed manual.
 * Closed, it still shows a one-line read-off so it looks like a drawer with something in it.
 */
@Composable
private fun DetailsFoldTab(number: String, record: MemoryRecord, open: Boolean, onToggle: () -> Unit) {
    val colors = LocalKistColors.current
    val panelShape = RoundedCornerShape(topStart = 0.dp, topEnd = 8.dp, bottomStart = 8.dp, bottomEnd = 8.dp)
    Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp).clickable(onClick = onToggle)) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                .background(colors.chipActiveBg)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = number,
                style = MaterialTheme.typography.labelSmall,
                color = colors.chipActiveInk.copy(alpha = 0.6f)
            )
            Text(
                text = "DETAILS",
                style = MaterialTheme.typography.labelSmall,
                color = colors.chipActiveInk,
                fontWeight = FontWeight.Bold
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(panelShape)
                .background(colors.card)
                .border(1.dp, colors.chipActiveBg.copy(alpha = 0.55f), panelShape)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Led(color = colors.ledGreen, size = 5.dp)
                Text(
                    text = "SOURCE & INDEX",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.ink,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (open) "HIDE ▴" else "SHOW ▾",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.ink
                )
            }
            if (open) {
                HorizontalDivider(thickness = 1.dp, color = colors.border, modifier = Modifier.padding(vertical = 2.dp))
                DetailsFoldBody(record)
            } else {
                Text(
                    text = "CAPTURED ${record.raw.capturedDate} ${record.raw.capturedTime} · PIPELINE v${record.derived.pipelineVersion}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.DetailsFoldBody(record: MemoryRecord) {
    val colors = LocalKistColors.current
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

/**
 * Lets the user correct the detected type; the pick lives in an overlay and survives re-indexing. Notes get a NOTE
 * chip that keeps them plain even when they read like a recipe.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MediaTypeCard(number: String, record: MemoryRecord, onSetMediaType: (MediaType?, Boolean) -> Unit) {
    val colors = LocalKistColors.current
    val userType = record.raw.userMediaType
    val keepsNote = record.raw.userKeepsNote
    val userSet = userType != null || keepsNote
    InspectorCard {
        CardTitle(
            number = number,
            text = if (userSet) "TYPE · SET BY YOU" else "TYPE · AUTO",
            color = if (userSet) colors.signal else colors.muted,
            trailing = if (userSet) {
                { FieldTextAction(label = "RESET", color = colors.signal, onClick = { onSetMediaType(null, false) }) }
            } else null
        )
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
}

/** Future dates mentioned in the memory, each handed to the calendar app on tap (no calendar permission). */
@Composable
private fun UpcomingDatesCard(number: String, dates: List<EventDate>, onAddToCalendar: (EventDate) -> Unit) {
    val colors = LocalKistColors.current
    InspectorCard {
        CardTitle(number = number, text = "DATES · UPCOMING", color = colors.ledGreen)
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
private fun AssignSpaceCard(number: String, record: MemoryRecord, spaces: List<Space>, onAssignSpace: (Long) -> Unit) {
    val colors = LocalKistColors.current
    InspectorCard {
        CardTitle(number = number, text = "SPACE", color = Color(record.space.colorHex))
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
