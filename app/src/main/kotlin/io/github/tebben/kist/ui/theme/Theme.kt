package io.github.tebben.kist.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.R

/** Field Index palette separating Matte Stone (light) and Anodized Graphite (dark). */
@Immutable
data class KistColorTokens(
    val canvas: Color,
    val card: Color,
    val recessed: Color,
    val ink: Color,
    val muted: Color,
    val border: Color,
    val signal: Color,
    val onSignal: Color,
    val ledGreen: Color,
    val stampBg: Color,
    val stampBorder: Color,
    val chipActiveBg: Color,
    val chipActiveInk: Color
)

private val MatteStoneColors = KistColorTokens(
    canvas = Color(0xFFF0EEE9),
    card = Color(0xFFFAF9F6),
    recessed = Color(0xFFE6E3DC),
    ink = Color(0xFF141413),
    muted = Color(0xFF62605A),
    border = Color(0xFFCCC8BE),
    signal = Color(0xFFE84C1E),
    onSignal = Color(0xFFFAF9F6),
    ledGreen = Color(0xFF248A4D),
    stampBg = Color(0x1AE84C1E),
    stampBorder = Color(0x59E84C1E),
    chipActiveBg = Color(0xFF141413),
    chipActiveInk = Color(0xFFFAF9F6)
)

private val AnodizedGraphiteColors = KistColorTokens(
    canvas = Color(0xFF121315),
    card = Color(0xFF1B1D20),
    recessed = Color(0xFF25282D),
    ink = Color(0xFFF2F0EB),
    muted = Color(0xFF9699A0),
    border = Color(0xFF2F333A),
    signal = Color(0xFFFF5A2A),
    onSignal = Color(0xFF121315),
    ledGreen = Color(0xFF42C978),
    stampBg = Color(0x24FF5A2A),
    stampBorder = Color(0x6BFF5A2A),
    chipActiveBg = Color(0xFFF2F0EB),
    chipActiveInk = Color(0xFF121315)
)

val LocalKistColors = staticCompositionLocalOf { MatteStoneColors }

object KistSpacing {
    val cardGap = 10.dp
    val screenPad = 18.dp
    val cardPadH = 14.dp
    val cardPadV = 12.dp
}

/** Bundled Geist Mono variable font (SIL OFL 1.1, see third_party/fonts/geist-mono/OFL.txt). */
private val HeadingWeight = FontWeight(550)

@OptIn(ExperimentalTextApi::class)
private val GeistMono = FontFamily(
    Font(
        resId = R.font.geist_mono,
        weight = HeadingWeight,
        variationSettings = FontVariation.Settings(FontVariation.weight(HeadingWeight.weight))
    )
)

private val FieldIndexTypography = Typography(
    // Page headings: Geist Mono, set lowercase at the call site (TE hardware-label voice).
    headlineSmall = TextStyle(
        fontFamily = GeistMono,
        fontWeight = HeadingWeight,
        fontSize = 19.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.2).sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        letterSpacing = 0.2.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        letterSpacing = 0.25.sp
    )
)

private val FieldIndexShapes = Shapes(
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(10.dp)
)

@Composable
fun KistTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val kistColors = if (darkTheme) AnodizedGraphiteColors else MatteStoneColors
    val m3Scheme = if (darkTheme) {
        darkColorScheme(
            primary = kistColors.signal,
            onPrimary = kistColors.onSignal,
            background = kistColors.canvas,
            onBackground = kistColors.ink,
            surface = kistColors.card,
            onSurface = kistColors.ink,
            surfaceVariant = kistColors.recessed,
            onSurfaceVariant = kistColors.muted,
            outline = kistColors.border
        )
    } else {
        lightColorScheme(
            primary = kistColors.signal,
            onPrimary = kistColors.onSignal,
            background = kistColors.canvas,
            onBackground = kistColors.ink,
            surface = kistColors.card,
            onSurface = kistColors.ink,
            surfaceVariant = kistColors.recessed,
            onSurfaceVariant = kistColors.muted,
            outline = kistColors.border
        )
    }

    CompositionLocalProvider(LocalKistColors provides kistColors) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = FieldIndexTypography,
            shapes = FieldIndexShapes,
            content = content
        )
    }
}
