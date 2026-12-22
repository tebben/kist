package io.github.tebben.kist.ui.index

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.util.Locale

/** MOCKUP ONLY: which colour scheme the render uses. */
internal enum class MockScheme { CURRENT, COLOURS, POSTER, BLOCKS, INK, SPACES, SPINES, TYPE, MIX_A, MIX_B, MIX_C }

internal object Mock { var scheme = MockScheme.CURRENT
    var finish = false
    var pdfPage: androidx.compose.ui.graphics.ImageBitmap? = null
    val mix get() = scheme == MockScheme.MIX_A || scheme == MockScheme.MIX_B || scheme == MockScheme.MIX_C
    val spines get() = mix || scheme == MockScheme.SPINES
}

/** The solid surfaces of the poster scheme; a scheme without them has `null`. */
@Immutable
internal data class IndexBlocks(val red: Color, val ochre: Color, val blue: Color, val cream: Color, val black: Color) {
    fun on(block: Color): Color = if (contrast(block, cream) >= contrast(block, black)) cream else black

    private fun contrast(a: Color, b: Color): Float {
        val x = a.luminance() + 0.05f
        val y = b.luminance() + 0.05f
        return if (x > y) x / y else y / x
    }

    /** A Space's own colour, brought down to the strength of the poster inks. */
    fun space(colorHex: Long): Color {
        val hsl = FloatArray(3)
        android.graphics.Color.colorToHSV(Color(colorHex).toArgb(), hsl)
        val yellow = hsl[0] in 32f..66f
        val grey = hsl[1] < 0.15f
        val s = if (grey) 0.16f else hsl[1].coerceIn(0.44f, 0.62f) + if (yellow) 0.1f else 0f
        val v = if (grey) 0.34f else if (yellow) 0.74f else if (hsl[0] in 66f..200f) 0.42f else 0.52f
        return Color(android.graphics.Color.HSVToColor(floatArrayOf(if (grey) 36f else hsl[0], s, v)))
    }
}

internal val BauhausDark = IndexColors(
    bg = Color(0xFF1A1612), ink = Color(0xFFEBE0CB), ink2 = Color(0xFFC8BCA6), ink3 = Color(0xFF9A8E7B),
    hair = Color(0xFF3A3129), sunk = Color(0xFF272019),
    accent = Color(0xFFB2452E), onAccent = Color(0xFFF5EBD8), accentInk = Color(0xFFE27C5F),
    line = Color(0xFF8A7D69), rule = Color(0xFF8A7D69), ruleThick = 3.dp,
    strip = Color(0xFF2E261E), onStrip = Color(0xFFEBE0CB),
    active = Color(0xFFC08E38), onActive = Color(0xFF1A1612), isDark = true
)

internal val BauhausLight = IndexColors(
    bg = Color(0xFFEFE6D3), ink = Color(0xFF1D1814), ink2 = Color(0xFF473E34), ink3 = Color(0xFF6A5F50),
    hair = Color(0xFFD2C5AD), sunk = Color(0xFFE3D7C0),
    accent = Color(0xFFA83E29), onAccent = Color(0xFFF5EBD8), accentInk = Color(0xFF97341F),
    line = Color(0xFF1D1814), rule = Color(0xFF1D1814), ruleThick = 4.dp,
    strip = Color(0xFF1D1814), onStrip = Color(0xFFF5EBD8),
    active = Color(0xFFCB9B3E), onActive = Color(0xFF1D1814), isDark = false
)

private val BlocksDark = IndexBlocks(red = Color(0xFFA8412B), ochre = Color(0xFFBC8B37), blue = Color(0xFF365672), cream = Color(0xFFF3E8D3), black = Color(0xFF1A1612))
private val BlocksLight = IndexBlocks(red = Color(0xFFA83E29), ochre = Color(0xFFCB9B3E), blue = Color(0xFF34566F), cream = Color(0xFFF5EBD8), black = Color(0xFF1D1814))

private val NowDark = IndexBlocks(red = Color(0xFFFF6A33), ochre = Color(0xFFC4933A), blue = Color(0xFF355777), cream = Color(0xFFECEAE3), black = Color(0xFF0D0D0C))
private val NowLight = IndexBlocks(red = Color(0xFFFF5B1F), ochre = Color(0xFFDBA63F), blue = Color(0xFF2F5475), cream = Color(0xFFF7F7F4), black = Color(0xFF0D0D0C))
private val InkDark = NowDark.copy(ochre = Color(0xFFCBC9BF), blue = Color(0xFFCBC9BF))
private val InkLight = NowLight.copy(ochre = Color(0xFF0D0D0C), blue = Color(0xFF0D0D0C))

/** The block colours, also for a look that has no block surfaces of its own. */
internal val IndexColors.tones: IndexBlocks get() = blocks ?: if (isDark) NowDark else NowLight

/** The one uncoloured block: off-white on the dark page, black on the light one. */
internal val IndexColors.paper: Color get() = if (isDark) Color(0xFFA9A79D) else InkLight.blue

/** The band of a page that is not about one Space: grey, so a colour always means a Space. */
internal val IndexColors.plainBand: Color get() = if (isDark) Color(0xFF3B3B38) else Color(0xFF4B4B47)

internal fun mockColors(dark: Boolean): IndexColors = when (Mock.scheme) {
    MockScheme.CURRENT -> if (dark) IndexDark else IndexLight
    MockScheme.COLOURS -> if (dark) BauhausDark else BauhausLight
    MockScheme.BLOCKS -> (if (dark) IndexDark else IndexLight).let { it.copy(blocks = if (dark) NowDark else NowLight) }
    MockScheme.INK -> (if (dark) IndexDark else IndexLight).let { it.copy(blocks = if (dark) InkDark else InkLight) }
    MockScheme.SPACES, MockScheme.SPINES, MockScheme.TYPE, MockScheme.MIX_A, MockScheme.MIX_B, MockScheme.MIX_C -> if (dark) IndexDark else IndexLight
    MockScheme.POSTER -> if (dark) BauhausDark.copy(accent = BlocksDark.red, blocks = BlocksDark) else BauhausLight.copy(blocks = BlocksLight)
}

/** The page's colours for whatever stands on a solid [block]: text, rules and accents all flip to its one ink. */
@Composable
internal fun OnBlock(block: Color, modifier: Modifier = Modifier, hairlines: Boolean = true, content: @Composable () -> Unit) {
    val c = LocalIndexColors.current
    val on = c.tones.on(block)
    val colors = c.copy(
        bg = block, ink = on, ink2 = on.copy(alpha = 0.9f), ink3 = on.copy(alpha = 0.86f), hair = if (hairlines) on.copy(alpha = 0.3f) else Color.Transparent,
        accentInk = on, line = on, rule = on, strip = block, onStrip = on
    )
    Column(modifier.fillMaxWidth().background(block)) { CompositionLocalProvider(LocalIndexColors provides colors) { content() } }
}

/** Text turned a quarter, reading upwards, taking the room it needs that way round. */
internal fun Modifier.quarterTurn() = layout { measurable, _ ->
    val p = measurable.measure(Constraints())
    layout(p.height, p.width) {
        p.placeWithLayer((p.height - p.width) / 2, (p.width - p.height) / 2) { rotationZ = -90f }
    }
}

/** A month as a poster: its letters as large as the block takes, the year up its side, its days along the foot. */
@Composable
internal fun MonthPoster(month: String, year: String, count: Int, days: IntArray?, date: LocalDate) {
    val b = LocalIndexColors.current.tones
    OnBlock(if (Mock.mix) LocalIndexColors.current.paper else if (date.monthValue % 2 == 1) b.blue else b.ochre, Modifier.padding(top = 26.dp, bottom = 4.dp)) {
        val c = LocalIndexColors.current
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 14.dp, top = 6.dp), verticalAlignment = Alignment.Bottom) {
            Box(Modifier.weight(1f).height(132.dp).clipToBounds()) {
                Text(month.uppercase(Locale.ENGLISH), style = Ix.heavy(148f, -0.065f).copy(lineHeight = 150.sp), color = c.ink, maxLines = 1, softWrap = false, modifier = Modifier.wrapContentHeight(Alignment.Top, unbounded = true).offset(y = (-22).dp))
            }
            Text(year, style = Ix.heavy(38f, -0.04f), color = c.ink, softWrap = false, modifier = Modifier.padding(bottom = 10.dp).quarterTurn())
        }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp)) {
            if (days != null) MonthDayStrip(days)
            IxLabel(if (count == 1) "1 entry" else "$count entries", modifier = Modifier.padding(top = 4.dp))
        }
    }
}
