package io.github.tebben.kist.ui.components

import android.util.LruCache
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.tebben.kist.core.data.MediaBitmapDecoder
import io.github.tebben.kist.core.data.PdfFirstPage
import io.github.tebben.kist.core.data.ThumbnailStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

/**
 * Card- and inspector-sized, upright thumbnails kept in an in-memory LRU (backed by [ThumbnailStore]
 * for card sizes) with in-flight deduplication and bounded decode concurrency.
 */
object ThumbnailCache {
    /** Longest decoded side for cards and Ask Sources; disk-cached as WebP and RAM-cached. */
    const val THUMB_MAX_SIDE_PX = 512

    /** Longest decoded side for the Memory Inspector preview hero; RAM-cached only. */
    const val INSPECTOR_MAX_SIDE_PX = 1024

    /** Width of a PDF's first page on the memory page: sharp enough to scan a code from. RAM-cached only. */
    const val PDF_PAGE_WIDTH_PX = 1440

    /** How far down the first page the preview reaches, as a share of its width. */
    private const val PDF_PAGE_MAX_ASPECT = 0.8f

    private const val MAX_BYTES = 32 * 1024 * 1024
    private const val MAX_CONCURRENT_DECODES = 4

    private val decodeDispatcher = Dispatchers.IO.limitedParallelism(MAX_CONCURRENT_DECODES)
    private val loadScope = CoroutineScope(SupervisorJob() + decodeDispatcher)
    private val lock = Any()
    private val inFlight = HashMap<String, Deferred<ImageBitmap?>>()

    @Volatile
    private var diskStore: ThumbnailStore? = null

    private val cache = object : LruCache<String, ImageBitmap>(MAX_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.width * value.height * 4).coerceAtLeast(1)
    }

    /** Attaches the optional on-disk WebP cache used for [THUMB_MAX_SIDE_PX] and smaller loads. */
    fun configure(store: ThumbnailStore?) {
        diskStore = store
    }

    /** Pure string key with no filesystem `stat()`; staleness is checked off the UI thread in [ThumbnailStore]. */
    fun keyFor(file: File, maxSidePx: Int = THUMB_MAX_SIDE_PX): String = "${file.absolutePath}@$maxSidePx"

    fun get(key: String): ImageBitmap? = cache.get(key)

    /** For render tests: the JVM has no PDF renderer, so they hand in the page. */
    @VisibleForTesting
    internal fun put(key: String, image: ImageBitmap) {
        cache.put(key, image)
    }

    /** Key of the first page of a PDF; [load] with it draws the page instead of decoding an image. */
    fun pdfPageKey(file: File): String = "${file.absolutePath}@pdf"

    suspend fun loadPdfPage(file: File): ImageBitmap? = load(file, PDF_PAGE_WIDTH_PX, pdfPageKey(file))

    suspend fun load(
        file: File,
        maxSidePx: Int = THUMB_MAX_SIDE_PX,
        key: String = keyFor(file, maxSidePx)
    ): ImageBitmap? {
        cache.get(key)?.let { return it }
        var toStart: Deferred<ImageBitmap?>? = null
        val deferred = synchronized(lock) {
            cache.get(key)?.let { return it }
            inFlight[key] ?: run {
                lateinit var created: Deferred<ImageBitmap?>
                created = loadScope.async(start = CoroutineStart.LAZY) {
                    val store = diskStore
                    val bitmap = if (key == pdfPageKey(file)) {
                        PdfFirstPage.render(file, maxSidePx, PDF_PAGE_MAX_ASPECT)
                    } else if (store != null && maxSidePx <= THUMB_MAX_SIDE_PX) {
                        store.loadOrCreate(file, maxSidePx)
                    } else {
                        MediaBitmapDecoder.decodeScaledUpright(file, maxSidePx)
                    }
                    // Start the GPU upload now, off the main thread, so the first frame that shows the card
                    // while scrolling does not pay for it.
                    bitmap?.prepareToDraw()
                    val image = bitmap?.asImageBitmap()
                    if (image != null) {
                        synchronized(lock) {
                            if (inFlight[key] === created) {
                                cache.put(key, image)
                            }
                        }
                    }
                    image
                }
                inFlight[key] = created
                created.invokeOnCompletion {
                    synchronized(lock) {
                        if (inFlight[key] === created) inFlight.remove(key)
                    }
                }
                toStart = created
                created
            }
        }
        toStart?.start()
        return try {
            deferred.await()
        } catch (_: CancellationException) {
            currentCoroutineContext().ensureActive()
            null
        }
    }

    /** Evicts all cached and in-flight sizes for [file] from RAM. */
    fun evict(file: File) {
        val prefix = "${file.absolutePath}@"
        val toCancel = synchronized(lock) {
            cache.snapshot().keys.filter { it.startsWith(prefix) }.forEach { cache.remove(it) }
            val matchingKeys = inFlight.keys.filter { it.startsWith(prefix) }
            matchingKeys.mapNotNull { inFlight.remove(it) }
        }
        toCancel.forEach { it.cancel() }
    }

    /** Clears all cached bitmaps and cancels pending loads. */
    fun clear() {
        val toCancel = synchronized(lock) {
            cache.evictAll()
            val pending = inFlight.values.toList()
            inFlight.clear()
            pending
        }
        toCancel.forEach { it.cancel() }
    }
}
