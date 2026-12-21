package io.github.tebben.kist.ui.index

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.engine.AgendaSection
import io.github.tebben.kist.core.engine.DatedMemory
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.MemoryRecord
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

private sealed interface CalendarItem {
    data class Heading(val section: AgendaSection) : CalendarItem
    data class Event(val row: DatedMemory, val first: Boolean) : CalendarItem
    data object NothingToday : CalendarItem
    data object Now : CalendarItem
}

/**
 * The calendar as one list. Under Today, the NOW rule goes after what has already started (all-day items, events
 * that began on an earlier day, times up to this minute) and before the first time still to come.
 */
private fun calendarItems(sections: List<AgendaSection>, today: LocalDate, now: LocalTime): List<CalendarItem> = buildList {
    sections.forEach { section ->
        add(CalendarItem.Heading(section))
        if (section.isToday) {
            val ahead = section.rows.indexOfFirst { row ->
                val start = row.event.start
                start.date == today && start.time?.let { it > now } == true
            }.let { if (it < 0) section.rows.size else it }
            section.rows.forEachIndexed { index, row ->
                if (index == ahead) add(CalendarItem.Now)
                add(CalendarItem.Event(row, first = index == 0 || index == ahead))
            }
            if (ahead == section.rows.size) add(CalendarItem.Now)
            if (section.rows.isEmpty()) add(CalendarItem.NothingToday)
        } else {
            section.rows.forEachIndexed { index, row -> add(CalendarItem.Event(row, first = index == 0)) }
        }
    }
}

/**
 * Every dated memory on one page: past days above, today, then what is ahead. It opens at today; [focusDay] opens
 * it at that day instead, and each change of [todaySignal] glides back to today.
 */
@Composable
internal fun IndexCalendar(
    sections: List<AgendaSection>,
    listState: LazyListState,
    onOpen: (MemoryRecord) -> Unit,
    resolveMediaFile: (String?) -> File?,
    modifier: Modifier = Modifier,
    focusDay: LocalDate? = null,
    onFocusConsumed: () -> Unit = {},
    todaySignal: Int = 0
) {
    val c = LocalIndexColors.current
    val today = KistClock.today()
    val now = rememberMinute()
    val items = remember(sections, today, now) { calendarItems(sections, today, now) }
    val todayIndex = remember(items) { items.indexOfFirst { it is CalendarItem.Heading && it.section.isToday }.coerceAtLeast(0) }
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(items, focusDay) {
        if (items.isEmpty()) return@LaunchedEffect
        val focus = focusDay?.let { day -> items.indexOfFirst { it is CalendarItem.Event && it.row.event.isOn(day) }.takeIf { it >= 0 } }
        if (!settled || focus != null) listState.scrollToItem(focus?.let { (it - 1).coerceAtLeast(0) } ?: todayIndex)
        settled = true
        if (focusDay != null) onFocusConsumed()
    }
    LaunchedEffect(todaySignal) {
        if (todaySignal > 0 && items.isNotEmpty()) listState.animateScrollToItem(todayIndex)
    }
    LazyColumn(modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
        items(items.size) { index ->
            when (val item = items[index]) {
                is CalendarItem.Heading -> {
                    val title = item.section.title.lowercase(Locale.ENGLISH).replaceFirstChar { it.titlecase(Locale.ENGLISH) }
                    val count = item.section.rows.size
                    SectionHeading(title, if (item.section.isToday) IxDates.long(today) else if (count > 1) "$count dates" else null)
                }
                CalendarItem.Now -> NowRule(now)
                CalendarItem.NothingToday -> Text("Nothing today.", style = Ix.heavy(24f, -0.03f), color = c.ink3, modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp))
                is CalendarItem.Event -> EventRow(item.row, today, divider = !item.first, sayHowFar = sectionOf(items, index)?.let { !it.isToday && !it.title.equals("tomorrow", ignoreCase = true) } ?: true, mediaFile = resolveMediaFile(item.row.record.raw.mediaRelPath), onClick = { onOpen(item.row.record) })
            }
        }
    }
}

private fun sectionOf(items: List<CalendarItem>, index: Int): AgendaSection? =
    (index downTo 0).firstNotNullOfOrNull { (items[it] as? CalendarItem.Heading)?.section }

/** A stretch of the calendar (`This week`, `January 2027`): a mid-size heading, so one date under it is not dwarfed. */
@Composable
private fun SectionHeading(title: String, trailing: String?) {
    val c = LocalIndexColors.current
    Column(Modifier.fillMaxWidth().background(c.bg).padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
            Text(title, style = Ix.heavy(24f, -0.035f), color = c.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (trailing != null) IxLabel(trailing, modifier = Modifier.padding(bottom = 3.dp))
        }
        IxRule()
    }
}

/**
 * One dated memory. The day is the figure of the row (`22` over `TUE · DEC`), then what it is, then how far away
 * it is when the heading above does not already say so.
 */
@Composable
private fun EventRow(row: DatedMemory, today: LocalDate, divider: Boolean, sayHowFar: Boolean, mediaFile: File?, onClick: () -> Unit) {
    val c = LocalIndexColors.current
    val event = row.event
    val date = event.start.date
    val past = !event.isUpcoming(today)
    val shown = remember(row.record) { rowText(row.record, event, null) }
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp)) {
        if (divider) IxRule(thick = 1.dp, color = c.hair)
        Row(Modifier.fillMaxWidth().padding(top = 9.dp, bottom = 11.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.width(66.dp)) {
                Text(date.dayOfMonth.toString(), style = Ix.heavy(30f, -0.04f), color = if (past) c.ink3 else c.ink, maxLines = 1)
                Text(
                    "${IxDates.weekday(date)} · ${IxDates.month(date)}".uppercase(Locale.ENGLISH),
                    style = Ix.label.copy(fontSize = 11.sp, letterSpacing = 0.3.sp),
                    color = if (past) c.ink3 else c.ink2,
                    maxLines = 1,
                    softWrap = false
                )
            }
            Column(Modifier.weight(1f).padding(top = 3.dp)) {
                Text(shown.title, style = if (shown.plain) Ix.body.copy(fontSize = 15.5.sp) else Ix.title, color = if (past) c.ink2 else c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val second = listOfNotNull(event.venue, shown.sub).firstOrNull()
                if (second != null) Text(second, style = Ix.body, color = c.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
                // No time is not the same as all day: Kist only says what the memory says.
                val meta = listOfNotNull(
                    if (event.isDue) "due" else event.start.time?.toString(),
                    event.endDate?.let { "until ${IxDates.short(it)}" },
                    if (row.copies > 1) "${row.copies} copies" else null,
                    if (date.year != today.year) date.year.toString() else null
                ).joinToString(" · ")
                if (meta.isNotEmpty()) IxLabel(meta, modifier = Modifier.padding(top = 4.dp), color = if (past) c.ink3 else c.ink2)
            }
            if (sayHowFar) {
                Text(
                    countdownWords(date, today),
                    style = Ix.title.copy(fontSize = 13.5.sp, fontWeight = FontWeight(650)),
                    color = if (past) c.ink3 else c.accentInk,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 5.dp)
                )
            }
        }
    }
}
