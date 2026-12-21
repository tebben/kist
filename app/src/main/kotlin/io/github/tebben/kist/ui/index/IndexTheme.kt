package io.github.tebben.kist.ui.index

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.ui.components.rememberKistHaptics
import io.github.tebben.kist.R

/** Index palette: near-white, near-black and one orange. Nothing else carries colour except photos. */
@Immutable
internal data class IndexColors(
    val bg: Color,
    val ink: Color,
    val ink2: Color,
    val ink3: Color,
    val hair: Color,
    val sunk: Color,
    val accent: Color,
    val onAccent: Color,
    val accentInk: Color,
    /** Outlines of keys, chips, tiles and fields. */
    val line: Color,
    /** The heavy rule under headings, and how thick it is: lighter in dark, where a bright line weighs more. */
    val rule: Color,
    val ruleThick: Dp,
    /** Surface of the strips that stand out from the page (the Next strip, the active tab, the Find bar). */
    val strip: Color,
    val onStrip: Color,
    /** Selection and search highlight: ink in light, the orange in dark. */
    val active: Color,
    val onActive: Color,
    val isDark: Boolean,
    val blocks: IndexBlocks? = null
)

internal val IndexLight = IndexColors(
    bg = Color(0xFFF7F7F4),
    ink = Color(0xFF0D0D0C),
    ink2 = Color(0xFF3A3A38),
    ink3 = Color(0xFF686865),
    hair = Color(0xFFD2D2CD),
    sunk = Color(0xFFEAEAE6),
    accent = Color(0xFFFF5B1F),
    onAccent = Color(0xFF0D0D0C),
    accentInk = Color(0xFFBF3A06),
    line = Color(0xFF0D0D0C),
    rule = Color(0xFF0D0D0C),
    ruleThick = 3.dp,
    strip = Color(0xFF0D0D0C),
    onStrip = Color(0xFFF7F7F4),
    active = Color(0xFF0D0D0C),
    onActive = Color(0xFFF7F7F4),
    isDark = false
)

/** Dark is its own palette, not the light one flipped: warm charcoal, dimmed text, grey rules, orange for selection. */
internal val IndexDark = IndexColors(
    bg = Color(0xFF161614),
    ink = Color(0xFFE4E3DD),
    ink2 = Color(0xFFBDBCB5),
    ink3 = Color(0xFF8B8A84),
    hair = Color(0xFF2F2F2C),
    sunk = Color(0xFF1F1F1D),
    accent = Color(0xFFFF6A33),
    onAccent = Color(0xFF0D0D0C),
    accentInk = Color(0xFFFF8552),
    line = Color(0xFF6E6D68),
    rule = Color(0xFF6E6D68),
    ruleThick = 2.dp,
    strip = Color(0xFF262624),
    onStrip = Color(0xFFE4E3DD),
    active = Color(0xFFFF6A33),
    onActive = Color(0xFF0D0D0C),
    isDark = true
)

internal val LocalIndexColors = staticCompositionLocalOf { IndexLight }

@OptIn(ExperimentalTextApi::class)
private fun sans(weight: Int) = Font(
    resId = R.font.geist_sans,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight))
)

@OptIn(ExperimentalTextApi::class)
private fun mono(weight: Int) = Font(
    resId = R.font.geist_mono,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight))
)

internal val IxSans = FontFamily(sans(400), sans(500), sans(600), sans(650), sans(700), sans(850))
internal val IxMono = FontFamily(mono(400), mono(500), mono(600))

/** Type scale of the Index look: heavy headings, 15 to 16.5 sp reading text, 12 sp mono labels. */
internal object Ix {
    /** Heavy heading or figure at [size] sp, tracked in slightly so it reads as one block. */
    fun heavy(size: Float, tracking: Float = -0.04f) = TextStyle(
        fontFamily = IxSans,
        fontWeight = FontWeight(850),
        fontSize = size.sp,
        lineHeight = (size * 1.04f).sp,
        letterSpacing = (size * tracking).sp
    )

    val title = TextStyle(fontFamily = IxSans, fontWeight = FontWeight(650), fontSize = 16.5.sp, lineHeight = 21.sp, letterSpacing = (-0.2).sp)
    val body = TextStyle(fontFamily = IxSans, fontWeight = FontWeight(400), fontSize = 15.sp, lineHeight = 21.sp)
    val reading = TextStyle(fontFamily = IxSans, fontWeight = FontWeight(400), fontSize = 16.5.sp, lineHeight = 24.sp)
    /** An answer from Kist: the largest running text in the app, because it is what you came for. */
    val answer = TextStyle(fontFamily = IxSans, fontWeight = FontWeight(500), fontSize = 20.sp, lineHeight = 28.sp, letterSpacing = (-0.2).sp)
    val key = TextStyle(fontFamily = IxSans, fontWeight = FontWeight(600), fontSize = 14.5.sp, lineHeight = 18.sp)
    val label = TextStyle(fontFamily = IxMono, fontWeight = FontWeight(500), fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.6.sp)
    val mono = TextStyle(fontFamily = IxMono, fontWeight = FontWeight(600), fontSize = 13.sp, lineHeight = 17.sp)
    val field = TextStyle(fontFamily = IxSans, fontWeight = FontWeight(400), fontSize = 16.5.sp, lineHeight = 23.sp)
}

/** Uppercase mono label (`TRY ASKING`, `INBOX · LEIDEN`). */
@Composable
internal fun IxLabel(text: String, modifier: Modifier = Modifier, color: Color = LocalIndexColors.current.ink3, maxLines: Int = 1) {
    Text(text.uppercase(), modifier = modifier, style = Ix.label, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

/** Horizontal rule: the heavy one under headings by default, a 1 dp hairline between entries. */
@Composable
internal fun IxRule(modifier: Modifier = Modifier, thick: Dp = LocalIndexColors.current.ruleThick, color: Color = LocalIndexColors.current.rule) {
    Box(modifier.fillMaxWidth().height(thick).background(color))
}

internal enum class IxKeyStyle { OUTLINE, FILLED, PRIMARY, PLAIN, OFF }

/**
 * Square key with an optional icon and a word. [onDark] is for keys that sit on an ink surface (the bar in Find
 * mode), where outline and text flip to the page colour.
 */
@Composable
internal fun IxKey(
    label: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: IxGlyph? = null,
    style: IxKeyStyle = IxKeyStyle.OUTLINE,
    onDark: Boolean = false,
    height: Dp = 46.dp,
    description: String? = null
) {
    val c = LocalIndexColors.current
    val ink = if (onDark) c.onStrip else c.ink
    val line = if (onDark) c.onStrip else c.line
    val page = if (onDark) c.strip else c.bg
    // A held key inverts, like a lit key on a hardware panel: ink fills it and its word takes the page colour.
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    KeyDownHaptic(pressed, enabled = style != IxKeyStyle.OFF)
    val (bg, fg, border) = when (style) {
        IxKeyStyle.OUTLINE -> if (pressed) Triple(ink, page, ink) else Triple(Color.Transparent, ink, line)
        IxKeyStyle.FILLED -> if (pressed) Triple(page, ink, ink) else Triple(ink, page, ink)
        IxKeyStyle.PRIMARY -> if (pressed) Triple(ink, c.accent, ink) else Triple(c.accent, c.onAccent, c.accent)
        IxKeyStyle.PLAIN -> if (pressed) Triple(ink, page, ink) else Triple(Color.Transparent, ink, Color.Transparent)
        IxKeyStyle.OFF -> Triple(c.sunk, c.ink3, c.hair)
    }
    Row(
        modifier = modifier
            .height(height)
            .background(bg)
            .border(IxStroke.key, border)
            .clickable(interactionSource = interaction, indication = null, enabled = style != IxKeyStyle.OFF, role = Role.Button, onClickLabel = description ?: label, onClick = onClick)
            .then(if (label == null && description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .padding(horizontal = if (label == null) 0.dp else 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) IxIcon(icon, fg, 18.dp)
        if (label != null) {
            Text(
                label,
                style = if (style == IxKeyStyle.PRIMARY) Ix.key.copy(fontWeight = FontWeight(700), fontSize = 15.5.sp) else Ix.key,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Filter chip with an optional count, filled when [selected]. */
@Composable
internal fun IxChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, count: Int? = null) {
    val c = LocalIndexColors.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    KeyDownHaptic(pressed)
    // Held, an unselected chip inverts as a key does; a selected one is already filled and stays so.
    val fill = when {
        selected -> c.active
        pressed -> c.ink
        else -> Color.Transparent
    }
    val fg = when {
        selected -> c.onActive
        pressed -> c.bg
        else -> c.ink
    }
    Row(
        modifier = modifier
            .height(38.dp)
            .background(fill)
            .border(IxStroke.key, if (selected) c.active else if (pressed) c.ink else c.line)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = Ix.key, color = fg, maxLines = 1)
        if (count != null) Text(count.toString(), style = Ix.label, color = fg.copy(alpha = 0.7f))
    }
}

internal enum class IxGlyph {
    CAMERA, IMAGE, FILE, SEARCH, INDEX, BACK, FORWARD, DOWN, UP, CLOSE, PLUS, CHECK, BELL, SHARE, EDIT, PIN, CALENDAR,
    CLOCK, MORE, LINK, LIST, STOP, COPY, NOTE, POT, TRASH, SETTINGS
}

/** Line icons on a 24-unit grid with square caps, to match the rules and square keys. */
@Composable
internal fun IxIcon(glyph: IxGlyph, color: Color, size: Dp = 20.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val u = this.size.width / 24f
        val stroke = Stroke(width = 1.9f * u, cap = StrokeCap.Square, join = StrokeJoin.Miter)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), strokeWidth = 1.9f * u, cap = StrokeCap.Square)
        fun rect(x: Float, y: Float, w: Float, h: Float) =
            drawRect(color, Offset(x * u, y * u), Size(w * u, h * u), style = stroke)
        fun circle(x: Float, y: Float, r: Float, filled: Boolean = false) =
            if (filled) drawCircle(color, r * u, Offset(x * u, y * u)) else drawCircle(color, r * u, Offset(x * u, y * u), style = stroke)
        fun poly(vararg p: Float, close: Boolean = false) {
            val path = Path()
            path.moveTo(p[0] * u, p[1] * u)
            var i = 2
            while (i < p.size) {
                path.lineTo(p[i] * u, p[i + 1] * u)
                i += 2
            }
            if (close) path.close()
            drawPath(path, color, style = stroke)
        }
        when (glyph) {
            IxGlyph.CAMERA -> { poly(3f, 8f, 7.5f, 8f, 9f, 6f, 15f, 6f, 16.5f, 8f, 21f, 8f, 21f, 19f, 3f, 19f, close = true); circle(12f, 13.5f, 3.4f) }
            IxGlyph.IMAGE -> { rect(3.5f, 5f, 17f, 14f); poly(4f, 16.5f, 9f, 11.5f, 13f, 15.5f, 15.5f, 13f, 20f, 17.5f); circle(15.5f, 9.3f, 1.1f, filled = true) }
            IxGlyph.FILE -> { poly(7f, 3.5f, 14f, 3.5f, 18f, 7.5f, 18f, 20.5f, 7f, 20.5f, close = true); poly(14f, 3.5f, 14f, 7.5f, 18f, 7.5f) }
            IxGlyph.SEARCH -> { circle(11f, 11f, 6.3f); line(16f, 16f, 20.5f, 20.5f) }
            IxGlyph.INDEX -> { line(10f, 7f, 20f, 7f); line(10f, 12f, 20f, 12f); line(10f, 17f, 20f, 17f); line(4f, 7f, 6f, 7f); line(4f, 12f, 6f, 12f); line(4f, 17f, 6f, 17f) }
            IxGlyph.BACK -> poly(15f, 5f, 8f, 12f, 15f, 19f)
            IxGlyph.FORWARD -> poly(9f, 5f, 16f, 12f, 9f, 19f)
            IxGlyph.DOWN -> poly(5f, 9f, 12f, 16f, 19f, 9f)
            IxGlyph.UP -> { line(12f, 19f, 12f, 6f); poly(6f, 11.5f, 12f, 5.5f, 18f, 11.5f) }
            IxGlyph.CLOSE -> { line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f) }
            IxGlyph.PLUS -> { line(12f, 5f, 12f, 19f); line(5f, 12f, 19f, 12f) }
            IxGlyph.CHECK -> poly(5f, 12.5f, 9.5f, 17f, 19f, 7.5f)
            IxGlyph.BELL -> { poly(6f, 17f, 6f, 11f, 8f, 6.5f, 12f, 5f, 16f, 6.5f, 18f, 11f, 18f, 17f); line(4.5f, 17.5f, 19.5f, 17.5f); line(10.5f, 20.5f, 13.5f, 20.5f) }
            IxGlyph.SHARE -> { line(12f, 15f, 12f, 4.5f); poly(8f, 8f, 12f, 4f, 16f, 8f); poly(5f, 13f, 5f, 19.5f, 19f, 19.5f, 19f, 13f) }
            IxGlyph.EDIT -> { poly(4f, 20f, 8f, 20f, 19f, 9f, 15f, 5f, 4f, 16f, close = true); line(13.5f, 6.5f, 17.5f, 10.5f) }
            IxGlyph.PIN -> { poly(12f, 21f, 6f, 12.5f, 6f, 8f, 9f, 4.5f, 15f, 4.5f, 18f, 8f, 18f, 12.5f, close = true); circle(12f, 9.8f, 2.1f) }
            IxGlyph.CALENDAR -> { rect(4f, 5.5f, 16f, 14f); line(4f, 10f, 20f, 10f); line(8f, 3.5f, 8f, 7f); line(16f, 3.5f, 16f, 7f) }
            IxGlyph.CLOCK -> { circle(12f, 12f, 8f); poly(12f, 7.5f, 12f, 12f, 15f, 14f) }
            IxGlyph.MORE -> { circle(12f, 5.5f, 1.3f, filled = true); circle(12f, 12f, 1.3f, filled = true); circle(12f, 18.5f, 1.3f, filled = true) }
            IxGlyph.LINK -> {
                drawRoundRect(color, Offset(3f * u, 9f * u), Size(11f * u, 6f * u), CornerRadius(3f * u), style = stroke)
                drawRoundRect(color, Offset(10f * u, 9f * u), Size(11f * u, 6f * u), CornerRadius(3f * u), style = stroke)
            }
            IxGlyph.LIST -> {
                poly(4f, 7f, 5.5f, 8.5f, 8f, 6f); poly(4f, 13f, 5.5f, 14.5f, 8f, 12f); poly(4f, 19f, 5.5f, 20.5f, 8f, 18f)
                line(11f, 7f, 20f, 7f); line(11f, 13f, 20f, 13f); line(11f, 19f, 20f, 19f)
            }
            IxGlyph.STOP -> drawRect(color, Offset(7f * u, 7f * u), Size(10f * u, 10f * u))
            IxGlyph.COPY -> { rect(8f, 8f, 12f, 12f); poly(16f, 8f, 16f, 4f, 4f, 4f, 4f, 16f, 8f, 16f) }
            IxGlyph.NOTE -> { rect(6f, 4f, 12f, 16f); line(9f, 9f, 15f, 9f); line(9f, 12.5f, 15f, 12.5f); line(9f, 16f, 12.5f, 16f) }
            IxGlyph.POT -> { poly(5f, 10f, 5f, 19f, 19f, 19f, 19f, 10f); line(3f, 10f, 21f, 10f); line(10f, 6.5f, 14f, 6.5f) }
            IxGlyph.TRASH -> { line(5f, 7f, 19f, 7f); poly(7f, 7f, 8f, 20f, 16f, 20f, 17f, 7f); line(10f, 4f, 14f, 4f) }
            IxGlyph.SETTINGS -> { line(4f, 7f, 13f, 7f); line(18f, 7f, 20f, 7f); circle(15.5f, 7f, 2f); line(4f, 17f, 6f, 17f); line(11f, 17f, 20f, 17f); circle(8.5f, 17f, 2f) }
        }
    }
}

/** Dotted leader between a name and its number, as in a printed index. */
internal fun DrawScope.dottedLeader(color: Color) {
    val y = size.height - 5.dp.toPx()
    drawLine(
        color = color,
        start = Offset(0f, y),
        end = Offset(size.width, y),
        strokeWidth = 2.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 4.dp.toPx()))
    )
}

/**
 * Line weights. Content carries the weight: rules and the tiles that hold a date, a total or a photo are 1,5 dp.
 * A key is a control, so its frame is a hairline lighter and never competes with what it sits beside.
 */
internal object IxStroke {
    val tile = 1.5.dp
    val key = 1.dp
}

/** A key going down is felt the moment it inverts, as a hardware key bottoms out. */
@Composable
private fun KeyDownHaptic(pressed: Boolean, enabled: Boolean = true) {
    val haptics = rememberKistHaptics()
    LaunchedEffect(pressed) { if (pressed && enabled) haptics.keyPress() }
}
