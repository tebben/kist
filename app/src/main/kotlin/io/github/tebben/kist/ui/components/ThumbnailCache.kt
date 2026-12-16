package io.github.tebben.kist.ui.components

import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.tebben.kist.core.data.MediaBitmapDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Card-sized, upright thumbnails kept in a small in-memory LRU, so scrolling a long Stream back and
 * forth neither re-decodes photos nor holds full-resolution bitmaps for every card.
 */
object ThumbnailCache {
    /** Longest decoded side; cards are at most ~400 px wide on a Pixel 8 Pro (132 dp tall). */
    const val THUMB_MAX_SIDE_PX = 512

    private const val MAX_BYTES = 32 * 1024 * 1024

    private val cache = object : LruCache<String, ImageBitmap>(MAX_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    /** Includes the modification time so a replaced file never shows a stale thumbnail. */
    fun keyFor(file: File): String = "${file.absolutePath}@${file.lastModified()}"

    fun get(key: String): ImageBitmap? = cache.get(key)

    suspend fun load(file: File, key: String = keyFor(file)): ImageBitmap? {
        cache.get(key)?.let { return it }
        val bitmap = withContext(Dispatchers.IO) {
            MediaBitmapDecoder.decodeUpright(file, THUMB_MAX_SIDE_PX)?.asImageBitmap()
        } ?: return null
        cache.put(key, bitmap)
        return bitmap
    }
}
