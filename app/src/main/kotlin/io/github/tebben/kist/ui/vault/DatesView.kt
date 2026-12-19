package io.github.tebben.kist.ui.vault

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.engine.AgendaSection
import io.github.tebben.kist.core.engine.DatedMemory
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.ui.components.DataBlock
import io.github.tebben.kist.ui.components.DataLabel
import io.github.tebben.kist.ui.components.MemorySlot
import io.github.tebben.kist.ui.components.MetaStyle
import io.github.tebben.kist.ui.components.Op1DayTrackBar
import io.github.tebben.kist.ui.components.Op1PillKey
import io.github.tebben.kist.ui.components.Op1TileCorner
import io.github.tebben.kist.ui.components.SlotPreviewText
import io.github.tebben.kist.ui.components.SpaceMark
import io.github.tebben.kist.ui.components.op1Palette
import io.github.tebben.kist.ui.components.op1ReelBackground
import io.github.tebben.kist.ui.components.slotBodyText
import io.github.tebben.kist.ui.theme.LocalKistColors
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle as DateTextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** The Vault's three views: the memory list, the map (ADR 0017) and the DATES agenda of events. */
enum class VaultView(val label: String) { LIST("LIST"), MAP("MAP"), DATES("DATES") }

private fun month(date: LocalDate): String = date.month.getDisplayName(DateTextStyle.SHORT, Locale.ENGLISH).uppercase()
private fun weekday(date: LocalDate): String = date.dayOfWeek.getDisplayName(DateTextStyle.SHORT, Locale.ENGLISH).uppercase()

/** `ALL DAY` / `IN 3H` today, `IN 1D` … ahead, `null` once past (the bar already says when). */
internal fun countdown(row: DatedMemory, today: LocalDate, now: LocalTime): String? {
    val event = row.event
    if (event.lastDate.isBefore(today)) return null
    if (!event.start.date.isAfter(today)) {
        val time = event.start.time?.takeIf { event.start.date == today } ?: return "ALL DAY"
        val hours = ChronoUnit.HOURS.between(now, time)
        return if (hours <= 0) "NOW" else "IN ${hours}H"
    }
    return "IN ${ChronoUnit.DAYS.between(today, event.start.date)}D"
}

private sealed interface DatesEntry {
    data class Header(val section: AgendaSection) : DatesEntry
    data class Row(val row: DatedMemory) : DatesEntry
    data object Now : DatesEntry
    data object Empty : DatesEntry
}

/** Flat list of what the DATES reel shows, so the list can be scrolled to today or to a given day by index. */
private fun datesEntries(sections: List<AgendaSection>, searching: Boolean): List<DatesEntry> {
    val out = mutableListOf<DatesEntry>()
    var nowShown = false
    val nothingAhead = sections.none { !it.key.startsWith("p-") && it.rows.isNotEmpty() }
    for (section in sections) {
        val past = section.key.startsWith("p-")
        if (searching) {
            // Searching: no empty TODAY bar; a NOW hairline splits past hits from those ahead.
            if (!past && !nowShown) {
                nowShown = true
                out += DatesEntry.Now
            }
            if (section.isToday && section.rows.isEmpty()) continue
        }
        out += DatesEntry.Header(section)
        section.rows.forEach { out += DatesEntry.Row(it) }
        if (section.isToday && !searching && nothingAhead) out += DatesEntry.Empty
    }
    if (searching && !nowShown) out += DatesEntry.Now
    return out
}

/**
 * The Vault DATES view: events from every memory in one reel, past above today and upcoming below. Opens at today;
 * [focusDay] scrolls to that day instead (a Stream calendar tile), and every change of [scrollToTodaySignal] glides
 * back to today (tapping the Vault key again).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DatesPane(
    sections: List<AgendaSection>,
    isSearching: Boolean,
    listState: LazyListState,
    onSelectMemory: (MemoryRecord) -> Unit,
    modifier: Modifier = Modifier,
    focusDay: LocalDate? = null,
    onFocusConsumed: () -> Unit = {},
    scrollToTodaySignal: Int = 0
) {
    val palette = op1Palette()
    val colors = LocalKistColors.current
    val today = KistClock.today()
    val now = KistClock.time()
    val entries = remember(sections, isSearching) { datesEntries(sections, isSearching) }
    val todayIndex = entries.indexOfFirst {
        (it is DatesEntry.Header && it.section.isToday) || it == DatesEntry.Now
    }.coerceAtLeast(0)
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(entries.isNotEmpty(), focusDay) {
        if (entries.isEmpty()) return@LaunchedEffect
        val target = focusDay?.let { day ->
            entries.indexOfFirst { it is DatesEntry.Row && !it.row.event.lastDate.isBefore(day) }
                .takeIf { it >= 0 }
                ?.let { index -> (index - 1).takeIf { entries.getOrNull(it) is DatesEntry.Header } ?: index }
        } ?: todayIndex
        if (!settled || focusDay != null) listState.scrollToItem(target)
        settled = true
        if (focusDay != null) onFocusConsumed()
    }
    LaunchedEffect(scrollToTodaySignal) {
        if (scrollToTodaySignal > 0) listState.animateScrollToItem(todayIndex)
    }
    LaunchedEffect(isSearching) {
        if (settled) listState.scrollToItem(todayIndex)
    }
    LazyColumn(
        state = listState,
        modifier = modifier
            .clip(RoundedCornerShape(Op1TileCorner))
            .op1ReelBackground(palette),
        contentPadding = PaddingValues(0.dp)
    ) {
        entries.forEach { entry ->
            when (entry) {
                is DatesEntry.Header -> stickyHeader(key = "dh-${entry.section.key}", contentType = "header") {
                    Op1DayTrackBar(
                        title = entry.section.title,
                        trailing = "",
                        accentTrailing = entry.section.isToday,
                        accentColor = colors.find
                    )
                }
                is DatesEntry.Row -> item(key = "dr-${entry.row.record.raw.id}", contentType = "date") {
                    DateSlot(entry.row, today, now, onClick = { onSelectMemory(entry.row.record) })
                }
                DatesEntry.Now -> item(key = "now", contentType = "now") { NowLine(today) }
                DatesEntry.Empty -> item(key = "empty", contentType = "empty") {
                    VaultEmptyState("No dates ahead. Tickets and notes with a date land here.")
                }
            }
        }
    }
}

/** `● NOW · SAT 19 DEC ────`: where today falls among search hits; Vault yellow, nothing else. */
@Composable
private fun NowLine(today: LocalDate) {
    val colors = LocalKistColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(Modifier.size(5.dp).clip(RoundedCornerShape(50)).background(colors.find))
        Text(
            text = "NOW · ${weekday(today)} ${today.dayOfMonth} ${month(today)}",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, letterSpacing = 0.8.sp),
            color = colors.find,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Box(Modifier.weight(1f).height(1.dp).background(colors.find.copy(alpha = 0.4f)))
    }
}

/** LIST ▾ / MAP ▾ / DATES ▾: one key; a view is not a filter, so only its dot lights (yellow) off the default LIST. */
@Composable
internal fun ViewKey(view: VaultView, open: Boolean, onClick: () -> Unit) {
    val colors = LocalKistColors.current
    Op1PillKey(
        onClick = onClick,
        dotColor = colors.find,
        dotBright = view != VaultView.LIST || open,
        height = 40.dp,
        pillHeight = 30.dp,
        contentDescriptionText = "View: ${view.label.lowercase()}",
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
private fun DateSlot(row: DatedMemory, today: LocalDate, now: LocalTime, onClick: () -> Unit) {
    MemorySlot(
        record = row.record,
        onClick = onClick,
        lead = { DateTile(row, today) },
        header = { DateHeaderRow(row, countdown(row, today, now)) }
    ) {
        SlotPreviewText(text = slotBodyText(row.record), maxLines = 2)
    }
}

/** Calendar readout: weekday (DUE for a due date, the weekday span for a range) over the day and `DEC 20:00`. */
@Composable
private fun BoxScope.DateTile(row: DatedMemory, today: LocalDate) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    val event = row.event
    val start = event.start.date
    val end = event.endDate
    val upcoming = event.isUpcoming(today)
    val top = when {
        event.isDue -> "DUE"
        end != null -> "${weekday(start)}–${weekday(end)}"
        start == today -> "TODAY"
        else -> weekday(start)
    }
    val day = if (end != null) "${start.dayOfMonth}–${end.dayOfMonth}" else start.dayOfMonth.toString()
    // Within the coming year the time helps; further out (or further back) the year matters more.
    val far = start.isAfter(today.plusMonths(11)) || start.year < today.year
    DataBlock {
        DataLabel(top, color = if (upcoming) colors.signal else null)
        Text(
            text = day,
            style = MaterialTheme.typography.titleLarge.copy(fontSize = if (end != null) 20.sp else 26.sp, lineHeight = 27.sp),
            color = if (upcoming) palette.ink else palette.inkMuted,
            maxLines = 1,
            softWrap = false
        )
        DataLabel(listOfNotNull(month(start), if (far) start.year.toString() else event.start.time?.toString()).joinToString(" "))
    }
}

/** `IN 3D  ◎ PAARD · DEN HAAG` left, `×2` and Space right; past rows keep only venue and Space. */
@Composable
private fun DateHeaderRow(row: DatedMemory, countdown: String?) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    val isLight = palette.tileFlat.luminance() > 0.5f
    val venue = row.event.venue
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
                if (venue != null) {
                    if (countdown != null) append("  ")
                    withStyle(SpanStyle(color = pinTint)) { append("◎ ") }
                    append(venue.uppercase())
                }
            },
            style = MetaStyle(),
            color = palette.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (row.copies > 1) {
            Text(text = "×${row.copies}", style = MetaStyle(), color = palette.inkMuted, maxLines = 1)
        }
        SpaceMark(row.record.space, palette)
    }
}
