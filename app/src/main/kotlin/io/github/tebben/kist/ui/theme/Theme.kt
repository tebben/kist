package io.github.tebben.kist.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * The colours the map is drawn with (style layers, pins, known-place zones), light and dark. The interface
 * itself draws with the Index palette in `ui/index/IndexTheme.kt`.
 */
@Immutable
data class MapColors(
    val canvas: Color,
    val card: Color,
    val ink: Color,
    val muted: Color,
    val border: Color,
    val signal: Color,
    val ledGreen: Color,
    /** The selected pin. */
    val find: Color = Color(0xFFFFC21A),
    val onKey: Color = Color(0xFF0C0C0D),
    /** Water and the label plates of pins: near-black in both themes. */
    val display: Color = Color(0xFF050506),
    val displayInk: Color = Color(0xFFEDEBE6)
)

internal val LightMapColors = MapColors(
    canvas = Color(0xFFE6E4DF),
    card = Color(0xFFF4F3F0),
    ink = Color(0xFF111112),
    muted = Color(0xFF5C5A55),
    border = Color(0xFFC2BEB4),
    signal = Color(0xFFFF5B1F),
    ledGreen = Color(0xFF248A4D)
)

internal val DarkMapColors = MapColors(
    canvas = Color(0xFF0C0C0D),
    card = Color(0xFF161618),
    ink = Color(0xFFD2D1CB),
    muted = Color(0xFF94959C),
    border = Color(0xFF2C2C31),
    signal = Color(0xFFFF5B1F),
    ledGreen = Color(0xFF36D07A)
)

val LocalMapColors = staticCompositionLocalOf { LightMapColors }

/** User-selectable finish override in Settings: follow Android or force Light/Dark. */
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

/**
 * The app's root theme: the map colours for the theme in use, and a Material colour scheme so the few Material
 * parts under the interface (text selection handles, the system's own surfaces) match the page.
 */
@Composable
fun KistTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val map = if (darkTheme) DarkMapColors else LightMapColors
    val page = if (darkTheme) Color(0xFF161614) else Color(0xFFF7F7F4)
    val ink = if (darkTheme) Color(0xFFE4E3DD) else Color(0xFF0D0D0C)
    val scheme = if (darkTheme) {
        darkColorScheme(primary = map.signal, onPrimary = map.onKey, background = page, onBackground = ink, surface = page, onSurface = ink)
    } else {
        lightColorScheme(primary = map.signal, onPrimary = map.onKey, background = page, onBackground = ink, surface = page, onSurface = ink)
    }
    CompositionLocalProvider(LocalMapColors provides map) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
