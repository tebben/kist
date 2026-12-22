package io.github.tebben.kist.core.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

/** Draws the top of a PDF's first page for its preview, with the platform `PdfRenderer`. */
object PdfFirstPage {
    private const val LOG_TAG = "KistPdfPage"

    /**
     * The first page of [file] at [widthPx] wide on white, cut off below [maxAspect] times its width. `null` when
     * the file cannot be opened: damaged, empty or behind a password.
     */
    fun render(file: File, widthPx: Int, maxAspect: Float): Bitmap? = runCatching {
        openPdf(file) { renderer ->
            if (renderer.pageCount == 0) return@openPdf null
            renderer.openPage(0).use { page ->
                val scale = widthPx.toFloat() / page.width
                val height = minOf(page.height * scale, widthPx * maxAspect).roundToInt().coerceAtLeast(1)
                Bitmap.createBitmap(widthPx, height, Bitmap.Config.ARGB_8888).also { bitmap ->
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, Matrix().apply { setScale(scale, scale) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            }
        }
    }.onFailure { Log.w(LOG_TAG, "PDF preview failed: ${it.message}") }.getOrNull()
}

internal inline fun <T> openPdf(file: File, block: (PdfRenderer) -> T): T {
    val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    return try {
        PdfRenderer(descriptor).use(block)
    } catch (e: SecurityException) {
        throw IOException("PDF is password protected", e)
    } finally {
        runCatching { descriptor.close() }
    }
}
