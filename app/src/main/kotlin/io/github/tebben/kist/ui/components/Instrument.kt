package io.github.tebben.kist.ui.components

import androidx.compose.foundation.layout.offset
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    accentLastDot: Color? = null,
    dimLeadingZeros: Boolean = false
) {
    val upper = text.uppercase()
    val glyphs = upper.map { DOT_FONT[it] ?: DOT_FONT.getValue(' ') }
    val firstSignificant = if (dimLeadingZeros) {
        upper.indexOfFirst { it != '0' && it != ' ' }.let { if (it < 0) upper.lastIndex else it }
    } else 0
    val columns = (glyphs.size * 6 - 1).coerceAtLeast(1)
    Canvas(modifier = modifier.size(width = pitch * columns, height = pitch * 7)) {
        val p = pitch.toPx()
        val r = p * 0.36f
        glyphs.forEachIndexed { g, rows ->
            val dimmed = dimLeadingZeros && g < firstSignificant
            for (y in 0 until 7) {
                for (x in 0 until 5) {
                    val on = rows[y][x] == '#'
                    val isLast = accentLastDot != null && g == glyphs.lastIndex && y == 6 && x == 4
                    val c = when {
                        isLast -> accentLastDot
                        on && dimmed -> lit.copy(alpha = 0.22f)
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

/** A status word on the LCD. [OFF] stays faintly visible (ghosted), like an unlit LCD annunciator. */
enum class StatusState { OFF, ON, READY, BUSY }

data class StatusWord(val label: String, val state: StatusState)

private val SEGMENTS: Map<Char, String> = mapOf(
    '0' to "abcdef", '1' to "bc", '2' to "abdeg", '3' to "abcdg", '4' to "bcfg",
    '5' to "acdfg", '6' to "acdefg", '7' to "abc", '8' to "abcdefg", '9' to "abcdfg", ' ' to "", '-' to "g"
)

/**
 * Digits drawn as seven-segment LCD numerals ([text] may hold digits, spaces, `-` and `:`). With [ghost] set the
 * unlit segments stay faintly visible, so a blank position still shows its "8".
 */
@Composable
fun SegmentText(
    text: String,
    lit: Color,
    height: Dp,
    modifier: Modifier = Modifier,
    ghost: Color? = null
) {
    val digitW = height * 0.56f
    val gap = height * 0.16f
    val colonW = height * 0.24f
    val chars = text.toList()
    val totalW = chars.foldIndexed(0.dp) { i, acc, c ->
        acc + (if (c == ':') colonW else digitW) + (if (i < chars.lastIndex) gap else 0.dp)
    }
    Canvas(
        modifier = modifier
            .size(totalW, height)
            .semantics { contentDescription = text.trim() }
    ) {
        val h = size.height
        val w = digitW.toPx()
        val t = h * 0.12f
        val inset = t * 0.22f
        val mid = h / 2f
        fun horizontal(x: Float, y: Float): Path = Path().apply {
            moveTo(x + t / 2 + inset, y)
            lineTo(x + t + inset, y - t / 2)
            lineTo(x + w - t - inset, y - t / 2)
            lineTo(x + w - t / 2 - inset, y)
            lineTo(x + w - t - inset, y + t / 2)
            lineTo(x + t + inset, y + t / 2)
            close()
        }
        fun vertical(x: Float, top: Float, bottom: Float): Path = Path().apply {
            moveTo(x, top + inset)
            lineTo(x + t / 2, top + t / 2 + inset)
            lineTo(x + t / 2, bottom - t / 2 - inset)
            lineTo(x, bottom - inset)
            lineTo(x - t / 2, bottom - t / 2 - inset)
            lineTo(x - t / 2, top + t / 2 + inset)
            close()
        }
        var x = 0f
        chars.forEachIndexed { i, c ->
            if (c == ':') {
                val cw = colonW.toPx()
                val dot = Size(t, t)
                drawRect(lit, Offset(x + (cw - t) / 2, h * 0.30f - t / 2), dot)
                drawRect(lit, Offset(x + (cw - t) / 2, h * 0.70f - t / 2), dot)
                x += cw
            } else {
                val on = SEGMENTS[c] ?: ""
                val paths = mapOf(
                    'a' to horizontal(x, t / 2),
                    'g' to horizontal(x, mid),
                    'd' to horizontal(x, h - t / 2),
                    'f' to vertical(x + t / 2, t / 2, mid),
                    'b' to vertical(x + w - t / 2, t / 2, mid),
                    'e' to vertical(x + t / 2, mid, h - t / 2),
                    'c' to vertical(x + w - t / 2, mid, h - t / 2)
                )
                paths.forEach { (name, path) ->
                    if (name in on) drawPath(path, lit) else if (ghost != null) drawPath(path, ghost)
                }
                x += w
            }
            if (i < chars.lastIndex) x += gap.toPx()
        }
    }
}

/** Unlit LCD ink: segments and status words that are off. */
internal val LcdGhost = Color(0xFF26262B)

@Composable
private fun StatusWords(words: List<StatusWord>, modifier: Modifier = Modifier, activeColor: Color? = null) {
    val colors = LocalKistColors.current
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        words.forEach { word ->
            Text(
                text = word.label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                color = when (word.state) {
                    StatusState.OFF -> LcdGhost
                    StatusState.ON -> activeColor ?: colors.displayInk
                    StatusState.READY -> colors.ledGreen
                    StatusState.BUSY -> colors.signal
                }
            )
        }
    }
}

/** Ticker line, or the level meter with its label while anything processes. */
@Composable
private fun RowScope.TickerOrMeter(ticker: TickerLine, modeColor: Color, busy: Boolean, busyLabel: String?, bars: Int) {
    val colors = LocalKistColors.current
    if (busy) {
        Text(
            text = busyLabel ?: "WORKING",
            style = MaterialTheme.typography.labelSmall,
            color = colors.signal,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        ActivityMeter(busy = true, color = colors.signal, modifier = Modifier.weight(1f), bars = bars)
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
            // A real ticker: a line too long for the window scrolls past a few times instead of being cut.
            modifier = Modifier.weight(1f).basicMarquee()
        )
    }
}

/**
 * Slim LCD strip heading every screen (40.dp): the memory counter in seven-segment digits (orange while
 * anything is being read or saved), a ticker line taken from your archive (next upcoming date, last save,
 * hit count, last answer) and the status words (tap for Local Engine). While anything processes, the ticker
 * swaps for the moving level meter. Tapping the counter switches to the big display.
 *
 * ```
 * ┌──────────────────────────────────────────────────┐
 * │ 1023 │ NEXT  Dentist · in 6 d        AI OCR GPS LOCK │
 * │ 1024 │ READING ▂▅▇▅▂▁▂▅▇▅▂▁▂▅▇       AI OCR GPS LOCK │
 * └──────────────────────────────────────────────────┘
 * ```
 */
@Composable
fun InstrumentDisplay(
    modeColor: Color,
    ticker: TickerLine,
    counter: Int,
    statuses: List<StatusWord>,
    busy: Boolean,
    busyLabel: String?,
    onOpenEngine: () -> Unit,
    modifier: Modifier = Modifier,
    onToggleStyle: () -> Unit = {}
) {
    val colors = LocalKistColors.current
    val haptics = rememberKistHaptics()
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
        SegmentText(
            text = "%03d".format(counter),
            lit = if (busy) colors.signal else colors.displayInk,
            height = 18.dp,
            modifier = Modifier.clickable {
                haptics.tick()
                onToggleStyle()
            }
        )
        Box(Modifier.width(1.dp).height(18.dp).background(colors.displayDim))
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TickerOrMeter(ticker, modeColor, busy, busyLabel, bars = 20)
        }
        StatusWords(
            words = statuses,
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .clickable {
                    haptics.keyPress()
                    onOpenEngine()
                }
                .padding(start = 4.dp, end = 7.dp, top = 10.dp, bottom = 10.dp)
        )
    }
}

/** Which header the screens use; switchable in Local Engine (or by tapping the counter). */
enum class HeaderStyle { PANEL, STRIP }

/**
 * The big LCD display: a seven-segment counter with ghost segments ([counterLabel] says what it counts:
 * `MEM`, `HITS`, `ASKED`), the clock, the three mode words with the current one lit in [modeColor], the
 * status words (tap for Local Engine), and a bottom line with the ticker or the level meter.
 */
@Composable
fun InstrumentPanel(
    modeIndex: Int,
    modeColor: Color,
    counterLabel: String,
    counter: Int,
    counterColor: Color,
    clock: String,
    ticker: TickerLine,
    statuses: List<StatusWord>,
    busy: Boolean,
    busyLabel: String?,
    onOpenEngine: () -> Unit,
    modifier: Modifier = Modifier,
    onToggleStyle: () -> Unit = {}
) {
    val colors = LocalKistColors.current
    val haptics = rememberKistHaptics()
    // Full bleed (ADR 0018): the display is a black band from edge to edge between two hairlines.
    // It starts under the status bar, which keeps the app background so the system icons stay apart.
    Column(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                val half = 0.5.dp.toPx()
                drawLine(colors.border, Offset(0f, half), Offset(size.width, half), 1.dp.toPx())
                val y = size.height - half
                drawLine(colors.border, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            }
            .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(
                modifier = Modifier.clickable {
                    haptics.tick()
                    onToggleStyle()
                },
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = counterLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.sp,
                    color = colors.displayMuted
                )
                SegmentText(
                    text = "%4d".format(counter.coerceIn(0, 9999)),
                    lit = if (busy) colors.signal else counterColor,
                    height = 26.dp,
                    ghost = LcdGhost
                )
            }
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SegmentText(text = clock, lit = colors.displayInk, height = 14.dp)
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable {
                            haptics.keyPress()
                            onOpenEngine()
                        },
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StatusWords(
                        words = listOf("STREAM", "VAULT", "ASK").mapIndexed { i, label ->
                            StatusWord(label, if (i == modeIndex) StatusState.ON else StatusState.OFF)
                        },
                        activeColor = modeColor
                    )
                    StatusWords(words = statuses)
                }
            }
        }
        Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(1.dp).background(colors.displayDim))
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TickerOrMeter(ticker, modeColor, busy, busyLabel, bars = 32)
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
    val haptics = rememberKistHaptics()
    val shape = RoundedCornerShape(8.dp)
    val fill by animateColorAsState(if (armed) color else colors.card, label = "key-fill")
    val ink = if (armed) colors.onKey else if (enabled) colors.ink else colors.muted
    Box(
        modifier = modifier
            .clip(shape)
            .background(fill)
            .border(1.dp, if (armed) color else colors.border, shape)
            .clickable(enabled = enabled) {
                haptics.keyPress()
                onClick()
            }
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

/**
 * Hardware slide switch for an on/off setting: a recessed track with a square knob that slides to the lit
 * side, and the state spelled out next to it. [canTurnOn] `false` still lets the user switch it off.
 */
@Composable
fun SlideSwitch(
    on: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    canTurnOn: Boolean = true,
    name: String? = null
) {
    val colors = LocalKistColors.current
    val haptics = rememberKistHaptics()
    val enabled = on || canTurnOn
    val knobX by animateDpAsState(targetValue = if (on) 30.dp else 0.dp, label = "knob")
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .toggleable(value = on, enabled = enabled, role = Role.Switch) { next ->
                haptics.toggle(next)
                onChange(next)
            }
            .semantics { if (name != null) contentDescription = name }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(width = 60.dp, height = 30.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(colors.recessed)
                .border(1.dp, if (on) colors.signal else colors.border, RoundedCornerShape(6.dp))
                .padding(3.dp)
        ) {
            Box(
                modifier = Modifier
                    .offset(x = knobX)
                    .size(24.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (on) colors.signal else if (enabled) colors.muted else colors.border)
            )
        }
        Text(
            text = if (on) "ON" else "OFF",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = if (on) colors.signal else colors.muted
        )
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
