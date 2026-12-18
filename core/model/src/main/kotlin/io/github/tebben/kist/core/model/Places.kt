package io.github.tebben.kist.core.model

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/** Where a memory's coordinates came from, stored in `memory_locations.source`. */
enum class LocationSource {
    /** GPS tags inside the attached image file. */
    EXIF,

    /** The phone's own location at the moment of an in-app capture (opt-in). */
    DEVICE;

    companion object {
        fun fromName(name: String?): LocationSource? = entries.firstOrNull { it.name == name }
    }
}

/** Coordinates recorded for one memory (`memory_locations`), written once at capture like raw data. */
data class MemoryLocation(
    val latitude: Double,
    val longitude: Double,
    /** Horizontal accuracy in metres for device fixes; `null` for EXIF, which does not record it. */
    val accuracyMeters: Double? = null,
    val source: LocationSource = LocationSource.EXIF
)

/**
 * Rebuildable place labels for one memory (`memory_places`).
 *
 * Inside a [KnownPlace] the memory shows that name ([knownPlaceName]) and is never geocoded; its place stays
 * out of the embedding and search text so a Home zone with hundreds of notes cannot dominate results.
 */
data class MemoryPlace(
    /** City-level name from the bundled GeoNames index, e.g. `Gent, BE`. Never leaves the phone. */
    val offlineLabel: String? = null,
    /** Street-level name from the opt-in Android Geocoder, e.g. `Korenmarkt, Gent, BE`. */
    val geocoderLabel: String? = null,
    val knownPlaceId: Long? = null,
    val knownPlaceName: String? = null
)

/** A user-named zone (Home, Work, ...) with a radius ("buffer") in metres (`known_places`). */
data class KnownPlace(
    val id: Long,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Int
) {
    fun contains(latitude: Double, longitude: Double): Boolean =
        GeoMath.distanceMeters(this.latitude, this.longitude, latitude, longitude) <= radiusMeters

    companion object {
        const val MIN_RADIUS_M = 50
        const val MAX_RADIUS_M = 2_000
        const val DEFAULT_RADIUS_M = 150
        val SUGGESTED_NAMES = listOf("Home", "Work")

        /** The known place covering a point; with overlapping zones the one whose centre is closest wins. */
        fun match(places: List<KnownPlace>, latitude: Double, longitude: Double): KnownPlace? =
            places.filter { it.contains(latitude, longitude) }
                .minByOrNull { GeoMath.distanceMeters(it.latitude, it.longitude, latitude, longitude) }
    }
}

/** Place labels for display, Ask context and the search index, all derived from one [MemoryRecord]. */
object PlaceLabels {

    /** What the user sees: the known place, then street, then city, then the raw EXIF coordinates. */
    fun display(record: MemoryRecord): String? {
        val place = record.place
        return place?.knownPlaceName?.takeIf { it.isNotBlank() }
            ?: place?.geocoderLabel?.takeIf { it.isNotBlank() }
            ?: place?.offlineLabel?.takeIf { it.isNotBlank() }
            ?: record.location?.let { GeoMath.formatCoordinates(it.latitude, it.longitude) }
            ?: record.raw.exifLocation?.takeIf { it.isNotBlank() }
    }

    /**
     * Text that goes into FTS and the embedding: a place name, or `null` inside a known place (Home, Work)
     * and for bare coordinates, which carry no meaning for word or meaning search.
     */
    fun searchable(record: MemoryRecord): String? {
        val place = record.place
        if (place?.knownPlaceId != null) return null
        return place?.geocoderLabel?.takeIf { it.isNotBlank() }
            ?: place?.offlineLabel?.takeIf { it.isNotBlank() }
    }
}

/** Distances and the European coordinate format used across Kist. Pure math, no Android. */
object GeoMath {
    private const val EARTH_RADIUS_M = 6_371_008.8

    /** Great-circle distance in metres (haversine). */
    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    fun isValid(latitude: Double, longitude: Double): Boolean =
        latitude in -90.0..90.0 && longitude in -180.0..180.0 && !(latitude == 0.0 && longitude == 0.0) &&
            !latitude.isNaN() && !longitude.isNaN()

    /** `3,7174° E, 51,0543° N`: longitude first (`lon, lat`), four decimals (~11 m), decimal comma. */
    fun formatCoordinates(latitude: Double, longitude: Double): String {
        val lonHem = if (longitude >= 0) "E" else "W"
        val latHem = if (latitude >= 0) "N" else "S"
        return "${fourDecimals(abs(longitude))}° $lonHem, ${fourDecimals(abs(latitude))}° $latHem"
    }

    private val LON_LAT_LABEL = Regex("""^\s*(\d+(?:[.,]\d+)?)°\s*([EW])\s*,\s*(\d+(?:[.,]\d+)?)°\s*([NS])\s*$""")
    private val LEGACY_LAT_LON_LABEL = Regex("""^\s*(\d+(?:[.,]\d+)?)°\s*([NS])\s*,\s*(\d+(?:[.,]\d+)?)°\s*([EW])\s*$""")

    /** Parses [formatCoordinates] (`lon, lat`) as well as legacy `lat, lon` strings back to `(latitude, longitude)`. */
    fun parseCoordinates(label: String?): Pair<Double, Double>? {
        val raw = label ?: return null
        val (latText, latHem, lonText, lonHem) = LON_LAT_LABEL.matchEntire(raw)?.destructured?.let { (lo, loH, la, laH) ->
            listOf(la, laH, lo, loH)
        } ?: LEGACY_LAT_LON_LABEL.matchEntire(raw)?.destructured?.let { (la, laH, lo, loH) ->
            listOf(la, laH, lo, loH)
        } ?: return null
        val lat = latText.replace(',', '.').toDoubleOrNull() ?: return null
        val lon = lonText.replace(',', '.').toDoubleOrNull() ?: return null
        val signedLat = if (latHem == "S") -lat else lat
        val signedLon = if (lonHem == "W") -lon else lon
        return if (isValid(signedLat, signedLon)) signedLat to signedLon else null
    }

    /** `150 M` / `1,2 KM` for radii and accuracies. */
    fun formatDistance(meters: Double): String = if (meters < 1_000) {
        "${round(meters).toLong()} M"
    } else {
        val tenths = round(meters / 100.0).toLong()
        "${tenths / 10},${tenths % 10} KM"
    }

    private fun fourDecimals(value: Double): String {
        val scaled = round(value * 10_000.0).toLong()
        return "${scaled / 10_000},${(scaled % 10_000).toString().padStart(4, '0')}"
    }

    /** Grid cell key of roughly [cellMeters] used to cluster capture locations. */
    internal fun cellKey(latitude: Double, longitude: Double, cellMeters: Double): Pair<Long, Long> {
        val latStep = cellMeters / 111_320.0
        val lonStep = cellMeters / (111_320.0 * cos(Math.toRadians(latitude)).coerceAtLeast(0.01))
        return floor(latitude / latStep).toLong() to floor(longitude / lonStep).toLong()
    }
}

/** A spot where many memories were captured, offered as a Home (or other known place) suggestion. */
data class PlaceSuggestion(val latitude: Double, val longitude: Double, val memoryCount: Int)

/**
 * Finds the densest cluster of capture locations that no known place covers yet. Pure and deterministic, so
 * Local Engine can offer "most memories are here: save as Home?" without the user standing at home.
 */
object PlaceSuggester {
    const val CELL_METERS = 150.0
    const val MIN_MEMORIES = 5

    fun suggest(points: List<Pair<Double, Double>>, known: List<KnownPlace>): PlaceSuggestion? {
        val free = points.filter { (lat, lon) -> known.none { it.contains(lat, lon) } }
        if (free.size < MIN_MEMORIES) return null
        val cells = free.groupBy { (lat, lon) -> GeoMath.cellKey(lat, lon, CELL_METERS) }
        // A cluster is a cell plus its 8 neighbours, so a home on a cell border is not split in two.
        val best = cells.keys.maxWithOrNull(
            compareBy<Pair<Long, Long>> { key -> neighbourhood(key, cells).size }
                .thenBy { -it.first }.thenBy { -it.second }
        ) ?: return null
        val members = neighbourhood(best, cells)
        if (members.size < MIN_MEMORIES) return null
        return PlaceSuggestion(
            latitude = members.map { it.first }.average(),
            longitude = members.map { it.second }.average(),
            memoryCount = members.size
        )
    }

    private fun neighbourhood(
        key: Pair<Long, Long>,
        cells: Map<Pair<Long, Long>, List<Pair<Double, Double>>>
    ): List<Pair<Double, Double>> = (-1L..1L).flatMap { dy ->
        (-1L..1L).flatMap { dx -> cells[(key.first + dy) to (key.second + dx)].orEmpty() }
    }
}

/** Builds compact place labels from geocoder address parts. */
object PlaceLabelFormat {
    /** `Korenmarkt, Binnenstad, Gent, BE`: blank and repeated parts are dropped; `null` when nothing is left. */
    fun street(thoroughfare: String?, subLocality: String?, locality: String?, countryCode: String?): String? {
        val parts = listOf(thoroughfare, subLocality, locality)
            .mapNotNull { it?.trim()?.takeIf { part -> part.isNotEmpty() && !part.all(Char::isDigit) } }
            .distinctBy { it.lowercase() }
        if (parts.isEmpty()) return null
        val country = countryCode?.trim()?.uppercase()?.takeIf { it.length == 2 }
        return (parts + listOfNotNull(country)).joinToString(", ")
    }
}
