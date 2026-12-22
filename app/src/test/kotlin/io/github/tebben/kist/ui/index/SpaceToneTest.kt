package io.github.tebben.kist.ui.index

import androidx.compose.ui.graphics.Color
import io.github.tebben.kist.core.model.SpaceColorPalette
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Space colours as solid areas (ADR 0029): readable under heavy type, and still told apart. */
class SpaceToneTest {
    private val tones = SpaceColorPalette.options.associateWith(::spaceTone)

    @Test
    fun heavyTypeReadsOnEveryTone() = tones.forEach { (hex, tone) ->
        assertTrue("%X".format(hex), contrast(tone, inkOn(tone)) >= 4f)
    }

    @Test
    fun noTwoPaletteColoursBecomeOne() {
        val all = tones.values.toList()
        for (i in all.indices) for (j in 0 until i) assertTrue("$i and $j", distance(all[i], all[j]) > 0.12f)
    }

    @Test
    fun noToneIsTheActionOrange() = tones.values.forEach { assertTrue(distance(it, IndexDark.accent) > 0.3f) }

    private fun distance(a: Color, b: Color) = abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue)
}
