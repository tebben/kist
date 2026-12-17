package io.github.tebben.kist.ui.map

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import io.github.tebben.kist.ui.theme.KistColorTokens
import org.json.JSONArray
import org.json.JSONObject

/**
 * The K.01 map style (ADR 0017): flat graphite (dark) or matte stone (light), no POIs, no icons, roads as
 * hairlines and labels in quiet caps, so the memory keys on top carry the colour.
 *
 * Two bases:
 * - **Built-in**: Natural Earth coastlines and borders bundled in the APK. No network at all.
 * - **Tiles**: OpenFreeMap vector tiles (OpenMapTiles schema). Used when online tiles are on, or offline when
 *   the user saved an area (MapLibre then reads only its offline database).
 */
object KistMapStyle {

    const val TILES_SOURCE = "omt"
    const val TILEJSON_URL = "https://tiles.openfreemap.org/planet"
    const val GLYPHS_URL = "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf"
    const val FONT = "Noto Sans Regular"
    const val ATTRIBUTION = "© OPENFREEMAP · © OPENMAPTILES · © OPENSTREETMAP"
    const val BUILT_IN_ATTRIBUTION = "NATURAL EARTH"

    /** Map colours derived from the app palette. */
    data class Palette(
        val background: String,
        val land: String,
        val water: String,
        val green: String,
        val building: String,
        val minorRoad: String,
        val majorRoad: String,
        val highway: String,
        val rail: String,
        val border: String,
        val label: String,
        val labelMinor: String,
        val halo: String
    )

    fun palette(colors: KistColorTokens): Palette {
        val dark = colors.canvas.luminance() < 0.5f
        return if (dark) {
            Palette(
                background = hex(colors.canvas),
                land = "#111113",
                water = hex(colors.display),
                green = "#141716",
                building = "#1C1C20",
                minorRoad = "#222226",
                majorRoad = "#2D2D32",
                highway = "#3A3A41",
                rail = "#26262B",
                border = "#3A3A41",
                label = hex(colors.muted),
                labelMinor = "#5E5E66",
                halo = hex(colors.canvas)
            )
        } else {
            Palette(
                background = hex(colors.canvas),
                land = hex(colors.canvas),
                water = "#CBC8C1",
                green = "#DDDDD4",
                building = "#D3D0C8",
                minorRoad = hex(colors.card),
                majorRoad = "#FAF9F6",
                highway = "#FFFFFF",
                rail = "#B4B0A6",
                border = "#A9A59B",
                label = hex(colors.muted),
                labelMinor = "#8A877F",
                halo = hex(colors.canvas)
            )
        }
    }

    /**
     * @param useTiles include the OpenFreeMap source: online tiles on, or saved offline areas to show.
     */
    fun json(palette: Palette, useTiles: Boolean): String {
        val style = JSONObject()
            .put("version", 8)
            .put("name", "Kist K.01")
        val sources = JSONObject()
        val layers = JSONArray()
        layers.put(layer("background", "background").put("paint", obj("background-color", if (useTiles) palette.land else palette.water)))

        if (useTiles) {
            style.put("glyphs", GLYPHS_URL)
            sources.put(
                TILES_SOURCE,
                JSONObject().put("type", "vector").put("url", TILEJSON_URL).put("attribution", ATTRIBUTION)
            )
            tileLayers(palette).forEach { layers.put(it) }
        } else {
            sources.put("ne-land", JSONObject().put("type", "geojson").put("data", "asset://map/land.geojson"))
            sources.put("ne-borders", JSONObject().put("type", "geojson").put("data", "asset://map/borders.geojson"))
            layers.put(
                layer("ne-land", "fill").put("source", "ne-land").put("paint", obj("fill-color", palette.land))
            )
            layers.put(
                layer("ne-coast", "line").put("source", "ne-land").put(
                    "paint",
                    obj("line-color", palette.border, "line-width", 0.8)
                )
            )
            layers.put(
                layer("ne-borders", "line").put("source", "ne-borders").put(
                    "paint",
                    obj("line-color", palette.border, "line-width", 0.8, "line-dasharray", arr(3, 2))
                )
            )
        }
        style.put("sources", sources)
        style.put("layers", layers)
        return style.toString()
    }

    /** A style with only the tiles source and one label layer, for MapLibre's offline download of an area. */
    fun offlineDownloadJson(palette: Palette): String = json(palette, useTiles = true)

    private fun tileLayers(p: Palette): List<JSONObject> {
        val polygon = arr("match", arr("geometry-type"), arr("Polygon", "MultiPolygon"), true, false)
        val line = arr("match", arr("geometry-type"), arr("LineString", "MultiLineString"), true, false)
        val name = arr("coalesce", arr("get", "name:latin"), arr("get", "name"))
        fun width(vararg stops: Number): JSONArray {
            val a = arr("interpolate", arr("exponential", 1.5), arr("zoom"))
            stops.forEach { a.put(it) }
            return a
        }
        fun classIn(vararg classes: String) = arr("match", arr("get", "class"), arr(*classes), true, false)

        return listOf(
            omt("landcover-green", "fill", "landcover")
                .put("filter", arr("all", polygon, classIn("wood", "grass", "farmland", "wetland")))
                .put("paint", obj("fill-color", p.green, "fill-opacity", 0.7)),
            omt("park", "fill", "park").put("filter", polygon).put("paint", obj("fill-color", p.green)),
            omt("water", "fill", "water")
                .put("filter", arr("all", polygon, arr("!=", arr("get", "brunnel"), "tunnel")))
                .put("paint", obj("fill-color", p.water)),
            omt("waterway", "line", "waterway").put("minzoom", 8).put("filter", line)
                .put("paint", obj("line-color", p.water, "line-width", width(8, 0.5, 14, 2, 18, 8))),
            omt("building", "fill", "building").put("minzoom", 13)
                .put("paint", obj("fill-color", p.building)),
            omt("rail", "line", "transportation").put("minzoom", 11)
                .put("filter", arr("all", line, classIn("rail", "transit")))
                .put("paint", obj("line-color", p.rail, "line-width", width(11, 0.6, 18, 2), "line-dasharray", arr(2, 2))),
            omt("road-path", "line", "transportation").put("minzoom", 14)
                .put("filter", arr("all", line, classIn("path", "track")))
                .put("paint", obj("line-color", p.minorRoad, "line-width", width(14, 0.5, 18, 2), "line-dasharray", arr(2, 1))),
            omt("road-minor", "line", "transportation").put("minzoom", 11)
                .put("filter", arr("all", line, classIn("minor", "service")))
                .put("paint", obj("line-color", p.minorRoad, "line-width", width(11, 0.4, 14, 1.4, 18, 10))),
            omt("road-major", "line", "transportation").put("minzoom", 7)
                .put("filter", arr("all", line, classIn("primary", "secondary", "tertiary")))
                .put("paint", obj("line-color", p.majorRoad, "line-width", width(7, 0.5, 12, 1.4, 18, 14))),
            omt("road-highway", "line", "transportation").put("minzoom", 5)
                .put("filter", arr("all", line, classIn("motorway", "trunk")))
                .put("paint", obj("line-color", p.highway, "line-width", width(5, 0.5, 12, 1.8, 18, 18))),
            omt("boundary-country", "line", "boundary")
                .put("filter", arr("all", arr("==", arr("get", "admin_level"), 2), arr("!=", arr("get", "maritime"), 1)))
                .put("paint", obj("line-color", p.border, "line-width", 0.9, "line-dasharray", arr(3, 2))),
            omt("boundary-region", "line", "boundary").put("minzoom", 6)
                .put("filter", arr("all", arr("==", arr("get", "admin_level"), 4), arr("!=", arr("get", "maritime"), 1)))
                .put("paint", obj("line-color", p.border, "line-width", 0.5, "line-dasharray", arr(1, 2))),
            label("label-water", "water_name", p.labelMinor, p, size = 11.0, uppercase = false)
                .put("filter", arr("match", arr("geometry-type"), arr("Point", "MultiPoint"), true, false))
                .put("layout", labelLayout(name, 11.0, uppercase = false)),
            label("label-street", "transportation_name", p.labelMinor, p, size = 11.0, uppercase = false)
                .put("minzoom", 14)
                .put("layout", labelLayout(name, 11.0, uppercase = false).put("symbol-placement", "line")),
            label("label-neighbourhood", "place", p.labelMinor, p, size = 11.0, uppercase = true)
                .put("minzoom", 12)
                .put("filter", classIn("suburb", "quarter", "neighbourhood")),
            label("label-village", "place", p.label, p, size = 11.0, uppercase = true)
                .put("minzoom", 10)
                .put("filter", classIn("village", "hamlet")),
            label("label-town", "place", p.label, p, size = 12.0, uppercase = true)
                .put("minzoom", 7)
                .put("filter", classIn("town")),
            label("label-city", "place", p.label, p, size = 13.0, uppercase = true)
                .put("minzoom", 4)
                .put("filter", classIn("city")),
            label("label-country", "place", p.label, p, size = 12.0, uppercase = true)
                .put("maxzoom", 7)
                .put("filter", classIn("country"))
        )
    }

    private fun label(id: String, sourceLayer: String, color: String, p: Palette, size: Double, uppercase: Boolean): JSONObject {
        val name = arr("coalesce", arr("get", "name:latin"), arr("get", "name"))
        return omt(id, "symbol", sourceLayer)
            .put("layout", labelLayout(name, size, uppercase))
            .put("paint", obj("text-color", color, "text-halo-color", p.halo, "text-halo-width", 1.2))
    }

    private fun labelLayout(field: JSONArray, size: Double, uppercase: Boolean): JSONObject =
        obj(
            "text-field", field,
            "text-font", arr(FONT),
            "text-size", size,
            "text-letter-spacing", 0.12,
            "text-max-width", 8,
            "text-transform", if (uppercase) "uppercase" else "none"
        )

    private fun omt(id: String, type: String, sourceLayer: String): JSONObject =
        layer(id, type).put("source", TILES_SOURCE).put("source-layer", sourceLayer)

    private fun layer(id: String, type: String): JSONObject = JSONObject().put("id", id).put("type", type)

    private fun obj(vararg pairs: Any): JSONObject {
        val o = JSONObject()
        var i = 0
        while (i < pairs.size) {
            o.put(pairs[i] as String, pairs[i + 1])
            i += 2
        }
        return o
    }

    private fun arr(vararg items: Any): JSONArray {
        val a = JSONArray()
        items.forEach { a.put(it) }
        return a
    }

    fun hex(color: Color): String = String.format("#%06X", color.toArgb() and 0xFFFFFF)
}
