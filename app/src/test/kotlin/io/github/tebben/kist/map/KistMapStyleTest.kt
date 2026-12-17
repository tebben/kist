package io.github.tebben.kist.map

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import io.github.tebben.kist.ui.map.KistMapStyle
import io.github.tebben.kist.ui.theme.AnodizedGraphiteColors
import io.github.tebben.kist.ui.theme.MatteStoneColors
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The K.01 map style (ADR 0017): valid MapLibre JSON, OpenMapTiles layers only when tiles are on. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class KistMapStyleTest {

    /** Source layers of the OpenMapTiles schema that OpenFreeMap serves. */
    private val omtLayers = setOf(
        "water", "waterway", "landcover", "landuse", "mountain_peak", "park", "boundary", "aeroway",
        "transportation", "building", "water_name", "transportation_name", "place", "housenumber", "poi",
        "aerodrome_label"
    )

    private fun style(dark: Boolean, tiles: Boolean): JSONObject {
        val palette = KistMapStyle.palette(if (dark) AnodizedGraphiteColors else MatteStoneColors)
        val json = KistMapStyle.json(palette, useTiles = tiles)
        // Kept for review in a style editor such as Maputnik.
        File("build/outputs/map").mkdirs()
        File("build/outputs/map/kist-${if (dark) "dark" else "light"}-${if (tiles) "tiles" else "builtin"}.json").writeText(json)
        return JSONObject(json)
    }

    @Test
    fun builtInStyleNeedsNoNetwork() {
        val s = style(dark = true, tiles = false)
        assertFalse(s.has("glyphs"))
        val sources = s.getJSONObject("sources")
        sources.keys().forEach { key ->
            val data = sources.getJSONObject(key).optString("data")
            assertTrue("$key loads $data", data.startsWith("asset://"))
        }
    }

    @Test
    fun tilesStyleUsesOpenFreeMapAndKnownLayers() {
        for (dark in listOf(true, false)) {
            val s = style(dark = dark, tiles = true)
            assertEquals(8, s.getInt("version"))
            assertTrue(s.getString("glyphs").startsWith("https://tiles.openfreemap.org/fonts/"))
            val source = s.getJSONObject("sources").getJSONObject(KistMapStyle.TILES_SOURCE)
            assertEquals(KistMapStyle.TILEJSON_URL, source.getString("url"))
            val layers = s.getJSONArray("layers")
            val ids = mutableSetOf<String>()
            for (i in 0 until layers.length()) {
                val layer = layers.getJSONObject(i)
                assertTrue("duplicate ${layer.getString("id")}", ids.add(layer.getString("id")))
                if (layer.optString("source") == KistMapStyle.TILES_SOURCE) {
                    assertTrue(layer.getString("source-layer") in omtLayers)
                }
                if (layer.getString("type") == "symbol") {
                    val fonts = layer.getJSONObject("layout").getJSONArray("text-font")
                    assertEquals(KistMapStyle.FONT, fonts.getString(0))
                }
            }
        }
    }

    @Test
    fun darkAndLightDiffer() {
        val dark = KistMapStyle.palette(AnodizedGraphiteColors)
        val light = KistMapStyle.palette(MatteStoneColors)
        assertTrue(dark.water != light.water)
        assertEquals("#0C0C0D", dark.background)
    }
}
