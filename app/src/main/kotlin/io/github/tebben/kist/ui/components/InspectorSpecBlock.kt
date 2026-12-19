package io.github.tebben.kist.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.model.DateSuggestion
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryEvent
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.ui.map.MapBase
import io.github.tebben.kist.ui.theme.LocalKistColors
import java.time.LocalDate

// The memory inspector's spec block: paired SPACE | TYPE and DATE | EVENT cells, their pickers, and numbered spec rows.

/**
 * The memory's spec block, grouped as what / when / where / how: `SPACE | TYPE` and `DATE | EVENT` as paired cells,
 * then PLACE with its small map, then the DETAILS fold. A cell reads its value closed; tapping it opens its picker
 * full width under the pair, with any RESET / NOT AN EVENT / UNDO key on the picker's first line.
 */
@Composable
internal fun InspectorSpecBlock(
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
