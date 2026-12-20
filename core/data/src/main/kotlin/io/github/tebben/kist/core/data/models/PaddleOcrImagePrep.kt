package io.github.tebben.kist.core.data.models

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import androidx.exifinterface.media.ExifInterface
import io.github.tebben.kist.core.engine.OcrQuad
import io.github.tebben.kist.core.engine.RecognitionBatcher
import java.io.File
import kotlin.math.hypot
import kotlin.math.max

/**
 * Android bitmap loading, EXIF orientation normalization, perspective deskew cropping,
 * and PaddleOCR BGR CHW tensor preparation for `det.onnx` and `rec.onnx`.
 */
internal object PaddleOcrImagePrep {

    private const val DET_MEAN_B = 0.485f
    private const val DET_MEAN_G = 0.456f
    private const val DET_MEAN_R = 0.406f
    private const val DET_STD_B = 0.229f
    private const val DET_STD_G = 0.224f
    private const val DET_STD_R = 0.225f

    /** Decodes [imagePath] bounded by [maxLongSide] and applies EXIF orientation rotation/flip. */
    fun loadOrientedBitmap(imagePath: String, maxLongSide: Int = 2048): Bitmap? {
        val file = File(imagePath)
        if (!file.isFile) return null

        val orientation = runCatching {
            ExifInterface(imagePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(imagePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        val longSide = max(bounds.outWidth, bounds.outHeight)
        while ((longSide / sampleSize) > maxLongSide) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(imagePath, decodeOpts) ?: return null
        val matrix = orientationMatrix(orientation) ?: return decoded

        return try {
            val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (rotated !== decoded) {
                decoded.recycle()
            }
            rotated
        } catch (_: OutOfMemoryError) {
            decoded
        }
    }

    /** A copy of [source] turned 180°, for the upside-down retry ([io.github.tebben.kist.core.engine.OcrOrientationPolicy]). */
    fun rotate180(source: Bitmap): Bitmap? = try {
        Bitmap.createBitmap(source, 0, 0, source.width, source.height, Matrix().apply { postRotate(180f) }, true)
    } catch (_: OutOfMemoryError) {
        null
    }

    /** Builds a `[1, 3, detH, detW]` BGR CHW float tensor normalized with ImageNet BGR stats. */
    fun buildDetInputTensor(source: Bitmap, detW: Int, detH: Int): FloatArray {
        val scaled = if (source.width == detW && source.height == detH) {
            source
        } else {
            Bitmap.createScaledBitmap(source, detW, detH, true)
        }
        val planeSize = detW * detH
        val pixels = IntArray(planeSize)
        try {
            scaled.getPixels(pixels, 0, detW, 0, 0, detW, detH)
        } finally {
            if (scaled !== source) {
                scaled.recycle()
            }
        }

        val tensor = FloatArray(3 * planeSize)
        for (i in 0 until planeSize) {
            val px = pixels[i]
            val r = ((px ushr 16) and 0xFF) / 255f
            val g = ((px ushr 8) and 0xFF) / 255f
            val b = (px and 0xFF) / 255f
            tensor[i] = (b - DET_MEAN_B) / DET_STD_B
            tensor[planeSize + i] = (g - DET_MEAN_G) / DET_STD_G
            tensor[2 * planeSize + i] = (r - DET_MEAN_R) / DET_STD_R
        }
        return tensor
    }

    /**
     * Perspective-warps [quad] from [source] to fixed height [recH], preserves aspect ratio up to
     * [maxRecW], right-pads with `0f` up to [minRecW], and returns `(bgrChwTensor, tensorW)`. For a batch,
     * pass the batch's shared width as [minRecW] so every crop pads to the same size.
     */
    fun buildRecInputTensor(
        source: Bitmap,
        quad: OcrQuad,
        recH: Int,
        minRecW: Int,
        maxRecW: Int = 2048
    ): Pair<FloatArray, Int> {
        val edgeW = max(
            hypot(quad.tr.x - quad.tl.x, quad.tr.y - quad.tl.y),
            hypot(quad.br.x - quad.bl.x, quad.br.y - quad.bl.y)
        )
        val edgeH = max(
            hypot(quad.bl.x - quad.tl.x, quad.bl.y - quad.tl.y),
            hypot(quad.br.x - quad.tr.x, quad.br.y - quad.tr.y)
        )

        val isVertical = RecognitionBatcher.isVertical(edgeW, edgeH)
        val resizedW = RecognitionBatcher.resizedWidth(RecognitionBatcher.aspectRatio(quad), recH, maxRecW)
        val tensorW = max(minRecW, resizedW)

        val srcPts = if (isVertical) {
            floatArrayOf(
                quad.bl.x, quad.bl.y,
                quad.tl.x, quad.tl.y,
                quad.tr.x, quad.tr.y,
                quad.br.x, quad.br.y
            )
        } else {
            floatArrayOf(
                quad.tl.x, quad.tl.y,
                quad.tr.x, quad.tr.y,
                quad.br.x, quad.br.y,
                quad.bl.x, quad.bl.y
            )
        }
        val dstPts = floatArrayOf(
            0f, 0f,
            resizedW.toFloat(), 0f,
            resizedW.toFloat(), recH.toFloat(),
            0f, recH.toFloat()
        )

        val crop = Bitmap.createBitmap(resizedW, recH, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(resizedW * recH)
        try {
            val matrix = Matrix().apply { setPolyToPoly(srcPts, 0, dstPts, 0, 4) }
            Canvas(crop).drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
            crop.getPixels(pixels, 0, resizedW, 0, 0, resizedW, recH)
        } finally {
            crop.recycle()
        }

        val planeSize = recH * tensorW
        val tensor = FloatArray(3 * planeSize)
        for (y in 0 until recH) {
            val srcRow = y * resizedW
            val dstRow = y * tensorW
            for (x in 0 until resizedW) {
                val px = pixels[srcRow + x]
                val r = ((px ushr 16) and 0xFF) / 255f
                val g = ((px ushr 8) and 0xFF) / 255f
                val b = (px and 0xFF) / 255f
                val idx = dstRow + x
                tensor[idx] = (b - 0.5f) / 0.5f
                tensor[planeSize + idx] = (g - 0.5f) / 0.5f
                tensor[2 * planeSize + idx] = (r - 0.5f) / 0.5f
            }
        }
        return tensor to tensorW
    }

    private fun orientationMatrix(orientation: Int): Matrix? = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> Matrix().apply { postRotate(90f) }
        ExifInterface.ORIENTATION_ROTATE_180 -> Matrix().apply { postRotate(180f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> Matrix().apply { postRotate(270f) }
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> Matrix().apply { postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> Matrix().apply { postScale(1f, -1f) }
        ExifInterface.ORIENTATION_TRANSPOSE -> Matrix().apply { postRotate(90f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_TRANSVERSE -> Matrix().apply { postRotate(270f); postScale(-1f, 1f) }
        else -> null
    }
}
