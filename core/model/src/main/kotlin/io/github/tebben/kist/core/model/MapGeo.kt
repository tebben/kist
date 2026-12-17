package io.github.tebben.kist.core.model

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/** A latitude/longitude box. Longitudes do not wrap: Kist's maps never cross the antimeridian. */
data class GeoBounds(val south: Double, val west: Double, val north: Double, val east: Double) {
    val centerLatitude: Double get() = (south + north) / 2
    val centerLongitude: Double get() = (west + east) / 2

    fun contains(latitude: Double, longitude: Double): Boolean =
        latitude in south..north && longitude in west..east
}

/**
 * Map maths for the Vault map and the known-place picker (ADR 0017). Pure Kotlin, so the shapes the map draws
 * and the size guard on offline downloads are unit tested without a renderer.
 */
object MapGeo {
    private const val METERS_PER_DEGREE_LAT = 110_540.0
    private const val METERS_PER_DEGREE_LON = 111_320.0

    /** Web Mercator stops at this latitude; tile maths clamps to it. */
    private const val MAX_MERCATOR_LAT = 85.05112878

    /** OpenFreeMap's limit for one offline download (tiles per request). */
    const val MAX_OFFLINE_TILES = 3_000

    /** Highest zoom worth saving for offline use: street level, still small. */
    const val MAX_OFFLINE_ZOOM = 15

    /**
     * Ring of `[longitude, latitude]` pairs approximating a circle of [radiusMeters] around a point, closed (the
     * first point repeats at the end) as GeoJSON polygons require.
     */
    fun circle(latitude: Double, longitude: Double, radiusMeters: Double, steps: Int = 72): List<Pair<Double, Double>> {
        val lonScale = METERS_PER_DEGREE_LON * cos(Math.toRadians(latitude)).coerceAtLeast(0.01)
        return (0..steps).map { i ->
            val angle = 2 * PI * (i % steps) / steps
            val lon = longitude + radiusMeters * cos(angle) / lonScale
            val lat = latitude + radiusMeters * sin(angle) / METERS_PER_DEGREE_LAT
            lon to lat
        }
    }

    /** The point due east of a centre at [radiusMeters]: where the radius label sits on a known-place circle. */
    fun eastEdge(latitude: Double, longitude: Double, radiusMeters: Double): Pair<Double, Double> {
        val lonScale = METERS_PER_DEGREE_LON * cos(Math.toRadians(latitude)).coerceAtLeast(0.01)
        return (longitude + radiusMeters / lonScale) to latitude
    }

    /**
     * Box around [points] (`latitude to longitude`), grown so it spans at least [minSpanMeters] each way: one
     * memory, or a few on the same street, still frames a readable neighbourhood instead of zooming to the kerb.
     */
    fun boundsOf(points: List<Pair<Double, Double>>, minSpanMeters: Double = 600.0): GeoBounds? {
        if (points.isEmpty()) return null
        var south = points.minOf { it.first }
        var north = points.maxOf { it.first }
        var west = points.minOf { it.second }
        var east = points.maxOf { it.second }
        val centerLat = (south + north) / 2
        val minLatSpan = minSpanMeters / METERS_PER_DEGREE_LAT
        val minLonSpan = minSpanMeters / (METERS_PER_DEGREE_LON * cos(Math.toRadians(centerLat)).coerceAtLeast(0.01))
        if (north - south < minLatSpan) {
            val mid = (north + south) / 2
            south = mid - minLatSpan / 2
            north = mid + minLatSpan / 2
        }
        if (east - west < minLonSpan) {
            val mid = (east + west) / 2
            west = mid - minLonSpan / 2
            east = mid + minLonSpan / 2
        }
        return GeoBounds(south.coerceAtLeast(-MAX_MERCATOR_LAT), west.coerceAtLeast(-180.0),
            north.coerceAtMost(MAX_MERCATOR_LAT), east.coerceAtMost(180.0))
    }

    /** Slippy-map tile x for a longitude at [zoom]. */
    fun tileX(longitude: Double, zoom: Int): Int {
        val n = 1 shl zoom
        return floor((longitude + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)
    }

    /** Slippy-map tile y for a latitude at [zoom] (Web Mercator). */
    fun tileY(latitude: Double, zoom: Int): Int {
        val n = 1 shl zoom
        val lat = Math.toRadians(latitude.coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT))
        val y = (1.0 - ln(tan(lat) + 1.0 / cos(lat)) / PI) / 2.0 * n
        return floor(y).toInt().coerceIn(0, n - 1)
    }

    /** Latitude of the top edge of tile row [y] at [zoom]; the inverse of [tileY]. */
    fun tileLatitude(y: Int, zoom: Int): Double {
        val n = PI - 2.0 * PI * y / (1 shl zoom)
        return Math.toDegrees(atan(0.5 * (exp(n) - exp(-n))))
    }

    /** Tiles a download of [bounds] needs from [minZoom] through [maxZoom], counting both ends. */
    fun tileCount(bounds: GeoBounds, minZoom: Int, maxZoom: Int): Long {
        var total = 0L
        for (z in minZoom..maxZoom) {
            val xs = tileX(bounds.east, z) - tileX(bounds.west, z) + 1
            val ys = tileY(bounds.south, z) - tileY(bounds.north, z) + 1
            total += xs.toLong() * ys.toLong()
        }
        return total
    }

    /**
     * Deepest zoom (at most [MAX_OFFLINE_ZOOM]) whose download of [bounds] from zoom 0 stays within [maxTiles],
     * or `null` when even the shallowest useful zoom is too big (the area is too large to save in one go).
     */
    fun offlineMaxZoom(bounds: GeoBounds, minUsefulZoom: Int = 10, maxTiles: Int = MAX_OFFLINE_TILES): Int? {
        var best: Int? = null
        for (z in minUsefulZoom..MAX_OFFLINE_ZOOM) {
            if (tileCount(bounds, 0, z) <= maxTiles) best = z else break
        }
        return best
    }

    /** Zoom that roughly fits [meters] across [widthPx] at [latitude] (Web Mercator, 512 px tiles). */
    fun zoomForSpan(meters: Double, widthPx: Double, latitude: Double): Double {
        val metersPerPxAtZ0 = 40_075_016.686 * cos(Math.toRadians(latitude)) / 512.0
        val wanted = meters / widthPx
        return max(1.0, min(18.0, ln(metersPerPxAtZ0 / wanted) / ln(2.0)))
    }
}
