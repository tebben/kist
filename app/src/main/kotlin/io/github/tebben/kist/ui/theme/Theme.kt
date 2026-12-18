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
    val chipActiveInk: Color,
    /** Function colours (K.01 concept): one hue per action, used as key fills with [onKey] ink. */
    val find: Color = Color(0xFFFFC21A),
    val ask: Color = Color(0xFF4A8CFF),
    val onKey: Color = Color(0xFF0C0C0D),
    /** Destructive actions only (delete). */
    val danger: Color = Color(0xFFFF4A5C),
    /** The instrument display window: near-black in both themes, like the launcher tile. */
    val display: Color = Color(0xFF050506),
    val displayInk: Color = Color(0xFFEDEBE6),
    val displayDim: Color = Color(0xFF1E1E22),
    val displayMuted: Color = Color(0xFF7C7C84)
)

internal val MatteStoneColors = KistColorTokens(
    canvas = Color(0xFFE6E4DF),
    card = Color(0xFFF4F3F0),
    recessed = Color(0xFFDAD7D0),
    ink = Color(0xFF111112),
    muted = Color(0xFF5C5A55),
    border = Color(0xFFC2BEB4),
    signal = Color(0xFFFF5B1F),
    onSignal = Color(0xFF0C0C0D),
    ledGreen = Color(0xFF248A4D),
    stampBg = Color(0x1AE84C1E),
    stampBorder = Color(0x59E84C1E),
    chipActiveBg = Color(0xFF141413),
    chipActiveInk = Color(0xFFFAF9F6),
    ask = Color(0xFF2F74F0)
)

internal val AnodizedGraphiteColors = KistColorTokens(
    canvas = Color(0xFF0C0C0D),
    card = Color(0xFF161618),
    recessed = Color(0xFF1F1F22),
    // Calm warm titanium ink instead of glaring pure white; pitch-black OLED windows keep bright displayInk.
    ink = Color(0xFFD2D1CB),
    muted = Color(0xFF94959C),
    border = Color(0xFF2C2C31),
    signal = Color(0xFFFF5B1F),
    onSignal = Color(0xFF0C0C0D),
    ledGreen = Color(0xFF36D07A),
    stampBg = Color(0x24FF5B1F),
    stampBorder = Color(0x6BFF5B1F),
    chipActiveBg = Color(0xFFD2D1CB),
    chipActiveInk = Color(0xFF0C0C0D)
)

val LocalKistColors = staticCompositionLocalOf { MatteStoneColors }

/** K.01 grid: 4.dp base unit, tight 12.dp margins, 6.dp gaps between slots. */
object KistSpacing {
    val cardGap = 6.dp
    val screenPad = 12.dp
    val cardPadH = 12.dp
    val cardPadV = 10.dp
}

/** Bundled Geist Mono variable font (SIL OFL 1.1, see third_party/fonts/geist-mono/OFL.txt). */
private val HeadingWeight = FontWeight(550)

@OptIn(ExperimentalTextApi::class)
private fun geist(weight: FontWeight) = Font(
    resId = R.font.geist_mono,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight))
)

/** Geist Mono carries every label, number and heading in the K.01 concept; body copy stays sans. */
val GeistMono = FontFamily(
    geist(FontWeight.Normal),
    geist(FontWeight.Medium),
    geist(HeadingWeight),
    geist(FontWeight.SemiBold),
    geist(FontWeight.Bold)
)

/** Bundled Geist Sans variable font (SIL OFL 1.1, see third_party/fonts/geist-sans/OFL.txt). */
@OptIn(ExperimentalTextApi::class)
private fun geistSans(weight: FontWeight) = Font(
    resId = R.font.geist_sans,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight))
)

/** Geist Sans pairs with Geist Mono for calm, Swiss-proportioned memory body reading. */
val GeistSans = FontFamily(
    geistSans(FontWeight.Normal),
    geistSans(FontWeight.Medium),
    geistSans(FontWeight.SemiBold),
    geistSans(FontWeight.Bold)
)

@OptIn(ExperimentalTextApi::class)
private fun exo(weight: FontWeight) = Font(
    resId = R.font.exo2,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight))
)

/**
 * Bundled Exo 2 variable font (SIL OFL 1.1, see third_party/fonts/exo2/OFL.txt): the thin readout face for
 * slot numbers, totals and page headings. Labels and keys stay Geist Mono.
 */
val Exo2 = FontFamily(exo(FontWeight.Light), exo(FontWeight.Normal), exo(FontWeight.Medium))

/** Fixed-width digits, so slot numbers and totals line up down a list although Exo 2 is proportional. */
private const val TABULAR_FIGURES = "tnum"

private val FieldIndexTypography = Typography(
    // Page headings: Exo 2 Light, set lowercase at the call site (TE hardware-label voice).
    headlineSmall = TextStyle(
        fontFamily = Exo2,
        fontWeight = FontWeight.Light,
        fontFeatureSettings = TABULAR_FIGURES,
        fontSize = 22.sp,
        letterSpacing = (-0.4).sp
    ),
    // Big slot numerals (MEM 005) and display readouts.
    titleLarge = TextStyle(
        fontFamily = Exo2,
        fontWeight = FontWeight.Light,
        fontFeatureSettings = TABULAR_FIGURES,
        fontSize = 20.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.6).sp
    ),
    titleMedium = TextStyle(
        fontFamily = GeistSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.5.sp,
        letterSpacing = (-0.15).sp
    ),
    bodyMedium = TextStyle(
        fontFamily = GeistSans,
        fontWeight = FontWeight.Normal,
        fontSize = 14.5.sp,
        lineHeight = 21.sp,
        letterSpacing = (-0.05).sp
    ),
    // Helper notes under a control: whole sentences, so sans and sentence case (never caps mono).
    bodySmall = TextStyle(
        fontFamily = GeistSans,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.5.sp
    ),
    labelMedium = TextStyle(
        fontFamily = GeistMono,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        letterSpacing = 0.2.sp
    ),
    labelSmall = TextStyle(
        fontFamily = GeistMono,
        fontWeight = FontWeight.Medium,
        fontSize = 10.5.sp,
        letterSpacing = 0.6.sp
    )
)

private val FieldIndexShapes = Shapes(
    small = RoundedCornerShape(3.dp),
    medium = RoundedCornerShape(5.dp),
    large = RoundedCornerShape(10.dp)
)

/** User-selectable finish override in Local Engine (`01 DISPLAY`): follow Android or force Light/Dark. */
enum class ThemeMode(val key: String, val label: String) {
    SYSTEM("system", "SYSTEM"),
    LIGHT("light", "LIGHT"),
    DARK("dark", "DARK");

    companion object {
        fun fromKey(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

@Composable
fun ThemeMode.isDark(): Boolean = when (this) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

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
