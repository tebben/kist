package io.github.tebben.kist.core.data

import io.github.tebben.kist.core.model.KistClock
import android.content.Context
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import io.github.tebben.kist.core.model.GeoMath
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
            mime == "image/gif" -> MemoryKind.IMAGE to "gif"
            mime == "image/heic" || mime == "image/heif" -> MemoryKind.IMAGE to "heic"
            mime == "image/avif" -> MemoryKind.IMAGE to "avif"
            mime?.startsWith("image/") == true -> MemoryKind.IMAGE to "jpg"
            // Some file managers send a picture as plain bytes; its name still says what it is.
            nameExt in IMAGE_EXTENSIONS && (mime == null || mime == "application/octet-stream") ->
                MemoryKind.IMAGE to IMAGE_EXTENSIONS.getValue(nameExt)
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

    /**
     * `true` once the user also allowed Kist to look up a shared photo's original in the phone's photo library
     * (opt-in, Settings > Places). Limited "selected photos" access on Android 14+ does not count.
     */
    fun canFindSharedPhotoOriginals(): Boolean =
        canReadMediaLocation() &&
            ContextCompat.checkSelfPermission(context, PHOTO_LIBRARY_PERMISSION) == PackageManager.PERMISSION_GRANTED

    /**
     * GPS (`latitude to longitude`) of the phone's own original of a shared photo whose vault [copy] came without it,
     * or `null`. Only for photos the user shared on purpose, and only once they allowed it: Kist finds the original
     * from the MediaStore URI that the share URI wraps (Google Photos), else by file name confirmed by size or
     * capture time, opens it unredacted and reads only its GPS tags. Nothing of the original is stored but those.
     */
    fun sharedPhotoOriginalLocation(sharedUri: Uri, copy: File): Pair<Double, Double>? {
        val authority = sharedUri.authority
        if (authority == MediaStore.AUTHORITY || authority?.startsWith(context.packageName) == true) return null
        if (!canFindSharedPhotoOriginals()) return null
        val original = SharedPhotoOriginal.embeddedMediaStoreUri(authority, sharedUri.pathSegments)
            ?.let { Uri.parse(it) }
            ?: queryDisplayName(sharedUri)?.let { name ->
                findOriginalByName(name, queryLong(sharedUri, OpenableColumns.SIZE) ?: copy.length(), copy)
            }
            ?: return null
        return readOriginalLocation(original)
    }

    /**
     * The backfill for photos shared before the user allowed it: the share link is long gone, so only the stored
     * file name [displayName] is left, confirmed against the vault [copy] by size or capture time.
     */
    fun originalLocationByName(displayName: String, copy: File): Pair<Double, Double>? {
        if (!canFindSharedPhotoOriginals() || !copy.exists()) return null
        return findOriginalByName(displayName, copy.length(), copy)?.let { readOriginalLocation(it) }
    }

    private fun readOriginalLocation(original: Uri): Pair<Double, Double>? = runCatching {
        context.contentResolver.openInputStream(MediaStore.setRequireOriginal(original))?.use { input ->
            ExifInterface(input).latLong?.takeIf { GeoMath.isValid(it[0], it[1]) }?.let { it[0] to it[1] }
        }
    }.getOrNull()

    /** The library photo named [name] that is really the same photo as the vault [copy], if exactly one is. */
    private fun findOriginalByName(name: String, copySize: Long, copy: File): Uri? {
        val copyTakenAt = exifTakenAt { ExifInterface(copy.absolutePath) }
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val candidates = runCatching {
            context.contentResolver.query(
                collection,
                arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.SIZE),
                "${MediaStore.Images.Media.DISPLAY_NAME} = ?",
                arrayOf(name),
                null
            )?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        add(android.content.ContentUris.withAppendedId(collection, c.getLong(0)) to c.getLong(1))
                    }
                }
            }
        }.getOrNull().orEmpty().take(MAX_NAME_CANDIDATES)
        val matches = candidates.filter { (uri, size) ->
            SharedPhotoOriginal.sameByNameMatch(
                copySize = copySize,
                originalSize = size,
                copyTakenAt = copyTakenAt,
                originalTakenAt = if (copySize == size) null else exifTakenAt {
                    context.contentResolver.openInputStream(uri)?.use { ExifInterface(it) }
                }
            )
        }
        return matches.singleOrNull()?.first
    }

    private fun exifTakenAt(open: () -> ExifInterface?): String? = runCatching {
        open()?.let { exif ->
            exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
        }
    }.getOrNull()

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
        private const val MAX_NAME_CANDIDATES = 8

        /** Picture file names and the extension their copy gets. */
        private val IMAGE_EXTENSIONS = mapOf(
            "jpg" to "jpg", "jpeg" to "jpg", "png" to "png", "webp" to "webp",
            "gif" to "gif", "heic" to "heic", "heif" to "heic", "avif" to "avif"
        )

        /** Full photo library read: `READ_MEDIA_IMAGES` from Android 13, `READ_EXTERNAL_STORAGE` before. */
        val PHOTO_LIBRARY_PERMISSION: String =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_IMAGES
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }

        /** Random 6-char suffix that keeps same-second copies apart; screenshot tests swap in a counter. */
        @Volatile
        var newFileSuffix: () -> String = { UUID.randomUUID().toString().take(6) }
    }
}
