package io.github.tebben.kist.core.data.models

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream

/**
 * Memory-bounded, EXIF-orientation-corrected JPEG re-encoding for VLM captioning so multi-megapixel
 * camera photos never reach the LiteRT-LM vision encoder at full resolution.
 */
internal object VisionImagePrep {

    private const val MAX_LONG_SIDE = 1_024
    private const val JPEG_QUALITY = 88

    fun encodeJpeg(imagePath: String, maxLongSide: Int = MAX_LONG_SIDE): ByteArray? {
        // Power-of-two subsampling up to 2× the target, then an exact bilinear downscale for quality.
        val bitmap = PaddleOcrImagePrep.loadOrientedBitmap(imagePath, maxLongSide * 2) ?: return null
        return try {
            val scaled = downscale(bitmap, maxLongSide)
            try {
                ByteArrayOutputStream().use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                    out.toByteArray()
                }
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
        } catch (_: OutOfMemoryError) {
            null
        } finally {
            bitmap.recycle()
        }
    }

    private fun downscale(source: Bitmap, maxLongSide: Int): Bitmap {
        val longSide = maxOf(source.width, source.height)
        if (longSide <= maxLongSide) return source
        val scale = maxLongSide.toFloat() / longSide
        val w = (source.width * scale).toInt().coerceAtLeast(1)
        val h = (source.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, w, h, true)
    }
}
