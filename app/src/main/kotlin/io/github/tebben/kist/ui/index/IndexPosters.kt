package io.github.tebben.kist.ui.index

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.Space
import java.time.LocalDate
import java.util.Locale

// MOCKUP ONLY: round 2, poster styles inside the current look.

/** Width of a narrow band: from the screen edge to just before the text column. */
private val SPINE = 60.dp

private fun shares(records: List<MemoryRecord>): List<Pair<Space, Int>> =
    records.groupBy { it.space.id }.values.map { it.first().space to it.size }.sortedByDescending { it.second }

/** What a day or month was about: one bar, divided by how many entries each Space has in it. */
@Composable
internal fun SpaceShareBar(records: List<MemoryRecord>, tall: Boolean) {
    val t = LocalIndexColors.current.tones
    val parts = remember(records) { shares(records) }
    Row(Modifier.fillMaxWidth().height(if (tall) 52.dp else 10.dp)) {
        parts.forEach { (space, n) ->
            val fill = t.space(space.colorHex)
            Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(fill)) {
                if (tall && n * 7 >= records.size) Column(Modifier.padding(start = 8.dp, top = 5.dp)) {
                    Text(n.toString(), style = Ix.heavy(20f, -0.03f), color = t.on(fill), maxLines = 1, softWrap = false)
                    Text(space.name, style = Ix.key.copy(fontSize = 12.sp, lineHeight = 15.sp), color = t.on(fill), maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
                }
            }
        }
    }
}

@Composable
internal fun MonthShares(month: String, year: String, records: List<MemoryRecord>) {
    val c = LocalIndexColors.current
    Column(Modifier.fillMaxWidth().background(c.bg)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 30.dp), verticalAlignment = Alignment.Bottom) {
            Text(month.uppercase(Locale.ENGLISH), style = Ix.heavy(84f, -0.06f).copy(lineHeight = 80.sp), color = c.ink, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
            Column(Modifier.padding(bottom = 13.dp), horizontalAlignment = Alignment.End) {
                Text(year, style = Ix.heavy(20f, -0.02f), color = c.ink)
                IxLabel("${records.size} entries")
            }
        }
        SpaceShareBar(records, tall = true)
    }
}

/** The Spaces as one mosaic: every row is divided by how much each Space holds. */
@Composable
internal fun SpaceMosaic(spaces: List<Space>, counts: IndexCounts?, onBrowse: (Long) -> Unit) {
    val gap = if (Mock.scheme == MockScheme.MIX_A) 4.dp else 0.dp
    val t = LocalIndexColors.current.tones
    fun n(s: Space) = counts?.bySpace?.get(s.id) ?: 0
    Column(Modifier.padding(horizontal = gap * 4).padding(top = gap), verticalArrangement = Arrangement.spacedBy(gap)) {
        spaces.sortedByDescending { n(it) }.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                val total = pair.sumOf { n(it) }.coerceAtLeast(1)
                pair.forEach { space ->
                    val fill = t.space(space.colorHex)
                    Box(
                        Modifier.weight(if (pair.size == 1) 1f else (n(space).toFloat() / total).coerceIn(0.36f, 0.64f)).height(66.dp)
                            .background(fill).clickable { onBrowse(space.id) }.padding(start = 16.dp - gap, end = 14.dp - gap, top = 8.dp, bottom = 7.dp)
                    ) {
                        Text(space.name, style = Ix.heavy(20f, -0.03f), color = t.on(fill), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.BottomStart))
                        Text(groupedCount(n(space)), style = Ix.heavy(30f, -0.04f), color = t.on(fill), modifier = Modifier.align(Alignment.TopEnd))
                    }
                }
            }
        }
    }
}

/** A narrow band down the left edge with [content] beside it. */
@Composable
internal fun Spine(fill: Color, band: @Composable (Color) -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val c = LocalIndexColors.current
    Layout(
        content = {
            if (Mock.mix) OnBlock(c.paper, hairlines = false) { content() } else Column { content() }
            Box(Modifier.background(fill), contentAlignment = Alignment.Center) { band(c.tones.on(fill)) }
        },
        modifier = modifier.fillMaxWidth()
    ) { (side, bar), constraints ->
        val w = SPINE.roundToPx()
        val body = side.measure(Constraints.fixedWidth(constraints.maxWidth - w))
        val strip = bar.measure(Constraints.fixed(w, body.height))
        layout(constraints.maxWidth, body.height) {
            strip.place(0, 0)
            body.place(w, 0)
        }
    }
}

@Composable
internal fun SpineWord(word: String, color: Color, size: Float = 30f) =
    Text(word, style = Ix.heavy(size, -0.04f), color = color, maxLines = 1, softWrap = false, modifier = Modifier.quarterTurn())

@Composable
internal fun MonthSpine(month: String, year: String, count: Int, days: IntArray?, date: LocalDate) {
    val c = LocalIndexColors.current
    val fill = if (date.monthValue % 2 == 1) c.tones.blue else c.tones.ochre
    Spine(fill, { SpineWord(month.uppercase(Locale.ENGLISH), it, 56f) }, Modifier.padding(top = 24.dp, bottom = 4.dp)) {
        Column(Modifier.padding(start = 12.dp, end = 16.dp).height(148.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text(year, style = Ix.heavy(46f, -0.05f), color = c.ink)
                IxLabel(if (count == 1) "1 entry" else "$count entries")
            }
            if (days != null) MonthDayStrip(days)
        }
    }
}

@Composable
internal fun DaySpine(title: String, trailing: String?, date: LocalDate?, today: Boolean) {
    val c = LocalIndexColors.current
    val fill = if (today) (if (Mock.mix) c.paper else c.tones.ochre) else c.hair
    Spine(fill, { on -> if (date != null) Text(date.dayOfMonth.toString(), style = Ix.heavy(32f, -0.05f), color = if (today) on else c.ink) }, Modifier.padding(top = 18.dp, bottom = 2.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
            Text(title, style = Ix.heavy(38f), color = c.ink, modifier = Modifier.weight(1f), maxLines = 1)
            if (trailing != null) Text(trailing, style = Ix.label.copy(letterSpacing = 0.sp, fontSize = 12.5.sp), color = c.ink2, modifier = Modifier.padding(bottom = 5.dp))
        }
    }
}

/** [text] set as large as the width allows, up to [max] sp. */
@Composable
internal fun FitText(text: String, max: Float, modifier: Modifier = Modifier, color: Color = LocalIndexColors.current.ink) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val probe = remember(text) { measurer.measure(text, Ix.heavy(100f, -0.06f), softWrap = false, maxLines = 1).size.width }
        val px = with(LocalDensity.current) { maxWidth.toPx() }
        val size = (100f * px / probe * 0.985f).coerceAtMost(max)
        val low = text.any { it in "gjpqy," }
        Text(
            text,
            style = Ix.heavy(size, -0.06f),
            color = color,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Visible,
            modifier = Modifier.layout { m, constraints ->
                // Only the letters take room: from the top of the capitals to the baseline, or to the descenders.
                val p = m.measure(Constraints(maxWidth = constraints.maxWidth))
                val em = size.sp.toPx()
                val top = p[androidx.compose.ui.layout.FirstBaseline] - (em * 0.74f).toInt()
                layout(p.width, (em * if (low) 0.93f else 0.79f).toInt()) { p.place(0, -top) }
            }
        )
    }
}

@Composable
internal fun MonthType(month: String, year: String, count: Int, days: IntArray?) {
    val c = LocalIndexColors.current
    Column(Modifier.fillMaxWidth().background(c.bg).padding(horizontal = 16.dp).padding(top = 24.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            FitText(month.uppercase(Locale.ENGLISH), 230f, Modifier.weight(1f))
            Text(year, style = Ix.heavy(46f, -0.05f), color = c.ink3, softWrap = false, modifier = Modifier.padding(start = 8.dp, bottom = 18.dp).quarterTurn())
        }
        IxRule(thick = 8.dp, color = c.ink)
        if (days != null) MonthDayStrip(days, Modifier.padding(top = 10.dp))
        IxLabel("$count entries", modifier = Modifier.padding(top = 4.dp, bottom = 4.dp))
    }
}

@Composable
internal fun DayType(title: String, trailing: String?) {
    val c = LocalIndexColors.current
    Column(Modifier.fillMaxWidth().background(c.bg).padding(horizontal = 16.dp).padding(top = 18.dp)) {
        FitText(title, 104f)
        if (trailing != null) IxLabel(trailing, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp), color = c.ink2)
        IxRule(thick = 5.dp, color = c.ink)
    }
}

/** The Spaces set as one large running line, each with its count raised beside it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SpaceWords(spaces: List<Space>, counts: IndexCounts?, onBrowse: (Long) -> Unit) {
    val c = LocalIndexColors.current
    FlowRow(Modifier.padding(horizontal = 16.dp).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        spaces.forEach { space ->
            Row(Modifier.clickable { onBrowse(space.id) }) {
                Text(space.name, style = Ix.heavy(42f, -0.05f), color = c.ink, maxLines = 1)
                Text((counts?.bySpace?.get(space.id) ?: 0).toString(), style = Ix.mono.copy(fontSize = 13.sp), color = c.ink2, modifier = Modifier.padding(start = 3.dp, top = 7.dp))
            }
        }
    }
}

/** What is next, on the page itself: a narrow orange band, or only the orange word. */
@Composable
internal fun NextLine(title: String, whenLabel: String, onClick: () -> Unit, band: Boolean) {
    val c = LocalIndexColors.current
    val word = Ix.label.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(600))
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        if (!band) IxRule(Modifier.padding(horizontal = 16.dp), thick = 1.dp, color = c.hair)
        Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (band) Box(Modifier.width(SPINE).height(46.dp).background(c.accent), contentAlignment = Alignment.Center) { Text("NEXT", style = word, color = c.onAccent) }
            else Box(Modifier.width(SPINE).height(46.dp).padding(start = 16.dp), contentAlignment = Alignment.CenterStart) { Text("NEXT", style = word, color = c.accentInk) }
            Text(title, style = Ix.title.copy(fontSize = 15.5.sp), color = c.ink, modifier = Modifier.weight(1f).padding(horizontal = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(whenLabel, style = Ix.label.copy(letterSpacing = 0.sp, fontSize = 12.5.sp), color = c.ink2, maxLines = 1)
        }
        if (!band) IxRule(Modifier.padding(horizontal = 16.dp), thick = 1.dp, color = c.hair)
    }
}

/** What is next as the last line of the Today block. */
@Composable
internal fun NextOnBlock(title: String, whenLabel: String, accent: Color, onAccent: Color, onClick: () -> Unit) {
    val c = LocalIndexColors.current
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp)) {
        IxRule(thick = 1.5.dp, color = c.ink)
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("NEXT", style = Ix.label.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(600)), color = onAccent, modifier = Modifier.background(accent).padding(horizontal = 6.dp, vertical = 2.dp))
            Text(title, style = Ix.title.copy(fontSize = 15.5.sp), color = c.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(whenLabel, style = Ix.label.copy(letterSpacing = 0.sp, fontSize = 12.5.sp), color = c.ink, maxLines = 1)
        }
    }
}
