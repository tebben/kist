package io.github.tebben.kist.core.data

import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import io.github.tebben.kist.core.model.GeoMath

/** Extracted photo capture metadata formatted in ISO 8601 and metric coordinates. */
data class ExifContext(
    val capturedDate: String?,
    val capturedTime: String?,
    val locationLabel: String?,
    val latitude: Double? = null,
    val longitude: Double? = null
)

/** Reads local EXIF timestamp and GPS coordinates completely offline. */
object ExifContextReader {
    private val exifTimestampParser = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")
    private val isoDateFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun read(file: File): ExifContext {
        if (!file.exists()) return ExifContext(null, null, null)
        return runCatching {
            val exif = ExifInterface(file.absolutePath)
            val rawDate = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
            val parsedDateTime = rawDate?.let {
                runCatching { LocalDateTime.parse(it, exifTimestampParser) }.getOrNull()
            }

            val latLong = exif.latLong?.takeIf { GeoMath.isValid(it[0], it[1]) }
            val location = latLong?.let { coords -> GeoMath.formatCoordinates(coords[0], coords[1]) }

            ExifContext(
                capturedDate = parsedDateTime?.format(isoDateFormatter),
                capturedTime = parsedDateTime?.format(timeFormatter),
                locationLabel = location,
                latitude = latLong?.get(0),
                longitude = latLong?.get(1)
            )
        }.getOrDefault(ExifContext(null, null, null))
    }
}
