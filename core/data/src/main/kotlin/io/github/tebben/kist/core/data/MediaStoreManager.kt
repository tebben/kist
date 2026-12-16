package io.github.tebben.kist.core.data

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/** Manages immutable user media inside app-private `filesDir/media/`. */
class MediaStoreManager(private val context: Context) {

    private val mediaDir: File
        get() = File(context.filesDir, MEDIA_DIR_NAME).apply { mkdirs() }

    /**
     * Copies a user-selected or Share-Sheet [uri] into app-private storage so future
     * OS permission revocations never break Kist memory evidence.
     */
    fun copyUriToVault(uri: Uri): String? {
        val resolver = context.contentResolver
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
        val suffix = UUID.randomUUID().toString().take(6)
        val ext = when (resolver.getType(uri)) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        val relPath = "$MEDIA_DIR_NAME/KIST_${stamp}_$suffix.$ext"
        val destFile = File(context.filesDir, relPath).apply { parentFile?.mkdirs() }

        return try {
            resolver.openInputStream(uri)?.use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return null
            relPath
        } catch (_: IOException) {
            destFile.delete()
            null
        } catch (_: SecurityException) {
            destFile.delete()
            null
        }
    }

    fun resolveMediaFile(relPath: String?): File? {
        if (relPath.isNullOrBlank()) return null
        val file = File(context.filesDir, relPath)
        return file.takeIf { it.exists() }
    }

    /**
     * Deletes the vault copy at [relPath]; only called for an explicit user deletion of its memory.
     * Refuses paths that resolve outside `filesDir/media/`.
     */
    fun deleteMediaFile(relPath: String?): Boolean {
        val file = resolveMediaFile(relPath) ?: return false
        val root = mediaDir.canonicalFile
        if (file.canonicalFile.parentFile != root) return false
        return file.delete()
    }

    fun totalVaultBytes(): Long {
        val dbBytes = context.getDatabasePath(KistDatabaseHelper.DATABASE_NAME).length()
        val mediaBytes = mediaDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        return dbBytes + mediaBytes
    }

    companion object {
        const val MEDIA_DIR_NAME = "media"
    }
}
