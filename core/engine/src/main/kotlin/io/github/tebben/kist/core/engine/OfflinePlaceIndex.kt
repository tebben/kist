package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.GeoMath
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import kotlin.math.cos

/**
 * Fully offline reverse geocoder: the nearest town from a bundled GeoNames list (places with more than 1 000
 * inhabitants, CC BY 4.0), built by `tools/geo/build_offline_places.py`. Coordinates never leave the phone.
 *
 * Rows are sorted by latitude, so a lookup scans only a narrow latitude band. Names stay UTF-8 bytes in one
 * array and are decoded only for the winner, keeping the index around 4 MB of heap for 172 000 places.
 */
class OfflinePlaceIndex private constructor(
    private val lats: IntArray,
    private val lons: IntArray,
    private val countryIndex: ByteArray,
    private val countries: Array<String>,
    private val nameOffsets: IntArray,
    private val names: ByteArray
) : PlaceNameLookup {
    val size: Int get() = lats.size

    data class Place(val name: String, val countryCode: String, val distanceMeters: Double) {
        /** `Gent, BE`. */
        val label: String get() = "$name, $countryCode"
    }

    /** Nearest place within [maxDistanceMeters], or `null` (open sea, desert, invalid coordinates). */
    fun nearest(latitude: Double, longitude: Double, maxDistanceMeters: Double = DEFAULT_MAX_DISTANCE_M): Place? {
        if (!GeoMath.isValid(latitude, longitude) || lats.isEmpty()) return null
        val band = (maxDistanceMeters / METERS_PER_DEGREE_LAT * SCALE).toInt() + 1
        val target = (latitude * SCALE).toInt()
        var i = lowerBound(target - band)
        val end = lowerBound(target + band + 1)
        // Equirectangular distance is plenty to rank candidates this close; the winner is re-measured exactly.
        val lonScale = cos(Math.toRadians(latitude))
        var best = -1
        var bestScore = Double.MAX_VALUE
        while (i < end) {
            val dLat = (lats[i] - target).toDouble()
            var dLon = lons[i] / SCALE - longitude
            if (dLon > 180) dLon -= 360 else if (dLon < -180) dLon += 360
            val dLonScaled = dLon * SCALE * lonScale
            val score = dLat * dLat + dLonScaled * dLonScaled
            if (score < bestScore) {
                bestScore = score
                best = i
            }
            i++
        }
        if (best < 0) return null
        val distance = GeoMath.distanceMeters(latitude, longitude, lats[best] / SCALE, lons[best] / SCALE)
        if (distance > maxDistanceMeters) return null
        val start = nameOffsets[best]
        val length = nameOffsets[best + 1] - start
        return Place(
            name = String(names, start, length, Charsets.UTF_8),
            countryCode = countries[countryIndex[best].toInt() and 0xFF],
            distanceMeters = distance
        )
    }

    /**
     * Forward lookup for nearby search ([NearbyPlaceSearch]): every town called [name], case and accents ignored.
     * A linear scan that decodes only names of about the right byte length, a few milliseconds per query.
     */
    override fun findByName(name: String): List<NamedPoint> {
        val target = NearbyPlaceSearch.normalize(name)
        if (target.isEmpty()) return emptyList()
        val targetBytes = target.toByteArray(Charsets.UTF_8).size
        val found = mutableListOf<NamedPoint>()
        for (i in 0 until lats.size) {
            val start = nameOffsets[i]
            val length = nameOffsets[i + 1] - start
            if (length < targetBytes - NAME_LENGTH_SLACK || length > targetBytes + NAME_LENGTH_SLACK) continue
            val candidate = String(names, start, length, Charsets.UTF_8)
            if (NearbyPlaceSearch.normalize(candidate) != target) continue
            found += NamedPoint(
                name = candidate,
                countryCode = countries[countryIndex[i].toInt() and 0xFF],
                latitude = lats[i] / SCALE,
                longitude = lons[i] / SCALE
            )
        }
        return found
    }

    private fun lowerBound(value: Int): Int {
        var lo = 0
        var hi = lats.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (lats[mid] < value) lo = mid + 1 else hi = mid
        }
        return lo
    }

    companion object {
        const val DEFAULT_MAX_DISTANCE_M = 25_000.0
        const val ATTRIBUTION = "Place names: GeoNames (geonames.org), CC BY 4.0"
        private const val SCALE = 1e5

        /** Accents take an extra UTF-8 byte each (`Liège` is 7 bytes, `liege` 5). */
        private const val NAME_LENGTH_SLACK = 4
        private const val METERS_PER_DEGREE_LAT = 111_320.0
        private val MAGIC = byteArrayOf('K'.code.toByte(), 'P'.code.toByte(), 'L'.code.toByte(), '1'.code.toByte())

        /** Reads the gzip-compressed `places.kpl` format; closes [input]. */
        fun read(input: InputStream): OfflinePlaceIndex =
            DataInputStream(BufferedInputStream(GZIPInputStream(input), 64 * 1024)).use { data ->
                val magic = ByteArray(4).also { data.readFully(it) }
                if (!magic.contentEquals(MAGIC)) throw IOException("Not a Kist place index")
                val count = data.readInt()
                val countryCount = data.readUnsignedByte()
                val countries = Array(countryCount) {
                    String(ByteArray(2).also { bytes -> data.readFully(bytes) }, Charsets.US_ASCII)
                }
                val lats = IntArray(count)
                val lons = IntArray(count)
                val country = ByteArray(count)
                val offsets = IntArray(count + 1)
                val names = java.io.ByteArrayOutputStream(count * 12)
                val buffer = ByteArray(255)
                for (i in 0 until count) {
                    lats[i] = data.readInt()
                    lons[i] = data.readInt()
                    country[i] = data.readByte()
                    val length = data.readUnsignedByte()
                    data.readFully(buffer, 0, length)
                    offsets[i] = names.size()
                    names.write(buffer, 0, length)
                }
                offsets[count] = names.size()
                OfflinePlaceIndex(lats, lons, country, countries, offsets, names.toByteArray())
            }
    }
}
