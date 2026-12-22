package io.github.tebben.kist.core.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import io.github.tebben.kist.core.engine.OcrEngine
import io.github.tebben.kist.core.engine.OcrFailedException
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
 * @property failure why (part of) the reading failed, or `null`. [text] then holds at most the pages that did work, and
 *   [authoritative] is `false`.
 * @property ocrModelId OCR model that produced [text], or `null` when no OCR was needed (text layer, plain text).
 */
data class MediaText(
    val text: String,
    val authoritative: Boolean,
    val ocrModelId: String?,
    val failure: String? = null
)

/**
 * Reads the text of vault media for indexing and type detection, fully offline:
 * - images through [OcrEngine];
 * - `.txt` / `.md` as UTF-8, capped at [MAX_TEXT_CHARS];
 * - PDFs through the platform `PdfRenderer` (no extra dependency), page by page: its text layer on Android 15+ (up to
 *   [MAX_PDF_TEXT_PAGES] pages); a page without one, such as a scan, is rendered to an image and OCR'd (up to
 *   [MAX_PDF_OCR_PAGES] pages).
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
        val read = try {
            ocrEngine.read(image.absolutePath)
        } catch (e: OcrFailedException) {
            Log.w(LOG_TAG, "OCR failed: ${e.message}")
            return MediaText("", authoritative = false, ocrModelId = null, failure = e.message ?: "OCR failed")
        }
        val real = read.modelId != StubOcrEngine.DEFAULT_MODEL_ID
        return MediaText(read.text, authoritative = real, ocrModelId = read.modelId.takeIf { real })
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
        val layer = runCatching { readPdfTextLayer(file) }
            .onFailure { Log.w(LOG_TAG, "PDF text layer failed: ${it.message}") }
            .getOrNull()
        // Decided per page: one typed cover page must not hide the scans behind it.
        val scanned = layer?.let(PdfPages::withoutText)?.take(MAX_PDF_OCR_PAGES)
        if (layer != null && scanned.isNullOrEmpty()) {
            return MediaText(PdfPages.merge(layer, emptyMap()).take(MAX_TEXT_CHARS), authoritative = true, ocrModelId = null)
        }
        return ocrPdfPages(file, layer.orEmpty(), scanned)
    }

    /** The text layer of each page; `null` below Android 15, where `PdfRenderer.Page.getTextContents()` does not exist. */
    private fun readPdfTextLayer(file: File): List<String>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return null
        return openPdf(file) { renderer ->
            (0 until minOf(renderer.pageCount, MAX_PDF_TEXT_PAGES)).map { index ->
                renderer.openPage(index).use { page -> page.textContents.joinToString("\n") { it.text } }.trim()
            }
        }
    }

    /**
     * Renders [pages] (`null`: the first ones) to white-backed PNGs, OCRs them, puts their text between that of the
     * other pages in [layer], and deletes the scratch files.
     */
    private suspend fun ocrPdfPages(file: File, layer: List<String>, pages: List<Int>?): MediaText {
        val dir = File(scratchDir, SCRATCH_DIR_NAME).apply { mkdirs() }
        val rendered = runCatching { renderPdfPages(file, dir, pages) }
            .onFailure { Log.w(LOG_TAG, "PDF render failed: ${it.message}") }
            .getOrDefault(emptyMap())
        try {
            val readings = rendered.mapValues { (_, png) -> ocr(png) }
            val failure = readings.values.firstNotNullOfOrNull { it.failure }
            return MediaText(
                text = PdfPages.merge(layer, readings.mapValues { it.value.text }).take(MAX_TEXT_CHARS),
                // A PDF that cannot be opened (encrypted, corrupt) has no text: that is a real answer. So is the text
                // layer when no OCR model is installed to read the other pages.
                authoritative = failure == null && (readings.values.all { it.authoritative } || layer.any { it.isNotBlank() }),
                ocrModelId = readings.values.firstNotNullOfOrNull { it.ocrModelId },
                failure = failure
            )
        } finally {
            rendered.values.forEach { it.delete() }
        }
    }

    private fun renderPdfPages(file: File, dir: File, pages: List<Int>?): Map<Int, File> = openPdf(file) { renderer ->
        (pages ?: (0 until minOf(renderer.pageCount, MAX_PDF_OCR_PAGES))).associateWith { index ->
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

/** Which pages of a PDF still need reading, and how the pages' text goes together. */
internal object PdfPages {
    /** A scan often carries a stray page number or stamp as text; fewer letters and digits than this is not its text. */
    private const val MIN_PAGE_CHARS = 16

    fun withoutText(layer: List<String>): List<Int> =
        layer.indices.filter { page -> layer[page].count(Char::isLetterOrDigit) < MIN_PAGE_CHARS }

    /** Page order; for a page that was OCR'd whichever of the two texts says more. */
    fun merge(layer: List<String>, ocr: Map<Int, String>): String =
        (layer.indices + ocr.keys).toSortedSet()
            .map { page -> listOf(ocr[page].orEmpty(), layer.getOrElse(page) { "" }).maxBy { it.trim().length }.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n\n")
}
