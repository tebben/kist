package io.github.tebben.kist.screenshots.mockups

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.core.model.SearchMode
import io.github.tebben.kist.ui.KistTab
import io.github.tebben.kist.ui.Keybed
import io.github.tebben.kist.ui.color
import io.github.tebben.kist.ui.components.DataBlock
import io.github.tebben.kist.ui.components.DataLabel
import io.github.tebben.kist.ui.components.FieldTextAction
import io.github.tebben.kist.ui.components.InspectorChip
import io.github.tebben.kist.ui.components.MemorySlot
import io.github.tebben.kist.ui.components.MetaStyle
import io.github.tebben.kist.ui.components.Op1DayTrackBar
import io.github.tebben.kist.ui.components.Op1PillKey
import io.github.tebben.kist.ui.components.Op1SeamWidth
import io.github.tebben.kist.ui.components.Op1TileCorner
import io.github.tebben.kist.ui.components.Op1UnibodyHeader
import io.github.tebben.kist.ui.components.Op1UnibodySideRail
import io.github.tebben.kist.ui.components.SheetLid
import io.github.tebben.kist.ui.components.SlotPreviewText
import io.github.tebben.kist.ui.components.SpaceMark
import io.github.tebben.kist.ui.components.SpecIndexRow
import io.github.tebben.kist.ui.components.StatusState
import io.github.tebben.kist.ui.components.StatusWord
import io.github.tebben.kist.ui.components.TickerLine
import io.github.tebben.kist.ui.components.op1MicroGrain
import io.github.tebben.kist.ui.components.op1OledGlass
import io.github.tebben.kist.ui.components.op1Palette
import io.github.tebben.kist.ui.components.op1RecessedBezel
import io.github.tebben.kist.ui.components.op1ReelBackground
import io.github.tebben.kist.ui.components.op1TopCatchlight
import io.github.tebben.kist.ui.theme.LocalKistColors
import io.github.tebben.kist.ui.vault.FilterKey
import io.github.tebben.kist.ui.vault.SearchModeKey
import io.github.tebben.kist.ui.vault.SpaceFilterChip
import io.github.tebben.kist.ui.vault.VaultEmptyState
import io.github.tebben.kist.ui.vault.VaultSearchField
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.TextStyle as DateTextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/*
 * Mockups for the DATES view of the Vault (events overview). Test source set only: every piece is a real
 * Kist composable (deck shell, OLED header, keybed, day bars, 80 dp memory slot, data blocks, spec rows,
 * inspector chips); only the DATES-specific arrangement is new here.
 */

/** One memory on the DATES reel: its event day (or range / due date) and what the slot body says. */
data class DateRow(
    val record: MemoryRecord,
    val date: LocalDate,
    val time: LocalTime? = null,
    val endDate: LocalDate? = null,
    val due: Boolean = false,
    val title: String = record.raw.text,
    /** Second line, e.g. the invoice amount; the amount part renders in receipt green. */
    val amount: String? = null,
    val amountNote: String? = null
) {
    val lastDay: LocalDate get() = endDate ?: date
}

data class DateSection(val key: String, val title: String, val isToday: Boolean, val rows: List<DateRow>)

private fun month(date: LocalDate): String = date.month.getDisplayName(DateTextStyle.SHORT, Locale.ENGLISH).uppercase()
private fun weekday(date: LocalDate): String = date.dayOfWeek.getDisplayName(DateTextStyle.SHORT, Locale.ENGLISH).uppercase()

/**
 * Chronological reel, oldest at the top: past months, then a TODAY bar (always there, it marks "now"), TOMORROW,
 * THIS WEEKEND, NEXT WEEK, then months with year.
 */
fun buildDateSections(rows: List<DateRow>, today: LocalDate): List<DateSection> {
    val tomorrow = today.plusDays(1)
    val weekendStart = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))
    val nextMonday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
    fun bucket(row: DateRow): Pair<String, String> {
        val d = row.date
        return when {
            row.lastDay.isBefore(today) -> "p-${YearMonth.from(d)}" to "${month(d)} ${d.year}"
            !d.isAfter(today) -> "today" to "TODAY"
            d == tomorrow -> "tomorrow" to "TOMORROW"
            !d.isBefore(weekendStart) && !d.isAfter(weekendStart.plusDays(1)) -> "weekend" to "THIS WEEKEND"
            !d.isBefore(nextMonday) && d.isBefore(nextMonday.plusDays(7)) -> "next-week" to "NEXT WEEK"
            else -> "f-${YearMonth.from(d)}" to "${month(d)} ${d.year}"
        }
    }
    val sorted = rows.sortedWith(compareBy<DateRow> { it.date }.thenBy { it.time ?: LocalTime.MIN })
    val sections = linkedMapOf<String, Pair<String, MutableList<DateRow>>>()
    val past = sorted.filter { it.lastDay.isBefore(today) }
    val ahead = sorted - past.toSet()
    past.forEach { row -> bucket(row).let { (k, t) -> sections.getOrPut(k) { t to mutableListOf() }.second.add(row) } }
    sections.getOrPut("today") { "TODAY" to mutableListOf() }
    ahead.forEach { row -> bucket(row).let { (k, t) -> sections.getOrPut(k) { t to mutableListOf() }.second.add(row) } }
    return sections.map { (k, v) -> DateSection(k, v.first, k == "today", v.second) }
}

/** `ALL DAY` / `IN 3H` today, `IN 1D` … ahead, `null` once past (the bar already says when). */
fun countdown(row: DateRow, today: LocalDate, now: LocalTime): String? {
    if (row.lastDay.isBefore(today)) return null
    if (!row.date.isAfter(today)) {
        val t = row.time ?: return "ALL DAY"
        val hours = ChronoUnit.HOURS.between(now, t)
        return if (hours <= 0) "NOW" else "IN ${hours}H"
    }
    return "IN ${ChronoUnit.DAYS.between(today, row.date)}D"
}

/** The K·01 deck frame exactly as KistApp builds it: OLED header, content, 3-key keybed, side rail. */
@Composable
fun MockDeck(
    activeTab: KistTab,
    ticker: TickerLine,
    counter: Int,
    counterLabel: String = "MEM",
    counterColor: Color? = null,
    content: @Composable () -> Unit
) {
    val palette = op1Palette()
    val colors = LocalKistColors.current
    val isLightChassis = palette.chassis.luminance() > 0.5f
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.chassis)
            .op1MicroGrain(if (isLightChassis) 0.058f else 0.048f, coarse = true)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(start = 7.dp, end = 5.dp, top = 4.dp, bottom = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .op1RecessedBezel(palette, cornerRadius = 6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.seam)
                    .padding(Op1SeamWidth),
                verticalArrangement = Arrangement.spacedBy(Op1SeamWidth)
            ) {
                Op1UnibodyHeader(
                    modeIndex = activeTab.ordinal,
                    modeColor = activeTab.color(),
                    counterLabel = counterLabel,
                    counter = counter,
                    counterColor = counterColor ?: colors.displayInk,
                    clock = KistClock.time().toString().take(5),
                    dateStamp = KistClock.today().toString(),
                    ticker = ticker,
                    statuses = listOf(
                        StatusWord("AI", StatusState.OFF),
                        StatusWord("OCR", StatusState.OFF),
                        StatusWord("GPS", StatusState.OFF),
                        StatusWord("LOCK", StatusState.OFF)
                    ),
                    busy = false,
                    busyLabel = null,
                    engineReady = false,
                    compact = true,
                    onOpenEngine = {},
                    onToggleStyle = {}
                )
                Box(Modifier.weight(1f)) { content() }
                Keybed(activeTab = activeTab, onSelect = {})
            }
            Op1UnibodySideRail(accentColor = activeTab.color(), scrollProgress = { 0.62f })
        }
    }
}

enum class VaultView(val label: String) { LIST("LIST"), MAP("MAP"), DATES("DATES") }

/** Vault in DATES view: the date reel above the unchanged dock (filters, view key, search). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DatesVault(
    sections: List<DateSection>,
    listState: LazyListState,
    query: String = "",
    viewKeyOpen: Boolean = false,
    emptyText: String? = null
) {
    val palette = op1Palette()
    val colors = LocalKistColors.current
    val today = KistClock.today()
    val now = KistClock.time()
    Column(
        modifier = Modifier.fillMaxSize().background(palette.seam),
        verticalArrangement = Arrangement.spacedBy(Op1SeamWidth)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(Op1TileCorner))
                .op1ReelBackground(palette),
            contentPadding = PaddingValues(0.dp)
        ) {
            sections.forEach { section ->
                stickyHeader(key = "h-${section.key}") {
                    Op1DayTrackBar(
                        title = section.title,
                        trailing = "",
                        accentTrailing = section.isToday,
                        accentColor = colors.find
                    )
                }
                items(section.rows, key = { "${it.record.raw.id}-${it.date}" }) { row ->
                    DateSlot(row, today, now)
                }
                if (section.isToday && emptyText != null) {
                    item(key = "empty") { VaultEmptyState(emptyText) }
                }
            }
        }
        VaultDock(query = query, viewKeyOpen = viewKeyOpen, view = VaultView.DATES)
    }
}

/** The Vault dock with the 3-way view key; opening it folds LIST · MAP · DATES out like the ▾ filters. */
@Composable
fun VaultDock(query: String, viewKeyOpen: Boolean, view: VaultView) {
    val palette = op1Palette()
    val isLightTile = palette.tileFlat.luminance() > 0.5f
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Op1SeamWidth)) {
        if (viewKeyOpen) Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Op1TileCorner))
                .background(palette.tileFlat)
                .op1TopCatchlight(isLightTile)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            VaultView.entries.forEach { v ->
                SpaceFilterChip(label = v.label, dotColor = null, selected = v == view, onClick = {})
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Op1SeamWidth),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterKey(label = "ALL SPACES", dotColor = null, active = false, open = false, onClick = {}, modifier = Modifier.weight(1f))
            FilterKey(label = "ALL TYPES", dotColor = null, active = false, open = false, onClick = {}, modifier = Modifier.weight(1f))
            ViewKey(view = view, open = viewKeyOpen)
        }
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(Op1SeamWidth),
            verticalAlignment = Alignment.CenterVertically
        ) {
            VaultSearchField(
                query = query,
                searchMode = SearchMode.MIX,
                isSearchInProgress = false,
                onQueryChange = {},
                onFocusChanged = {},
                onSearchSubmit = {},
                modifier = Modifier.weight(1f)
            )
            SearchModeKey(mode = SearchMode.MIX, onClick = {})
        }
    }
}

/** LIST ▾ / MAP ▾ / DATES ▾: one key; a view is not a filter, so only its dot lights (yellow) off the default LIST. */
@Composable
fun ViewKey(view: VaultView, open: Boolean) {
    val colors = LocalKistColors.current
    val active = view != VaultView.LIST
    Op1PillKey(
        onClick = {},
        dotColor = colors.find,
        dotBright = active || open,
        height = 40.dp,
        pillHeight = 30.dp,
        modifier = Modifier.width(88.dp)
    ) { ink ->
        Text(
            text = view.label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            fontWeight = FontWeight.Bold,
            color = ink,
            maxLines = 1
        )
        Text(text = if (open) "▴" else "▾", style = MaterialTheme.typography.labelSmall, color = ink)
    }
}

/** The 80 dp memory slot with the event date as its lead tile and a countdown in the header row. */
@Composable
fun DateSlot(row: DateRow, today: LocalDate, now: LocalTime) {
    val colors = LocalKistColors.current
    MemorySlot(
        record = row.record,
        onClick = {},
        lead = { DateTile(row, today) },
        header = { DateHeaderRow(row, countdown(row, today, now)) }
    ) {
        if (row.amount != null) {
            Text(
                text = row.title,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 19.5.sp),
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = colors.ledGreen)) { append(row.amount) }
                    if (row.amountNote != null) append(" · ${row.amountNote}")
                },
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                color = colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        } else {
            SlotPreviewText(text = row.title, maxLines = 2)
        }
    }
}

/** Calendar readout: weekday (DUE for a due date, the weekday span for a range) over the day and `DEC 20:00`. */
@Composable
fun androidx.compose.foundation.layout.BoxScope.DateTile(row: DateRow, today: LocalDate) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    val upcoming = !row.lastDay.isBefore(today)
    val top = when {
        row.due -> "DUE"
        row.endDate != null -> "${weekday(row.date)}–${weekday(row.endDate)}"
        row.date == today -> "TODAY"
        else -> weekday(row.date)
    }
    val day = if (row.endDate != null) "${row.date.dayOfMonth}–${row.endDate.dayOfMonth}" else row.date.dayOfMonth.toString()
    val far = row.date.isAfter(today.plusMonths(11)) || row.date.year < today.year
    DataBlock {
        DataLabel(top, color = if (upcoming) colors.signal else null)
        Text(
            text = day,
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = if (row.endDate != null) 20.sp else 26.sp,
                lineHeight = 27.sp
            ),
            color = if (upcoming) palette.ink else palette.inkMuted,
            maxLines = 1,
            softWrap = false
        )
        DataLabel(listOfNotNull(month(row.date), if (far) row.date.year.toString() else row.time?.toString()).joinToString(" "))
    }
}

/** `IN 3D  ◎ HOME` left, Space right; past rows keep only place and Space. */
@Composable
fun DateHeaderRow(row: DateRow, countdown: String?) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    val isLight = palette.tileFlat.luminance() > 0.5f
    val place = PlaceLabels.display(row.record)
    val pinTint = colors.ledGreen.copy(alpha = if (isLight) 0.85f else 0.78f)
    Row(
        modifier = Modifier.fillMaxWidth().height(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = buildAnnotatedString {
                if (countdown != null) {
                    withStyle(SpanStyle(color = palette.ink, fontWeight = FontWeight.Bold)) { append(countdown) }
                }
                if (place != null) {
                    if (countdown != null) append("  ")
                    withStyle(SpanStyle(color = pinTint)) { append("◎ ") }
                    append(place.uppercase())
                }
            },
            style = MetaStyle(),
            color = palette.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        SpaceMark(row.record.space, palette)
    }
}

// ── Inspector: EVENT spec row ────────────────────────────────────────────────────────────────────────────

sealed interface EventState {
    data class Detected(val value: String, val source: String) : EventState
    data object Empty : EventState
    data class SetByYou(val value: String) : EventState
    data object Removed : EventState
}

/**
 * `03 EVENT ● MON 21 DEC 20:00  NOT AN EVENT ▾`. ▾ opens the EVENT DATE picker; the line under it says where the
 * date came from and hands it to the calendar app.
 */
@Composable
fun EventSpecRow(number: String, state: EventState) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    Column(Modifier.fillMaxWidth()) {
        SpecIndexRow(
            number = number,
            label = "EVENT",
            led = when (state) {
                is EventState.Detected, is EventState.SetByYou -> colors.signal
                else -> colors.muted
            },
            value = when (state) {
                is EventState.Detected -> state.value
                is EventState.SetByYou -> state.value
                else -> "—"
            },
            note = when (state) {
                is EventState.SetByYou -> "SET BY YOU"
                EventState.Removed -> "NOT AN EVENT"
                else -> null
            },
            open = false,
            onToggle = {},
            trailing = if (state is EventState.Detected) {
                { FieldTextAction(label = "NOT AN EVENT", color = palette.inkMuted, onClick = {}) }
            } else null
        ) {}
        val panel: (@Composable ColumnScope.() -> Unit)? = when (state) {
            is EventState.Detected -> {
                {
                    PanelLine(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = palette.inkMuted)) { append("FROM TEXT  ") }
                            withStyle(SpanStyle(color = colors.ink)) { append("\u201c${state.source}\u201d") }
                        }
                    )
                    PanelAction("ADD TO CALENDAR ↗", colors.ink)
                }
            }
            is EventState.SetByYou -> {
                { PanelAction("ADD TO CALENDAR ↗", colors.ink) }
            }
            EventState.Removed -> {
                {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Removed from DATES",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.inkMuted,
                            modifier = Modifier.weight(1f)
                        )
                        PanelAction("UNDO", colors.signal)
                    }
                }
            }
            EventState.Empty -> null
        }
        if (panel != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.tileAlt)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = panel
            )
        }
    }
}

@Composable
private fun PanelLine(text: androidx.compose.ui.text.AnnotatedString) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun PanelAction(label: String, color: Color) {
    Text(text = label, style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.Bold)
}

// ── EVENT DATE picker ────────────────────────────────────────────────────────────────────────────────────

data class PickerState(
    val selected: LocalDate,
    val time: String?,
    /** Dates read from the text; pairs of an ambiguous `02-03` share a group and show `OR` between them. */
    val found: List<Pair<LocalDate, Int>>
)

/** K·01 bottom sheet: OLED readout, found dates first, then year, month, Monday-first days, time, NO EVENT / DONE. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventDatePickerSheet(state: PickerState) {
    val palette = op1Palette()
    val colors = LocalKistColors.current
    val lightTheme = colors.canvas.luminance() > 0.5f
    ModalBottomSheet(
        onDismissRequest = {},
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        containerColor = palette.chassis,
        contentColor = palette.ink,
        scrimColor = Color.Black.copy(alpha = 0.72f),
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.chassis)
                .op1MicroGrain(if (lightTheme) 0.058f else 0.048f, coarse = true)
                .navigationBarsPadding()
        ) {
            SheetLid(palette)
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
                PickerReadout(state)
                PickerTile {
                    TileLabel("FOUND IN TEXT")
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.found.forEachIndexed { i, (date, group) ->
                            if (i > 0) {
                                if (state.found[i - 1].second == group) {
                                    Text("OR", style = MaterialTheme.typography.labelSmall, color = palette.inkMuted)
                                } else {
                                    Spacer(Modifier.width(8.dp))
                                }
                            }
                            InspectorChip(
                                label = "${date.dayOfMonth} ${month(date)}",
                                selected = date == state.selected,
                                onClick = {}
                            )
                        }
                    }
                }
                PickerTile {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TileLabel("YEAR", Modifier.weight(1f))
                        StepKey("◀")
                        Text(
                            text = state.selected.year.toString(),
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.ink,
                            modifier = Modifier.padding(horizontal = 14.dp)
                        )
                        StepKey("▶")
                    }
                    MonthGrid(state.selected)
                }
                PickerTile { DayGrid(state.selected) }
                PickerTile {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TileLabel("TIME", Modifier.weight(1f))
                        TimeField(state.time)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Op1SeamWidth)) {
                    Op1PillKey(onClick = {}, height = 48.dp, pillHeight = 34.dp, modifier = Modifier.weight(1f)) { ink ->
                        Text("no event", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
                    }
                    Op1PillKey(
                        onClick = {},
                        dotColor = colors.signal,
                        dotBright = true,
                        height = 48.dp,
                        pillHeight = 34.dp,
                        modifier = Modifier.weight(1f)
                    ) { ink ->
                        Text("done", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerReadout(state: PickerState) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Op1TileCorner))
            .background(colors.display)
            .op1OledGlass()
            .border(1.dp, palette.oledRim, RoundedCornerShape(Op1TileCorner))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "EVENT DATE",
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.9.sp),
            color = colors.signal,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = colors.displayMuted)) { append(weekday(state.selected) + "  ") }
                append(state.selected.toString())
                if (state.time != null) append("  " + state.time)
            },
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
            color = colors.displayInk,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun PickerTile(content: @Composable ColumnScope.() -> Unit) {
    val palette = op1Palette()
    val isLight = palette.tileFlat.luminance() > 0.5f
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Op1TileCorner))
            .background(palette.tileFlat)
            .op1TopCatchlight(isLight)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
        content = content
    )
}

@Composable
private fun TileLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = op1Palette().inkMuted,
        fontWeight = FontWeight.Bold,
        modifier = modifier
    )
}

@Composable
private fun StepKey(glyph: String) {
    val palette = op1Palette()
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(palette.mediaWell)
            .border(1.dp, palette.seam, RoundedCornerShape(4.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(glyph, style = MaterialTheme.typography.labelSmall, color = palette.ink)
    }
}

@Composable
private fun MonthGrid(selected: LocalDate) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        (1..12).chunked(6).forEach { months ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                months.forEach { m ->
                    val label = java.time.Month.of(m).getDisplayName(DateTextStyle.SHORT, Locale.ENGLISH).uppercase()
                    GridCell(label, selected = m == selected.monthValue, modifier = Modifier.weight(1f), height = 30.dp)
                }
            }
        }
    }
}

@Composable
private fun DayGrid(selected: LocalDate) {
    val palette = op1Palette()
    val first = selected.withDayOfMonth(1)
    val lead = first.dayOfWeek.value - 1
    val days = YearMonth.from(selected).lengthOfMonth()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row {
            listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU").forEach {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = palette.inkMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        val cells = List(lead) { null } + (1..days).toList()
        cells.chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (0 until 7).forEach { i ->
                    val d = week.getOrNull(i)
                    if (d == null) {
                        Spacer(Modifier.weight(1f).height(34.dp))
                    } else {
                        DayCell(d, selected = d == selected.dayOfMonth, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun GridCell(label: String, selected: Boolean, modifier: Modifier, height: androidx.compose.ui.unit.Dp) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = modifier
            .height(height)
            .clip(shape)
            .background(if (selected) colors.signal else palette.mediaWell)
            .border(1.dp, if (selected) colors.signal else palette.seam.copy(alpha = 0.5f), shape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) colors.onKey else palette.ink,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
        )
    }
}

/** Days are plain figures on the plate; only the chosen one is a lit orange key. */
@Composable
private fun DayCell(day: Int, selected: Boolean, modifier: Modifier) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    Box(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(if (selected) colors.signal else Color.Transparent),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = day.toString(),
            style = MaterialTheme.typography.bodyMedium,
            color = if (selected) colors.onKey else palette.ink,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
        )
    }
}

@Composable
private fun TimeField(time: String?) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    Row(
        modifier = Modifier
            .width(112.dp)
            .clip(RoundedCornerShape(Op1TileCorner))
            .background(colors.display)
            .op1OledGlass()
            .border(1.dp, palette.oledRim, RoundedCornerShape(Op1TileCorner))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = time ?: "--:--",
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 15.sp),
            color = if (time != null) colors.displayInk else colors.displayMuted,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
        Box(Modifier.size(width = 8.dp, height = 15.dp).background(colors.signal))
    }
}
