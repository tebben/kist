package io.github.tebben.kist.core.data

import io.github.tebben.kist.core.model.KistClock
import android.content.Context
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import android.provider.OpenableColumns
import io.github.tebben.kist.core.model.MemoryKind
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

/** What an attachment is, decided from its MIME type and file name before it is copied. */
data class MediaAttachment(
    val kind: MemoryKind,
    /** Vault file extension (`jpg`, `png`, `webp`, `pdf`, `txt`, `md`). */
    val extension: String,
    /** Original display name, e.g. `factuur-2026-1234.pdf`, when the provider exposes one. */
    val displayName: String?,
    /** The file's last-modified time as the sharing app reports it, local `YYYY-MM-DDTHH:mm:ss`, when known. */
    val modifiedIso: String? = null
)

/** Manages immutable user media inside app-private `filesDir/media/`. */
class MediaStoreManager(
    private val context: Context,
    private val onMediaDeleted: ((File) -> Unit)? = null
) {

    private val mediaDir: File
        get() = File(context.filesDir, MEDIA_DIR_NAME).apply { mkdirs() }

    /**
     * Classifies [uri] as an image ([MemoryKind.IMAGE]) or a supported small file ([MemoryKind.FILE]: PDF,
     * plain text, Markdown), or returns `null` for anything else. Providers often report Markdown as
     * `text/plain` or `application/octet-stream`, so the file-name extension is checked too.
     */
    fun describeAttachment(uri: Uri): MediaAttachment? {
        val mime = context.contentResolver.getType(uri)?.lowercase()
        val name = queryDisplayName(uri)
        val nameExt = name?.substringAfterLast('.', "")?.lowercase().orEmpty()
        val (kind, ext) = when {
            mime == "image/png" -> MemoryKind.IMAGE to "png"
            mime == "image/webp" -> MemoryKind.IMAGE to "webp"
            mime?.startsWith("image/") == true -> MemoryKind.IMAGE to "jpg"
            mime == "application/pdf" || nameExt == "pdf" -> MemoryKind.FILE to "pdf"
            nameExt == "md" || nameExt == "markdown" || mime in MARKDOWN_MIMES -> MemoryKind.FILE to "md"
            mime == "text/plain" || nameExt == "txt" -> MemoryKind.FILE to "txt"
            else -> return null
        }
        return MediaAttachment(kind, ext, name, queryLastModified(uri))
    }

    /**
     * Last-modified time of [uri] (ADR 0022), only used to suggest a date for the memory. Documents providers report
     * `last_modified` in milliseconds, MediaStore `date_modified` in seconds; most share targets report neither.
     */
    private fun queryLastModified(uri: Uri): String? {
        val millis = when (uri.scheme) {
            "file" -> uri.path?.let { File(it).lastModified() }?.takeIf { it > 0 }
            else -> queryLong(uri, DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                ?: queryLong(uri, MediaStore.MediaColumns.DATE_MODIFIED)?.let { it * 1000 }
        } ?: return null
        val time = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())
        return time.takeIf { it.year >= 1990 }?.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)?.take(19)
    }

    private fun queryLong(uri: Uri, column: String): Long? = runCatching {
        context.contentResolver.query(uri, arrayOf(column), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0).takeIf { it > 0 } else null
        }
    }.getOrNull()

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.trim()?.takeIf { it.isNotEmpty() } else null
        }
    }.getOrNull()

    /**
     * Copies a user-selected or Share-Sheet [uri] into app-private storage so future
     * OS permission revocations never break Kist memory evidence.
     */
    fun copyUriToVault(uri: Uri, extension: String): String? {
        val resolver = context.contentResolver
        val stamp = KistClock.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
        val suffix = newFileSuffix()
        val relPath = "$MEDIA_DIR_NAME/KIST_${stamp}_$suffix.$extension"
        val destFile = File(context.filesDir, relPath).apply { parentFile?.mkdirs() }

        return try {
            openWithLocation(uri)?.use { input ->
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

    /**
     * Opens [uri], asking MediaStore for the unredacted original when it can. Scoped storage strips GPS from
     * photos read through a `content://media/...` URI (what Files, Gallery and many apps share) unless the app
     * holds `ACCESS_MEDIA_LOCATION` and asks for the original (ADR 0013). Other providers, such as Google Photos'
     * own, send whatever bytes they choose, and photo picker URIs are handled by the picker's own request.
     */
    private fun openWithLocation(uri: Uri): java.io.InputStream? {
        val resolver = context.contentResolver
        if (uri.authority == MediaStore.AUTHORITY && !uri.pathSegments.contains("picker") && canReadMediaLocation()) {
            runCatching { resolver.openInputStream(MediaStore.setRequireOriginal(uri)) }
                .getOrNull()
                ?.let { return it }
        }
        return resolver.openInputStream(uri)
    }

    /** `true` once the user allowed Kist to see the location in photos other apps share. */
    fun canReadMediaLocation(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_MEDIA_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /** Pure path resolution with no disk stat; safe to call during LazyColumn composition. */
    fun mediaFileFor(relPath: String?): File? {
        if (relPath.isNullOrBlank()) return null
        return File(context.filesDir, relPath)
    }

    fun resolveMediaFile(relPath: String?): File? =
        mediaFileFor(relPath)?.takeIf { it.exists() }

    /**
     * Deletes the vault copy at [relPath]; only called for an explicit user deletion of its memory.
     * Refuses paths that resolve outside `filesDir/media/`.
     */
    fun deleteMediaFile(relPath: String?): Boolean {
        val file = mediaFileFor(relPath) ?: return false
        val root = mediaDir.canonicalFile
        if (file.canonicalFile.parentFile != root) return false
        val deleted = file.exists() && file.delete()
        onMediaDeleted?.invoke(file)
        return deleted
    }

    /** Main database file plus its write-ahead log (real WAL keeps recent writes there until a checkpoint). */
    fun databaseBytes(): Long {
        val db = context.getDatabasePath(KistDatabaseHelper.DATABASE_NAME)
        return db.length() + File(db.path + "-wal").length()
    }

    /** Walks `media/` and adds up every file; one `stat()` per file, so callers cache it. */
    fun totalMediaBytes(): Long = mediaDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    companion object {
        const val MEDIA_DIR_NAME = "media"
        private val MARKDOWN_MIMES = setOf("text/markdown", "text/x-markdown")

        /** Random 6-char suffix that keeps same-second copies apart; screenshot tests swap in a counter. */
        @Volatile
        var newFileSuffix: () -> String = { UUID.randomUUID().toString().take(6) }
    }
}
