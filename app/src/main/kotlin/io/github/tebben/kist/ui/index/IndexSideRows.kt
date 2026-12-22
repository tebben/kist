package io.github.tebben.kist.ui.index

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.model.MemoryRecord

/*
 * Under its heading a memory is set on the grid of the heading: a narrow column under the Space band for the date
 * and small labels, and one text column that starts exactly under the title.
 */

private val SIDE_WIDTH = 44.dp

/** Between the label column and the text column. */
internal val SIDE_GAP = 16.dp

/** From the edge of the page to the text column: where the title starts too, a band and a margin in. */
internal val MEMORY_TEXT = 16.dp + SIDE_WIDTH + SIDE_GAP

/** The label column does not grow with the font setting, so its words do not either. */
@Composable
private fun sideStyle(style: TextStyle): TextStyle {
    val most = 1f / LocalDensity.current.fontScale
    return if (most < 1f) style.copy(fontSize = style.fontSize * most) else style
}

/** [side] in the column under the band, [content] in the text column. */
@Composable
private fun SideColumns(modifier: Modifier, side: @Composable () -> Unit, content: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(SIDE_GAP)) {
        Column(Modifier.width(SIDE_WIDTH)) { side() }
        Column(Modifier.weight(1f)) { content() }
    }
}

/** A part of a memory with its [label] beside it: what Kist made of it, its place, its tags. */
@Composable
internal fun SideRow(label: String, modifier: Modifier = Modifier, divider: Boolean = true, content: @Composable () -> Unit) {
    val c = LocalIndexColors.current
    Column(modifier) {
        if (divider) IxRule(Modifier.padding(horizontal = 16.dp), thick = 1.dp, color = c.hair)
        SideColumns(
            Modifier.padding(vertical = 14.dp),
            side = { Text(label.uppercase(), style = sideStyle(Ix.label), color = c.ink3, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 2.dp)) },
            content = content
        )
    }
}

/** A [SideRow] of one line; with [onClick] the whole row is a button. */
@Composable
internal fun SideLine(label: String, value: String, divider: Boolean = true, onClick: (() -> Unit)? = null) {
    SideRow(label, if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier, divider) { SideValue(value, if (onClick != null) IxGlyph.FORWARD else null) }
}

/** The line of a [SideRow], with [glyph] at its end when a tap does something, upside down when [turned]. */
@Composable
internal fun SideValue(value: String, glyph: IxGlyph?, modifier: Modifier = Modifier, turned: Boolean = false) {
    val c = LocalIndexColors.current
    Row(modifier.fillMaxWidth().heightIn(min = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(value, style = Ix.title.copy(fontSize = 15.5.sp, lineHeight = 20.sp), color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (glyph != null) IxIcon(glyph, c.ink3, 14.dp, if (turned) Modifier.rotate(180f) else Modifier)
    }
}

/** When the memory was saved, on one line: `17 Dec 2026 · 23:42`. */
internal fun savedLine(record: MemoryRecord): String =
    "${IxDates.fullOf(record.raw.capturedDate)} · ${record.raw.capturedTime}" + if (record.raw.isRedated) " (moved)" else ""

/** Your own words with the day and time beside them, the way an entry stands in the list. A tap on the date opens Edit. */
@Composable
internal fun DatedNote(record: MemoryRecord, top: Dp, onDate: () -> Unit, note: @Composable () -> Unit) {
    val c = LocalIndexColors.current
    val day = IxDates.parse(record.raw.capturedDate)
    val small = sideStyle(Ix.label.copy(letterSpacing = 0.sp))
    SideColumns(
        Modifier.padding(top = top, bottom = 16.dp),
        side = {
            Column(
                Modifier.fillMaxWidth().clickable(onClick = onDate).clearAndSetSemantics {
                    contentDescription = "Saved ${savedLine(record)}"
                    onClick("Change the date") { onDate(); true }
                }.padding(top = 5.dp, bottom = 8.dp)
            ) {
                if (day != null) {
                    Text(IxDates.short(day), style = sideStyle(Ix.mono.copy(fontSize = 12.5.sp)), color = c.ink2, maxLines = 1, softWrap = false)
                    Text(day.year.toString(), style = small, color = c.ink3, maxLines = 1, softWrap = false)
                }
                Text(record.raw.capturedTime, style = small, color = c.ink3, maxLines = 1, softWrap = false)
                if (record.raw.isRedated) Text("moved", style = small, color = c.ink3, maxLines = 1, softWrap = false)
            }
        },
        content = note
    )
}
