package io.github.tebben.kist.core.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import io.github.tebben.kist.core.engine.OcrEngine
import io.github.tebben.kist.core.engine.StubOcrEngine
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Text read from a vault image or file.
 *
 * @property authoritative `true` when [text] is the real reading (even if blank). `false` means only the
 *   OCR stub was available, so callers keep text stored by an earlier real pass.
 * @property ocrModelId OCR model that produced [text], or `null` when no OCR was needed (text layer, plain text).
 */
data class MediaText(
    val text: String,
    val authoritative: Boolean,
    val ocrModelId: String?
)

/**
 * Reads the text of vault media for indexing and type detection, fully offline:
 * - images through [OcrEngine];
 * - `.txt` / `.md` as UTF-8, capped at [MAX_TEXT_CHARS];
 * - PDFs through the platform `PdfRenderer` (no extra dependency): the text layer on Android 15+ (up to
 *   [MAX_PDF_TEXT_PAGES] pages), otherwise, or for scanned PDFs without one, each page rendered to an image
 *   and OCR'd (up to [MAX_PDF_OCR_PAGES] pages).
 */
class MediaTextReader(
    private val ocrEngine: OcrEngine,
    private val scratchDir: File
) {

    suspend fun readImage(file: File): MediaText = ocr(file)

    suspend fun readFile(file: File): MediaText = when (file.extension.lowercase()) {
        "pdf" -> readPdf(file)
        else -> MediaText(readPlainText(file), authoritative = true, ocrModelId = null)
    }

    private suspend fun ocr(image: File): MediaText {
        val text = ocrEngine.recognizeText(image.absolutePath)
        val real = ocrEngine.modelId != StubOcrEngine.DEFAULT_MODEL_ID
        return MediaText(text, authoritative = real, ocrModelId = ocrEngine.modelId.takeIf { real })
    }

    private fun readPlainText(file: File): String = runCatching {
        file.reader(Charsets.UTF_8).use { reader ->
            val out = StringBuilder()
            val buffer = CharArray(8_192)
            while (out.length < MAX_TEXT_CHARS) {
                val read = reader.read(buffer)
                if (read < 0) break
                out.append(buffer, 0, read)
            }
            out.take(MAX_TEXT_CHARS).toString()
        }
    }.getOrDefault("")

    private suspend fun readPdf(file: File): MediaText {
        val layerText = runCatching { readPdfTextLayer(file) }
            .onFailure { Log.w(LOG_TAG, "PDF text layer failed: ${it.message}") }
            .getOrNull()
        if (!layerText.isNullOrBlank()) return MediaText(layerText.take(MAX_TEXT_CHARS), true, null)
        return ocrPdfPages(file)
    }

    /** `null` below Android 15, where `PdfRenderer.Page.getTextContents()` does not exist. */
    private fun readPdfTextLayer(file: File): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return null
        return openPdf(file) { renderer ->
            (0 until minOf(renderer.pageCount, MAX_PDF_TEXT_PAGES)).joinToString("\n\n") { index ->
                renderer.openPage(index).use { page -> page.textContents.joinToString("\n") { it.text } }
            }.trim()
        }
    }

    /** Scanned PDFs: render each page to a white-backed PNG, OCR it, and delete the scratch file. */
    private suspend fun ocrPdfPages(file: File): MediaText {
        val dir = File(scratchDir, SCRATCH_DIR_NAME).apply { mkdirs() }
        val pagePaths = runCatching { renderPdfPages(file, dir) }
            .onFailure { Log.w(LOG_TAG, "PDF render failed: ${it.message}") }
            .getOrDefault(emptyList())
        try {
            val readings = pagePaths.map { ocr(it) }
            val authoritative = readings.isNotEmpty() && readings.all { it.authoritative }
            return MediaText(
                text = readings.joinToString("\n\n") { it.text }.trim().take(MAX_TEXT_CHARS),
                // A PDF that cannot be opened (encrypted, corrupt) has no text: that is a real answer.
                authoritative = authoritative || pagePaths.isEmpty(),
                ocrModelId = readings.firstNotNullOfOrNull { it.ocrModelId }
            )
        } finally {
            pagePaths.forEach { it.delete() }
        }
    }

    private fun renderPdfPages(file: File, dir: File): List<File> = openPdf(file) { renderer ->
        (0 until minOf(renderer.pageCount, MAX_PDF_OCR_PAGES)).map { index ->
            renderer.openPage(index).use { page ->
                val scale = RENDER_LONG_SIDE_PX.toFloat() / max(page.width, page.height)
                val width = (page.width * scale).roundToInt().coerceAtLeast(1)
                val height = (page.height * scale).roundToInt().coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val out = File(dir, "${file.nameWithoutExtension}_p$index.png")
                    out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    out
                } finally {
                    bitmap.recycle()
                }
            }
        }
    }

    private fun <T> openPdf(file: File, block: (PdfRenderer) -> T): T {
        val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        return try {
            PdfRenderer(descriptor).use(block)
        } catch (e: SecurityException) {
            throw IOException("PDF is password protected", e)
        } finally {
            runCatching { descriptor.close() }
        }
    }

    companion object {
        /** Small files only; longer text is cut so indexing and passage extraction stay bounded on device. */
        const val MAX_TEXT_CHARS = 40_000
        const val MAX_PDF_TEXT_PAGES = 15
        const val MAX_PDF_OCR_PAGES = 8
        private const val RENDER_LONG_SIDE_PX = 2_000
        private const val SCRATCH_DIR_NAME = "pdf-ocr"
        private const val LOG_TAG = "KistMediaText"
    }
}
