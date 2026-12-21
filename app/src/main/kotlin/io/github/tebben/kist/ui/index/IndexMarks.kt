package io.github.tebben.kist.ui.index

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.MemoryRecord
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * Small marks that carry information the page would otherwise not show: which days of a month hold entries, where
 * now is in the calendar, and where the list ends. Grey unless they mark what is coming, then orange.
 */

/** Entries per day of the month the first of [records] falls in, index 0 being the 1st. */
internal fun dayCounts(records: List<MemoryRecord>): IntArray? {
    val first = records.firstNotNullOfOrNull { IxDates.parse(it.raw.capturedDate) } ?: return null
    val month = YearMonth.from(first)
    val counts = IntArray(month.lengthOfMonth())
    records.forEach { record ->
        IxDates.parse(record.raw.capturedDate)?.takeIf { YearMonth.from(it) == month }?.let { counts[it.dayOfMonth - 1]++ }
    }
    return counts
}

/**
 * One column per day of a month, under its large heading: a bar on a day something was kept, taller for more, and a
 * low tick on an empty day. The 1st, the 15th and the last day are numbered under their columns.
 */
@Composable
internal fun MonthDayStrip(counts: IntArray, modifier: Modifier = Modifier) {
    val c = LocalIndexColors.current
    val max = (counts.maxOrNull() ?: 1).coerceAtLeast(1)
    val kept = counts.count { it > 0 }
    BoxWithConstraints(modifier.fillMaxWidth().semantics { contentDescription = "Entries on $kept of ${counts.size} days" }) {
        val gap = 2.dp
        val column = (maxWidth - gap * (counts.size - 1)) / counts.size
        Column {
            Canvas(Modifier.fillMaxWidth().height(18.dp)) {
                val g = gap.toPx()
                val w = column.toPx()
                val tick = 1.5.dp.toPx()
                counts.forEachIndexed { i, n ->
                    val h = if (n == 0) tick else size.height * (0.4f + 0.6f * n / max)
                    drawRect(if (n == 0) c.hair else c.ink2, Offset(i * (w + g), size.height - h), Size(w, h))
                }
            }
            Box(Modifier.fillMaxWidth().padding(top = 3.dp)) {
                listOf(1, 15, counts.size).forEach { day ->
                    Text(
                        day.toString(),
                        style = Ix.label,
                        color = c.ink3,
                        maxLines = 1,
                        modifier = Modifier.offset(x = (column + gap) * (day - 1))
                    )
                }
            }
        }
    }
}

/** The current minute, moved on at each turn of the clock. */
@Composable
internal fun rememberMinute(): LocalTime {
    var now by remember { mutableStateOf(KistClock.time().truncatedTo(ChronoUnit.MINUTES)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(((60 - KistClock.time().second) * 1_000L).coerceAtLeast(1_000L))
            now = KistClock.time().truncatedTo(ChronoUnit.MINUTES)
        }
    }
    return now
}

/** Where now is in the calendar: an orange rule with the time on it, between what has been and what is coming. */
@Composable
internal fun NowRule(now: LocalTime) {
    val c = LocalIndexColors.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).semantics(mergeDescendants = true) { contentDescription = "Now, $now" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("NOW", style = Ix.label.copy(fontWeight = FontWeight(600)), color = c.accentInk)
        Text(now.toString(), style = Ix.mono, color = c.ink)
        Box(Modifier.weight(1f).height(IxStroke.tile).background(c.accent))
        Box(Modifier.size(7.dp).background(c.accent))
    }
}

/** The last lines of the list, as at the back of a printed book: how much there is and since when. */
@Composable
internal fun Colophon(count: Int, since: LocalDate?) {
    val c = LocalIndexColors.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 36.dp, bottom = 24.dp)) {
        IxRule(thick = 3.dp)
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.Bottom) {
            Text("End", style = Ix.heavy(38f), color = c.ink)
            Box(Modifier.padding(start = 3.dp, bottom = 8.dp).size(8.dp).background(c.accent))
        }
        Text(
            "${groupedCount(count)} ${if (count == 1) "entry" else "entries"}" + (since?.let { ", kept since ${IxDates.full(it)}" } ?: "") + ".",
            style = Ix.reading,
            color = c.ink2,
            modifier = Modifier.padding(top = 4.dp)
        )
        IxLabel("All on this phone", modifier = Modifier.padding(top = 6.dp))
    }
}
