package io.github.tebben.kist.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.ui.theme.LocalKistColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/*
 * K.01 instrument kit: the pieces the redesign concept is built from.
 *
 *  - Display: one near-black LCD window at the top of every screen, with a 5×7 dot-matrix mode word,
 *    mono readouts, the engine LED and an activity meter that animates while anything is processing.
 *  - Keys: rounded-square keycaps. One function colour per action (orange = capture, yellow = find,
 *    blue = ask), filled when that action is armed, so the colour always tells you what a tap will do.
 *  - LEDs: 6.dp squares, green = local engine ready, orange = working, grey = idle.
 */

// ---------------------------------------------------------------------------------------------------
// 5×7 dot-matrix font (uppercase, digits, a few marks), same grid as the launcher mark.
// ---------------------------------------------------------------------------------------------------

private val DOT_FONT: Map<Char, List<String>> = mapOf(
    'A' to listOf(".###.", "#...#", "#...#", "#####", "#...#", "#...#", "#...#"),
    'B' to listOf("####.", "#...#", "#...#", "####.", "#...#", "#...#", "####."),
    'C' to listOf(".###.", "#...#", "#....", "#....", "#....", "#...#", ".###."),
    'D' to listOf("####.", "#...#", "#...#", "#...#", "#...#", "#...#", "####."),
    'E' to listOf("#####", "#....", "#....", "####.", "#....", "#....", "#####"),
    'F' to listOf("#####", "#....", "#....", "####.", "#....", "#....", "#...."),
    'G' to listOf(".###.", "#...#", "#....", "#.###", "#...#", "#...#", ".####"),
    'H' to listOf("#...#", "#...#", "#...#", "#####", "#...#", "#...#", "#...#"),
    'I' to listOf("#####", "..#..", "..#..", "..#..", "..#..", "..#..", "#####"),
    'J' to listOf("..###", "...#.", "...#.", "...#.", "...#.", "#..#.", ".##.."),
    'K' to listOf("#...#", "#..#.", "#.#..", "##...", "#.#..", "#..#.", "#...#"),
    'L' to listOf("#....", "#....", "#....", "#....", "#....", "#....", "#####"),
    'M' to listOf("#...#", "##.##", "#.#.#", "#.#.#", "#...#", "#...#", "#...#"),
    'N' to listOf("#...#", "#...#", "##..#", "#.#.#", "#..##", "#...#", "#...#"),
    'O' to listOf(".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."),
    'P' to listOf("####.", "#...#", "#...#", "####.", "#....", "#....", "#...."),
    'Q' to listOf(".###.", "#...#", "#...#", "#...#", "#.#.#", "#..#.", ".##.#"),
    'R' to listOf("####.", "#...#", "#...#", "####.", "#.#..", "#..#.", "#...#"),
    'S' to listOf(".####", "#....", "#....", ".###.", "....#", "....#", "####."),
    'T' to listOf("#####", "..#..", "..#..", "..#..", "..#..", "..#..", "..#.."),
    'U' to listOf("#...#", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."),
    'V' to listOf("#...#", "#...#", "#...#", "#...#", "#...#", ".#.#.", "..#.."),
    'W' to listOf("#...#", "#...#", "#...#", "#.#.#", "#.#.#", "#.#.#", ".#.#."),
    'X' to listOf("#...#", "#...#", ".#.#.", "..#..", ".#.#.", "#...#", "#...#"),
    'Y' to listOf("#...#", "#...#", ".#.#.", "..#..", "..#..", "..#..", "..#.."),
    'Z' to listOf("#####", "....#", "...#.", "..#..", ".#...", "#....", "#####"),
    '0' to listOf(".###.", "#...#", "#..##", "#.#.#", "##..#", "#...#", ".###."),
    '1' to listOf("..#..", ".##..", "..#..", "..#..", "..#..", "..#..", ".###."),
    '2' to listOf(".###.", "#...#", "....#", "...#.", "..#..", ".#...", "#####"),
    '3' to listOf("####.", "....#", "....#", ".###.", "....#", "....#", "####."),
    '4' to listOf("...#.", "..##.", ".#.#.", "#..#.", "#####", "...#.", "...#."),
    '5' to listOf("#####", "#....", "####.", "....#", "....#", "#...#", ".###."),
    '6' to listOf("..##.", ".#...", "#....", "####.", "#...#", "#...#", ".###."),
    '7' to listOf("#####", "....#", "...#.", "..#..", ".#...", ".#...", ".#..."),
    '8' to listOf(".###.", "#...#", "#...#", ".###.", "#...#", "#...#", ".###."),
    '9' to listOf(".###.", "#...#", "#...#", ".####", "....#", "...#.", ".##.."),
    ':' to listOf(".....", "..#..", "..#..", ".....", "..#..", "..#..", "....."),
    '-' to listOf(".....", ".....", ".....", ".###.", ".....", ".....", "....."),
    '.' to listOf(".....", ".....", ".....", ".....", ".....", ".##..", ".##.."),
    '?' to listOf(".###.", "#...#", "....#", "...#.", "..#..", ".....", "..#.."),
    ' ' to listOf(".....", ".....", ".....", ".....", ".....", ".....", ".....")
)

/**
 * Text drawn as 5×7 LED dots. Unlit dots stay faintly visible ([unlit]), like a real matrix display.
 * [pitch] is the distance between dot centres; one blank column separates glyphs.
 */
@Composable
fun DotMatrixText(
    text: String,
    lit: Color,
    unlit: Color,
    modifier: Modifier = Modifier,
    pitch: Dp = 3.dp,
    accentLastDot: Color? = null
) {
    val glyphs = text.uppercase().map { DOT_FONT[it] ?: DOT_FONT.getValue(' ') }
    val columns = (glyphs.size * 6 - 1).coerceAtLeast(1)
    Canvas(modifier = modifier.size(width = pitch * columns, height = pitch * 7)) {
        val p = pitch.toPx()
        val r = p * 0.36f
        glyphs.forEachIndexed { g, rows ->
            for (y in 0 until 7) {
                for (x in 0 until 5) {
                    val on = rows[y][x] == '#'
                    val isLast = accentLastDot != null && g == glyphs.lastIndex && y == 6 && x == 4
                    val c = when {
                        isLast -> accentLastDot!!
                        on -> lit
                        else -> unlit
                    }
                    drawCircle(c, radius = r, center = Offset((g * 6 + x) * p + p / 2, y * p + p / 2))
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------
// LEDs and the activity meter
// ---------------------------------------------------------------------------------------------------

/** Square status LED; [blinking] pulses it (used for "working"). */
@Composable
fun Led(color: Color, modifier: Modifier = Modifier, size: Dp = 6.dp, blinking: Boolean = false) {
    val alpha = if (blinking) {
        val t = rememberInfiniteTransition(label = "led")
        t.animateFloat(
            initialValue = 1f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(tween(520, easing = LinearEasing), RepeatMode.Reverse),
            label = "led-alpha"
        ).value
    } else {
        1f
    }
    Box(
        modifier = modifier
            .size(size)
            .alpha(alpha)
            .clip(RoundedCornerShape(1.5.dp))
            .background(color)
    )
}

/**
 * Row of thin vertical bars across the bottom of the display. Idle: a flat dim baseline. Busy: a
 * travelling waveform in [color], so processing is visible from every screen without hunting for a card.
 */
@Composable
fun ActivityMeter(busy: Boolean, color: Color, modifier: Modifier = Modifier, bars: Int = 40) {
    val colors = LocalKistColors.current
    val t = rememberInfiniteTransition(label = "meter")
    val phase by t.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1_400, easing = LinearEasing)),
        label = "meter-phase"
    )
    Canvas(modifier = modifier.fillMaxWidth().height(14.dp)) {
        val gap = 2.dp.toPx()
        val w = (size.width - gap * (bars - 1)) / bars
        for (i in 0 until bars) {
            val x = i * (w + gap)
            val level = if (busy) {
                val u = i.toFloat() / bars
                val a = sin((u * 3f - phase) * 2f * PI.toFloat())
                val b = sin((u * 7f + phase * 2f) * 2f * PI.toFloat()) * 0.35f
                (0.25f + 0.75f * abs(a * 0.8f + b)).coerceIn(0.12f, 1f)
            } else {
                0.14f
            }
            val h = size.height * level
            drawRoundRect(
                color = if (busy) color.copy(alpha = 0.35f + 0.65f * level) else colors.displayDim,
                topLeft = Offset(x, size.height - h),
                size = Size(w, h),
                cornerRadius = CornerRadius(1.dp.toPx())
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------------
// Display
// ---------------------------------------------------------------------------------------------------

/** Engine LED state shown on the display (and in the Local Engine sheet). */
enum class EngineLed { IDLE, READY, BUSY }

/** One line of the display ticker: a short mono key in the mode colour, then the memory-derived text. */
data class TickerLine(val key: String, val text: String)

/**
 * Slim display strip heading every screen (40.dp): the dot-matrix K mark with its one pixel lit in the
 * current mode colour, then a ticker line taken from your archive (next upcoming date, last save, hit count,
 * last answer), then the engine LED. While anything processes, the ticker swaps for the moving level meter.
 *
 * ```
 * ┌────────────────────────────────────────────────┐
 * │ K │ NEXT  Dentist · 2026-12-22 09:30     ■ FALLBACK │
 * │ K │ ▂▅▇▅▂▁▂▅▇▅▂▁▂▅▇▅▂▁  READING 2        ■ FALLBACK │
 * └────────────────────────────────────────────────┘
 * ```
 */
@Composable
fun InstrumentDisplay(
    modeColor: Color,
    ticker: TickerLine,
    engineLabel: String,
    engineLed: EngineLed,
    busy: Boolean,
    busyLabel: String?,
    onOpenEngine: () -> Unit,
    modifier: Modifier = Modifier,
    onToggleStyle: () -> Unit = {}
) {
    val colors = LocalKistColors.current
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(shape)
            .background(colors.display)
            .border(1.dp, colors.border, shape)
            .padding(start = 11.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        DotMatrixText(
            text = "K",
            lit = colors.displayInk,
            unlit = colors.displayDim,
            pitch = 2.4.dp,
            accentLastDot = modeColor,
            modifier = Modifier.clickable(onClick = onToggleStyle)
        )
        Box(Modifier.width(1.dp).height(18.dp).background(colors.displayDim))
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (busy) {
                ActivityMeter(busy = true, color = colors.signal, modifier = Modifier.weight(1f), bars = 24)
                Text(
                    text = busyLabel ?: "WORKING",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.signal,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            } else {
                Text(
                    text = ticker.key,
                    style = MaterialTheme.typography.labelSmall,
                    color = modeColor,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Text(
                    text = ticker.text,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.displayInk,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .clickable(onClick = onOpenEngine)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Led(
                color = when (engineLed) {
                    EngineLed.READY -> colors.ledGreen
                    EngineLed.BUSY -> colors.signal
                    EngineLed.IDLE -> colors.displayMuted
                },
                blinking = engineLed == EngineLed.BUSY
            )
            Text(
                // "LOCAL · FALLBACK" -> "FALLBACK": everything is local, the mode is what changes.
                text = engineLabel.substringAfterLast('·').trim(),
                style = MaterialTheme.typography.labelSmall,
                color = colors.displayMuted,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

/** Which header the screens use; switchable in Local Engine (or by tapping the dot-matrix mark). */
enum class HeaderStyle { PANEL, STRIP }

/**
 * Big instrument panel (the first K.01 version): dot-matrix mode word, dot-matrix clock, mono readouts,
 * engine LED and a full-width activity meter.
 */
@Composable
fun InstrumentPanel(
    mode: String,
    modeColor: Color,
    index: Int,
    readouts: List<String>,
    clock: String,
    engineLabel: String,
    engineLed: EngineLed,
    busy: Boolean,
    busyLabel: String?,
    onOpenEngine: () -> Unit,
    modifier: Modifier = Modifier,
    onToggleStyle: () -> Unit = {}
) {
    val colors = LocalKistColors.current
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.display)
            .border(1.dp, colors.border, shape)
            .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DotMatrixText(
                text = mode,
                lit = modeColor,
                unlit = colors.displayDim,
                pitch = 3.6.dp,
                modifier = Modifier.clickable(onClick = onToggleStyle)
            )
            Spacer(Modifier.weight(1f))
            DotMatrixText(text = clock, lit = colors.displayInk, unlit = colors.displayDim, pitch = 2.4.dp)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "%02d/03".format(index),
                style = MaterialTheme.typography.labelSmall,
                color = modeColor,
                fontWeight = FontWeight.Bold
            )
            readouts.forEach {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.displayMuted,
                    maxLines = 1
                )
            }
            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(onClick = onOpenEngine)
                    .border(1.dp, colors.displayDim, RoundedCornerShape(4.dp))
                    .padding(horizontal = 7.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Led(
                    color = when (engineLed) {
                        EngineLed.READY -> colors.ledGreen
                        EngineLed.BUSY -> colors.signal
                        EngineLed.IDLE -> colors.displayMuted
                    },
                    blinking = engineLed == EngineLed.BUSY
                )
                Text(
                    text = engineLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.displayInk,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ActivityMeter(busy = busy, color = colors.signal, modifier = Modifier.weight(1f))
            Text(
                text = busyLabel ?: "IDLE",
                style = MaterialTheme.typography.labelSmall,
                color = if (busy) colors.signal else colors.displayMuted,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------------
// Keys
// ---------------------------------------------------------------------------------------------------

/**
 * A keycap. [armed] fills it with its function colour (ink switches to [onKey]); otherwise it is a
 * hairline key with a small LED in that colour, so every key still shows what it does.
 */
@Composable
fun KeyCap(
    color: Color,
    armed: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    number: String? = null,
    showLed: Boolean = true,
    content: @Composable RowScope.(ink: Color) -> Unit
) {
    val colors = LocalKistColors.current
    val shape = RoundedCornerShape(8.dp)
    val fill by animateColorAsState(if (armed) color else colors.card, label = "key-fill")
    val ink = if (armed) colors.onKey else if (enabled) colors.ink else colors.muted
    Box(
        modifier = modifier
            .clip(shape)
            .background(fill)
            .border(1.dp, if (armed) color else colors.border, shape)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        if (number != null) {
            Text(
                text = number,
                style = MaterialTheme.typography.labelSmall,
                color = if (armed) colors.onKey.copy(alpha = 0.6f) else colors.muted,
                modifier = Modifier.align(Alignment.TopStart).padding(start = 7.dp, top = 5.dp)
            )
        }
        if (showLed && !armed) {
            Led(
                color = if (enabled) color else colors.border,
                size = 5.dp,
                modifier = Modifier.align(Alignment.TopEnd).padding(end = 7.dp, top = 7.dp)
            )
        }
        Row(
            modifier = Modifier.fillMaxHeight().align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally)
        ) {
            content(ink)
        }
    }
}

/** Round LED-style dot used inside chips (Space swatches stay square via [SpaceInlineMarker]). */
@Composable
fun RoundLed(color: Color, size: Dp = 6.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color))
}

/** Thin vertical hairline used inside slots. */
@Composable
fun VerticalHairline(color: Color, modifier: Modifier = Modifier) {
    Box(modifier.width(1.dp).fillMaxHeight().background(color))
}

/**
 * Numbered section header used on spec-sheet screens (inspector, Local Engine): a hairline, then
 * `02 ■ TITLE` with an optional mono tag on the right.
 */
@Composable
fun SectionHeader(number: String, title: String, led: Color, modifier: Modifier = Modifier, tag: String? = null) {
    val colors = LocalKistColors.current
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = number, style = MaterialTheme.typography.labelSmall, color = colors.muted)
            Led(color = led, size = 5.dp)
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = colors.ink,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            if (tag != null) {
                Text(text = tag, style = MaterialTheme.typography.labelSmall, color = colors.muted, maxLines = 1)
            }
        }
    }
}

/** Determinate segmented meter (e.g. download progress): [segments] blocks, lit up to [fraction]. */
@Composable
fun SegmentMeter(fraction: Float, color: Color, modifier: Modifier = Modifier, segments: Int = 24) {
    val colors = LocalKistColors.current
    val lit = (fraction.coerceIn(0f, 1f) * segments).toInt()
    Row(modifier = modifier.fillMaxWidth().height(10.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        repeat(segments) { i ->
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(1.dp))
                    .background(if (i < lit) color else colors.border)
            )
        }
    }
}
