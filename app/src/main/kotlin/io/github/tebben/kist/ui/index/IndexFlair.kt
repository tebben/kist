package io.github.tebben.kist.ui.index

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.MemoryRecord
import java.time.LocalDate
import java.time.YearMonth

/** Experiment switch for the flair proposals; off in the app. */
internal object IxFlair { @Volatile var on: Boolean = false }

/** Entries per day of a month, 1-based by day, from a month section's records. */
internal fun dayCounts(records: List<MemoryRecord>): Pair<Int, IntArray>? {
    val first = records.firstNotNullOfOrNull { IxDates.parse(it.raw.capturedDate) } ?: return null
    val days = YearMonth.from(first).lengthOfMonth()
    val counts = IntArray(days)
    records.forEach { r -> IxDates.parse(r.raw.capturedDate)?.let { if (it.month == first.month) counts[it.dayOfMonth - 1]++ } }
    return days to counts
}

/** One column per day of the month under a month heading: a tick for an empty day, a bar as tall as what was kept. */
@Composable
internal fun MonthDayStrip(counts: IntArray) {
    val c = LocalIndexColors.current
    val max = (counts.maxOrNull() ?: 1).coerceAtLeast(1)
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Canvas(Modifier.fillMaxWidth().height(18.dp)) {
            val gap = 2.dp.toPx()
            val w = (size.width - gap * (counts.size - 1)) / counts.size
            counts.forEachIndexed { i, n ->
                val x = i * (w + gap)
                val h = if (n == 0) 1.5.dp.toPx() else size.height * (0.35f + 0.65f * n / max)
                drawRect(if (n == 0) c.hair else c.ink2, Offset(x, size.height - h), Size(w, h))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 3.dp)) {
            IxLabel("1", modifier = Modifier.weight(1f))
            IxLabel("15", modifier = Modifier.weight(1f))
            IxLabel(counts.size.toString())
        }
    }
}

/** Where now is in the calendar: an orange rule with the time on it, between what has been and what is coming. */
@Composable
internal fun NowRule() {
    val c = LocalIndexColors.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("NOW", style = Ix.label.copy(fontWeight = FontWeight(600)), color = c.accentInk)
        Text(KistClock.now().toLocalTime().withSecond(0).withNano(0).toString(), style = Ix.mono, color = c.ink)
        Box(Modifier.weight(1f).height(IxStroke.tile).background(c.accent))
        Box(Modifier.size(7.dp).background(c.accent))
    }
}

/** The last line of the list, as at the back of a printed book: how much there is and since when. */
@Composable
internal fun Colophon(count: Int, since: LocalDate?) {
    val c = LocalIndexColors.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 36.dp, bottom = 24.dp)) {
        IxRule(thick = 3.dp)
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.Bottom) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
                Text("End", style = Ix.heavy(38f), color = c.ink)
                Box(Modifier.padding(start = 3.dp, bottom = 8.dp).size(8.dp).background(c.accent))
            }
        }
        Text(
            "${groupedCount(count)} ${if (count == 1) "entry" else "entries"}" + (since?.let { ", kept since ${IxDates.full(it)}" } ?: "") + ".",
            style = Ix.reading, color = c.ink2, modifier = Modifier.padding(top = 4.dp)
        )
        IxLabel("All on this phone · nothing left it", modifier = Modifier.padding(top = 6.dp))
    }
}
