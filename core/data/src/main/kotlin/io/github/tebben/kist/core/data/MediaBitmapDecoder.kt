package io.github.tebben.kist.core.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import io.github.tebben.kist.core.model.ImageViewportMath
import java.io.File
import kotlin.math.roundToInt

/** Decodes vault media for the full-screen viewer at full resolution, upright per its EXIF orientation. */
object MediaBitmapDecoder {

    /** Keeps decoded bitmaps under the common 4096 px GPU texture limit (~64 MB ARGB at most). */
    const val VIEWER_MAX_SIDE_PX = 4096

    /** Blocking; call from `Dispatchers.IO`. Returns `null` when [file] is missing or not an image. */
    fun decodeUpright(file: File, maxSidePx: Int = VIEWER_MAX_SIDE_PX): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = ImageViewportMath.sampleSizeFor(bounds.outWidth, bounds.outHeight, maxSidePx)
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return@runCatching null
        rotateUpright(decoded, readOrientation(file))
    }.getOrNull()

    /**
     * Decodes [file] upright per EXIF and scales cleanly so its longest side is at most [maxSidePx].
     * Uses `inSampleSize` at `2x` target to avoid power-of-two undersampling before exact scaling.
     */
    fun decodeScaledUpright(file: File, maxSidePx: Int): Bitmap? = runCatching {
        if (maxSidePx <= 0 || !file.isFile) return@runCatching null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        val sampleTarget = (maxSidePx.toLong() * 2L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val opts = BitmapFactory.Options().apply {
            inSampleSize = ImageViewportMath.sampleSizeFor(bounds.outWidth, bounds.outHeight, sampleTarget)
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return@runCatching null
        val upright = rotateUpright(decoded, readOrientation(file))
        val longest = maxOf(upright.width, upright.height)
        if (longest <= maxSidePx) return@runCatching upright
        val scale = maxSidePx.toDouble() / longest.toDouble()
        val targetW = (upright.width * scale).roundToInt().coerceIn(1, maxSidePx)
        val targetH = (upright.height * scale).roundToInt().coerceIn(1, maxSidePx)
        val scaled = Bitmap.createScaledBitmap(upright, targetW, targetH, true)
        if (scaled !== upright) upright.recycle()
        scaled
    }.getOrNull()

    /** Whether [file] is a picture this phone can open; reads only its header. */
    fun canDecode(file: File): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        return bounds.outWidth > 0 && bounds.outHeight > 0
    }

    private fun readOrientation(file: File): Int = runCatching {
        ExifInterface(file.absolutePath)
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun rotateUpright(source: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return source
        }
        val rotated = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        if (rotated !== source) source.recycle()
        return rotated
    }
}
