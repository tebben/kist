package io.github.tebben.kist.core.data

import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import io.github.tebben.kist.core.engine.ImageSignals
import java.io.File

/**
 * Reads the cheap, offline [ImageSignals] (upright size, PNG or not, camera EXIF) from a vault image
 * without decoding its pixels. The OCR text is supplied by the caller.
 */
object ImageSignalReader {

    private val cameraTags = listOf(
        ExifInterface.TAG_MAKE,
        ExifInterface.TAG_MODEL,
        ExifInterface.TAG_F_NUMBER,
        ExifInterface.TAG_EXPOSURE_TIME,
        ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
        ExifInterface.TAG_FOCAL_LENGTH
    )

    fun read(file: File, ocrText: String?): ImageSignals {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val exif = runCatching { ExifInterface(file.absolutePath) }.getOrNull()
        val rotated = exif?.rotationDegrees.let { it == 90 || it == 270 }
        val width = bounds.outWidth.coerceAtLeast(0)
        val height = bounds.outHeight.coerceAtLeast(0)
        return ImageSignals(
            widthPx = if (rotated) height else width,
            heightPx = if (rotated) width else height,
            hasCameraExif = exif != null && cameraTags.any { !exif.getAttribute(it).isNullOrBlank() },
            isPng = bounds.outMimeType == "image/png",
            ocrText = ocrText
        )
    }
}
