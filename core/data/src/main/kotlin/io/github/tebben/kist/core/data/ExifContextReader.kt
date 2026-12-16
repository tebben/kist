package io.github.tebben.kist.core.data

import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/** Extracted photo capture metadata formatted in ISO 8601 and metric coordinates. */
data class ExifContext(
    val capturedDate: String?,
    val capturedTime: String?,
    val locationLabel: String?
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

            val latLong = exif.latLong
            val location = latLong?.let { coords ->
                formatCoordinates(coords[0], coords[1])
            }

            ExifContext(
                capturedDate = parsedDateTime?.format(isoDateFormatter),
                capturedTime = parsedDateTime?.format(timeFormatter),
                locationLabel = location
            )
        }.getOrDefault(ExifContext(null, null, null))
    }

    private fun formatCoordinates(lat: Double, lon: Double): String {
        val latHem = if (lat >= 0) "N" else "S"
        val lonHem = if (lon >= 0) "E" else "W"
        return "${formatFourDecimalsComma(abs(lat))}° $latHem, ${formatFourDecimalsComma(abs(lon))}° $lonHem"
    }

    private fun formatFourDecimalsComma(value: Double): String {
        val scaled = kotlin.math.round(value * 10_000.0).toLong()
        val whole = scaled / 10_000
        val frac = (scaled % 10_000).toString().padStart(4, '0')
        return "$whole,$frac"
    }
}
