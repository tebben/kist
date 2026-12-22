package io.github.tebben.kist.ui.index

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.model.DefaultSpaces
import io.github.tebben.kist.core.model.Space
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Poster blocks (ADR 0029): solid headings for the places where you arrive. A block is grey in dark and black in
 * light; the band turned up its left side says where you are, and has a colour only when that is a Space.
 */

private val INK_ON_BLOCK_LIGHT = Color(0xFFECEAE3)
private val INK_ON_BLOCK_DARK = Color(0xFF0D0D0C)

/** The solid heading block: a dimmed off-white on the dark page, black on the light one. */
internal val IndexColors.block: Color get() = if (isDark) Color(0xFFA9A79D) else Color(0xFF0D0D0C)

/** The band of a page that is not about one Space. */
internal val IndexColors.plainBand: Color get() = if (isDark) Color(0xFF3B3B38) else Color(0xFF4B4B47)

internal fun contrast(a: Color, b: Color): Float {
    val x = a.luminance() + 0.05f
    val y = b.luminance() + 0.05f
    return if (x > y) x / y else y / x
}

/** The ink that reads best on a solid [fill]. */
internal fun inkOn(fill: Color): Color = if (needsDarkInk(fill)) INK_ON_BLOCK_DARK else INK_ON_BLOCK_LIGHT

internal fun needsDarkInk(fill: Color): Boolean = contrast(fill, INK_ON_BLOCK_DARK) > contrast(fill, INK_ON_BLOCK_LIGHT)

/**
 * A Space's colour at the strength of a printed ink, so a large area of it stays calm on either page and heavy
 * type can stand on it. The stored colour does not change.
 */
internal fun spaceTone(colorHex: Long): Color {
    val color = Color(colorHex)
    val max = maxOf(color.red, color.green, color.blue)
    val range = max - minOf(color.red, color.green, color.blue)
    val saturation = if (max == 0f) 0f else range / max
    if (saturation < 0.15f) return Color.hsv(36f, 0.16f, 0.34f)
    val hue = when (max) {
        color.red -> 60f * ((color.green - color.blue) / range)
        color.green -> 60f * ((color.blue - color.red) / range + 2f)
        else -> 60f * ((color.red - color.green) / range + 4f)
    }.mod(360f)
    // Yellows only look like themselves when they are light; they carry black type.
    if (hue in 32f..66f) return Color.hsv(hue, saturation.coerceIn(0.5f, 0.72f), 0.74f)
    val value = (0.24f + 0.36f * max).coerceIn(0.44f, 0.58f) - if (hue in 66f..200f) 0.04f else 0f
    return Color.hsv(hue, saturation.coerceIn(0.44f, 0.64f), value)
}

/** The page's colours for whatever stands on a solid [fill]: text, rules and working marks take its one ink. */
@Composable
internal fun OnBlock(fill: Color, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val c = LocalIndexColors.current
    val colors = remember(c, fill) {
        val on = inkOn(fill)
        c.copy(
            bg = fill, ink = on, ink2 = on.copy(alpha = 0.9f), ink3 = on.copy(alpha = 0.86f), hair = on.copy(alpha = 0.3f),
            accent = if (contrast(fill, c.accent) >= 3f) c.accent else on,
            accentInk = on, line = on, rule = on, strip = fill, onStrip = on
        )
    }
    Column(modifier.fillMaxWidth().background(fill)) { CompositionLocalProvider(LocalIndexColors provides colors) { content() } }
}

/** Width of the band: from the screen edge to just before the text column of the list. */
internal val BAND_WIDTH = 60.dp

/** A block is never lower than this, so a short word fits up its band at full size. */
private val BLOCK_MIN_HEIGHT = 100.dp

/** The block shows above its band, so the band does not look cut off by the status bar and the clock has room. */
private val BAND_DROP = 12.dp

/**
 * A heading block with [word] turned up a band of [fill] on its left. The band starts just below the top of the
 * block and ends with it; a word too long for it is set smaller, and cut short only when it would become too small
 * to read.
 */
@Composable
internal fun BandHeading(word: String, fill: Color, modifier: Modifier = Modifier, onBandClick: (() -> Unit)? = null, bandClickLabel: String? = null, content: @Composable () -> Unit) {
    val c = LocalIndexColors.current
    Layout(
        content = {
            OnBlock(c.block) { content() }
            Box(
                Modifier.background(fill).then(if (onBandClick != null) Modifier.clickable(onClickLabel = bandClickLabel, onClick = onBandClick) else Modifier),
                contentAlignment = Alignment.Center
            ) { BandWord(word, inkOn(fill)) }
        },
        modifier = modifier.marksTopEdge().fillMaxWidth().background(c.block)
    ) { (body, band), constraints ->
        val width = BAND_WIDTH.roundToPx()
        val text = body.measure(Constraints.fixedWidth(constraints.maxWidth - width))
        val height = maxOf(text.height, BLOCK_MIN_HEIGHT.roundToPx())
        val drop = BAND_DROP.roundToPx()
        val side = band.measure(Constraints.fixed(width, height - drop))
        layout(constraints.maxWidth, height) {
            side.place(0, drop)
            text.place(width, (height - text.height) / 2)
        }
    }
}

/** The word up the band. Sized in dp, because the band does not grow with the font setting. */
@Composable
private fun BandWord(word: String, color: Color) {
    BoxWithConstraints(contentAlignment = Alignment.Center) {
        val room = maxHeight - 20.dp
        Text(
            word,
            style = Ix.heavy(fittedSize(word, room, most = 34f, least = 17f, tracking = -0.04f), -0.04f),
            color = color,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.quarterTurn(room)
        )
    }
}

/** The largest heavy size, in sp, at which [text] fits [room], between [least] and [most] dp whatever the font scale. */
@Composable
private fun fittedSize(text: String, room: Dp, most: Float, least: Float, tracking: Float): Float {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    return remember(text, room, density) {
        val full = most / density.fontScale
        val wide = measurer.measure(text, Ix.heavy(full, tracking), maxLines = 1, softWrap = false, density = density).size.width
        val fit = with(density) { room.toPx() } / wide.coerceAtLeast(1)
        (full * fit.coerceAtMost(1f)).coerceAtLeast(least / density.fontScale)
    }
}

/** Turns text a quarter, reading upwards, and gives it the room it needs that way round, at most [length] long. */
internal fun Modifier.quarterTurn(length: Dp = Dp.Unspecified) = layout { measurable, _ ->
    val p = measurable.measure(if (length == Dp.Unspecified) Constraints() else Constraints(maxWidth = length.roundToPx().coerceAtLeast(0)))
    layout(p.height, p.width) {
        p.placeWithLayer((p.height - p.width) / 2, (p.width - p.height) / 2) { rotationZ = -90f }
    }
}

/** Height of a Geist capital as a share of the type size. */
private const val CAP_HEIGHT = 0.71f

/** Takes only the room of capitals [height] px tall, standing on their baseline, without the air a line keeps for accents and tails. */
private fun Modifier.capitals(height: Float) = layout { measurable, constraints ->
    val p = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    layout(p.width, height.roundToInt()) { p.place(0, height.roundToInt() - p[FirstBaseline]) }
}

/**
 * Where a month starts in the list, as a poster: its three letters as large as the block takes, the year up the
 * side and its days along the foot. Days of the last two weeks keep the smaller [DayHeading].
 */
@Composable
internal fun MonthHeading(month: String, year: String, count: Int, days: IntArray? = null) {
    val density = LocalDensity.current
    OnBlock(LocalIndexColors.current.block, Modifier.padding(top = 26.dp, bottom = 4.dp)) {
        val c = LocalIndexColors.current
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 14.dp, top = 6.dp), verticalAlignment = Alignment.Bottom) {
            BoxWithConstraints(Modifier.weight(1f).padding(top = 14.dp, bottom = 10.dp)) {
                val letters = month.uppercase(Locale.ENGLISH)
                val size = fittedSize(letters, maxWidth, most = 148f, least = 60f, tracking = -0.065f)
                Text(letters, style = Ix.heavy(size, -0.065f), color = c.ink, maxLines = 1, softWrap = false, modifier = Modifier.capitals(with(density) { (size * CAP_HEIGHT).sp.toPx() }))
            }
            Text(year, style = Ix.heavy(38f / density.fontScale, -0.04f), color = c.ink, softWrap = false, modifier = Modifier.padding(bottom = 10.dp).quarterTurn())
        }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp)) {
            if (days != null) MonthDayStrip(days)
            IxLabel(if (count == 1) "1 entry" else "$count entries", modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/**
 * The Spaces as solid tiles in their own colour, fullest first, two to a row and each as wide as its share of that
 * row. With many Spaces the tiles get lower, so they still stand on Find together with the types.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SpaceTiles(spaces: List<Space>, counts: IndexCounts?, onBrowse: (Long) -> Unit, onEdit: (Space) -> Unit, modifier: Modifier = Modifier) {
    fun held(space: Space) = counts?.bySpace?.get(space.id) ?: 0
    val rows = spaces.sortedByDescending(::held).chunked(2)
    val low = rows.size > 3
    Column(modifier.padding(horizontal = 16.dp).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        rows.forEach { pair ->
            val total = pair.sumOf(::held)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                pair.forEach { space ->
                    val fill = spaceTone(space.colorHex)
                    val share = if (total == 0) 0.5f else (held(space).toFloat() / total).coerceIn(0.36f, 0.64f)
                    val canEdit = space.id != DefaultSpaces.Inbox.id
                    Row(
                        Modifier.weight(if (pair.size == 1) 1f else share).height(if (low) 44.dp else 66.dp).background(fill)
                            .combinedClickable(
                                onClick = { onBrowse(space.id) },
                                onLongClick = if (canEdit) ({ onEdit(space) }) else null,
                                onLongClickLabel = if (canEdit) "Edit ${space.name}" else null
                            )
                            .padding(horizontal = if (low) 10.dp else 12.dp, vertical = if (low) 0.dp else 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val ink = inkOn(fill)
                        Text(
                            space.name, style = Ix.heavy(if (low) 17f else 20f, -0.03f), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).align(if (low) Alignment.CenterVertically else Alignment.Bottom)
                        )
                        if (counts != null) Text(
                            groupedCount(held(space)), style = Ix.heavy(if (low) 20f else 30f, -0.04f), color = ink, maxLines = 1, softWrap = false,
                            modifier = Modifier.align(if (low) Alignment.CenterVertically else Alignment.Top)
                        )
                    }
                }
            }
        }
    }
}
