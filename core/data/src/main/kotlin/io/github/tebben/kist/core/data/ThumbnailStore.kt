package io.github.tebben.kist.core.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import java.io.File

/**
 * Derived upright WebP thumbnail store living under `cacheDir/thumbs/` (ADR 0002: keeps `filesDir/media/`
 * immutable and excluded from vault backups and size totals).
 */
class ThumbnailStore(private val thumbsDir: File) {

    /** Deterministic thumbnail file path inside [thumbsDir] for [sourceFile] and [maxSidePx]. */
    fun thumbFileFor(sourceFile: File, maxSidePx: Int): File =
        File(thumbsDir, "${sourceFile.name}_${maxSidePx}$WEBP_SUFFIX")

    /**
     * Blocking; call from `Dispatchers.IO`. Returns a decoded thumbnail for [sourceFile] with its longest
     * side at most [maxSidePx], reading from the cached WebP when fresh or regenerating atomically on miss.
     */
    fun loadOrCreate(sourceFile: File, maxSidePx: Int): Bitmap? {
        if (!sourceFile.isFile || maxSidePx <= 0) return null
        val sourceMtime = sourceFile.lastModified()
        val thumbFile = thumbFileFor(sourceFile, maxSidePx)

        if (thumbFile.isFile && thumbFile.length() > 0L && thumbFile.lastModified() >= sourceMtime) {
            val cached = runCatching { BitmapFactory.decodeFile(thumbFile.absolutePath) }.getOrNull()
            if (cached != null) return cached
        }

        val bitmap = MediaBitmapDecoder.decodeScaledUpright(sourceFile, maxSidePx) ?: return null
        writeThumbnailAtomically(bitmap, thumbFile, sourceMtime)
        return bitmap
    }

    /** Deletes all derived thumbnails matching [sourceFile] across any cached sizes. */
    fun deleteFor(sourceFile: File) {
        val files = thumbsDir.listFiles() ?: return
        val prefix = "${sourceFile.name}_"
        for (file in files) {
            val name = file.name
            if (name.startsWith(prefix) && name.endsWith(WEBP_SUFFIX)) {
                val sizePart = name.substring(prefix.length, name.length - WEBP_SUFFIX.length)
                if (sizePart.isNotEmpty() && sizePart.all { it in '0'..'9' }) {
                    file.delete()
                }
            }
        }
    }

    /** Removes every cached thumbnail file and directory inside [thumbsDir]. */
    fun clear() {
        thumbsDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    private fun writeThumbnailAtomically(bitmap: Bitmap, thumbFile: File, sourceMtime: Long) {
        thumbsDir.mkdirs()
        val tempFile = runCatching { File.createTempFile("thumb_", ".tmp", thumbsDir) }.getOrNull() ?: return
        val wrote = runCatching {
            tempFile.outputStream().buffered().use { out ->
                bitmap.compress(webpFormat(), WEBP_QUALITY, out)
            }
        }.getOrDefault(false)

        if (wrote && tempFile.length() > 0L) {
            if (tempFile.lastModified() < sourceMtime) {
                tempFile.setLastModified(sourceMtime)
            }
            if (!tempFile.renameTo(thumbFile)) {
                thumbFile.delete()
                if (!tempFile.renameTo(thumbFile)) {
                    tempFile.delete()
                }
            }
        } else {
            tempFile.delete()
        }
    }

    @Suppress("DEPRECATION")
    private fun webpFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            Bitmap.CompressFormat.WEBP
        }

    companion object {
        private const val WEBP_QUALITY = 80
        private const val WEBP_SUFFIX = ".webp"
    }
}
