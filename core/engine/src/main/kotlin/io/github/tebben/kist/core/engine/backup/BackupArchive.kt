package io.github.tebben.kist.core.engine.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Properties
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** What a backup holds, stored as `manifest.properties` inside the encrypted archive. */
data class BackupManifest(
    val archiveVersion: Int = ARCHIVE_VERSION,
    /** `2026-12-16T21:40:00`, the phone's local time when the backup was made. */
    val createdAtIso: String,
    /** Package that wrote it, e.g. `io.github.tebben.kist` or `io.github.tebben.kist.debug`. */
    val sourceAppId: String,
    val sourceAppVersion: String,
    /** `PRAGMA user_version` of the database snapshot. */
    val databaseVersion: Int,
    val memoryCount: Int,
    val mediaCount: Int,
    val mediaBytes: Long,
    /** Files that no version had before this one, for the list of backups; only in a folder backup. */
    val newFiles: Int = 0,
    val newBytes: Long = 0
) {
    fun toProperties(): Properties = Properties().apply {
        setProperty("archive_version", archiveVersion.toString())
        setProperty("created_at", createdAtIso)
        setProperty("source_app_id", sourceAppId)
        setProperty("source_app_version", sourceAppVersion)
        setProperty("database_version", databaseVersion.toString())
        setProperty("memory_count", memoryCount.toString())
        setProperty("media_count", mediaCount.toString())
        setProperty("media_bytes", mediaBytes.toString())
        setProperty("new_files", newFiles.toString())
        setProperty("new_bytes", newBytes.toString())
    }

    companion object {
        const val ARCHIVE_VERSION: Int = 1

        fun fromProperties(p: Properties): BackupManifest {
            fun req(key: String): String = p.getProperty(key) ?: throw BackupException.Corrupt("manifest misses $key")
            fun int(key: String): Int = req(key).toIntOrNull() ?: throw BackupException.Corrupt("manifest $key is not a number")
            val version = int("archive_version")
            if (version > ARCHIVE_VERSION) throw BackupException.UnsupportedVersion(version)
            return BackupManifest(
                archiveVersion = version,
                createdAtIso = req("created_at"),
                sourceAppId = req("source_app_id"),
                sourceAppVersion = p.getProperty("source_app_version").orEmpty(),
                databaseVersion = int("database_version"),
                memoryCount = int("memory_count"),
                mediaCount = int("media_count"),
                mediaBytes = req("media_bytes").toLongOrNull() ?: throw BackupException.Corrupt("manifest media_bytes is not a number"),
                newFiles = p.getProperty("new_files")?.toIntOrNull() ?: 0,
                newBytes = p.getProperty("new_bytes")?.toLongOrNull() ?: 0
            )
        }
    }
}

/**
 * Layout of the plaintext ZIP inside a Kist backup. Entry names are a closed set, so restore can refuse
 * anything else (no `../`, no absolute paths, no surprise files in the app sandbox).
 */
object BackupArchive {
    const val MANIFEST_ENTRY = "manifest.properties"
    const val SETTINGS_ENTRY = "settings.properties"
    const val DATABASE_ENTRY = "db/kist.db"
    const val MEDIA_PREFIX = "media/"

    private val MEDIA_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,199}")

    /** File-name part of a media entry, or `null` when [entryName] is not a safe `media/<name>` entry. */
    fun mediaFileName(entryName: String): String? {
        if (!entryName.startsWith(MEDIA_PREFIX)) return null
        val name = entryName.removePrefix(MEDIA_PREFIX)
        return name.takeIf { MEDIA_NAME.matches(it) && ".." !in it }
    }

    /** The files a folder-backup version refers to; never in a single-file backup. */
    const val FILE_INDEX_ENTRY = "files.tsv"

    fun isAllowedEntry(entryName: String): Boolean =
        entryName == MANIFEST_ENTRY || entryName == SETTINGS_ENTRY || entryName == DATABASE_ENTRY ||
            mediaFileName(entryName) != null
}

/** Streams a backup archive into [out] (normally an [EncryptedBackupOutputStream]). */
class BackupArchiveWriter(out: OutputStream) : AutoCloseable {
    private val zip = ZipOutputStream(out)
    private val buffer = ByteArray(64 * 1024)

    fun writeManifest(manifest: BackupManifest) = writeProperties(BackupArchive.MANIFEST_ENTRY, manifest.toProperties())

    fun writeSettings(settings: Properties) = writeProperties(BackupArchive.SETTINGS_ENTRY, settings)

    fun writeFileIndex(files: List<BackupFileRef>) =
        writeBytes(BackupArchive.FILE_INDEX_ENTRY, BackupFileRef.encode(files))

    fun writeDatabase(file: File, onBytes: (Long) -> Unit = {}) =
        writeFile(BackupArchive.DATABASE_ENTRY, file, Deflater.DEFAULT_COMPRESSION, onBytes)

    /** Media is already compressed (JPEG, PDF); store it to save battery. */
    fun writeMedia(file: File, onBytes: (Long) -> Unit = {}) {
        val entry = BackupArchive.MEDIA_PREFIX + file.name
        require(BackupArchive.mediaFileName(entry) != null) { "unsafe media name: ${file.name}" }
        writeFile(entry, file, Deflater.NO_COMPRESSION, onBytes)
    }

    private fun writeProperties(name: String, props: Properties) {
        writeBytes(name, ByteArrayOutputStream().also { props.store(it, null) }.toByteArray())
    }

    private fun writeBytes(name: String, bytes: ByteArray) {
        zip.setLevel(Deflater.DEFAULT_COMPRESSION)
        zip.putNextEntry(ZipEntry(name))
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun writeFile(name: String, file: File, level: Int, onBytes: (Long) -> Unit) {
        zip.setLevel(level)
        zip.putNextEntry(ZipEntry(name).apply { time = file.lastModified() })
        file.inputStream().use { input ->
            while (true) {
                val n = input.read(buffer)
                if (n == -1) break
                zip.write(buffer, 0, n)
                onBytes(n.toLong())
            }
        }
        zip.closeEntry()
    }

    override fun close() {
        zip.close()
    }
}

/** A backup unpacked into a staging folder; nothing in the live vault has been touched yet. */
data class StagedBackup(
    val manifest: BackupManifest,
    val settings: Properties,
    val databaseFile: File,
    val mediaDir: File,
    val mediaFiles: Int
)

/**
 * Unpacks a decrypted archive into [stagingDir]. Refuses unknown or unsafe entry names, duplicate entries,
 * and archives without a manifest or database. The caller owns [stagingDir] and deletes it on failure.
 */
object BackupArchiveReader {

    fun extract(input: InputStream, stagingDir: File, onBytes: (Long) -> Unit = {}): StagedBackup {
        val mediaDir = File(stagingDir, "media").apply { mkdirs() }
        val databaseFile = File(stagingDir, "kist.db")
        var manifest: BackupManifest? = null
        var settings = Properties()
        var sawDatabase = false
        var mediaFiles = 0
        val seen = HashSet<String>()
        val buffer = ByteArray(64 * 1024)

        try {
            val zip = ZipInputStream(input)
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                if (entry.isDirectory || !BackupArchive.isAllowedEntry(name)) {
                    throw BackupException.Corrupt("unexpected entry")
                }
                if (!seen.add(name)) throw BackupException.Corrupt("duplicate entry")
                when (name) {
                    BackupArchive.MANIFEST_ENTRY -> manifest = BackupManifest.fromProperties(readProperties(zip))
                    BackupArchive.SETTINGS_ENTRY -> settings = readProperties(zip)
                    BackupArchive.DATABASE_ENTRY -> {
                        copy(zip, databaseFile, buffer, onBytes)
                        sawDatabase = true
                    }
                    else -> {
                        val fileName = BackupArchive.mediaFileName(name)!!
                        copy(zip, File(mediaDir, fileName), buffer, onBytes)
                        mediaFiles++
                    }
                }
                zip.closeEntry()
            }
            // Drain to the end so the encrypted stream authenticates its final chunk.
            while (input.read(buffer) != -1) Unit
        } catch (e: BackupException) {
            throw e
        } catch (e: ZipException) {
            throw BackupException.Corrupt("archive is malformed", e)
        } catch (e: IOException) {
            val cause = e.cause
            if (cause is BackupException) throw cause
            throw e
        }
        if (input is EncryptedBackupInputStream && !input.isComplete) throw BackupException.Corrupt("file cut short")
        val m = manifest ?: throw BackupException.Corrupt("no manifest")
        if (!sawDatabase) throw BackupException.Corrupt("no database")
        if (mediaFiles != m.mediaCount) throw BackupException.Corrupt("expected ${m.mediaCount} media files, found $mediaFiles")
        return StagedBackup(m, settings, databaseFile, mediaDir, mediaFiles)
    }

    /**
     * Unpacks one version of a folder backup into [stagingDir]: everything but the media, which the caller adds
     * from the shared files the index names.
     */
    fun extractVersion(input: InputStream, stagingDir: File, onBytes: (Long) -> Unit = {}): Pair<StagedBackup, List<BackupFileRef>> {
        val mediaDir = File(stagingDir, "media").apply { mkdirs() }
        val databaseFile = File(stagingDir, "kist.db")
        var manifest: BackupManifest? = null
        var files: List<BackupFileRef>? = null
        var settings = Properties()
        var sawDatabase = false
        readingArchive {
            val zip = ZipInputStream(input)
            val buffer = ByteArray(64 * 1024)
            while (true) {
                when ((zip.nextEntry ?: break).name) {
                    BackupArchive.MANIFEST_ENTRY -> manifest = BackupManifest.fromProperties(readProperties(zip))
                    BackupArchive.FILE_INDEX_ENTRY -> files = BackupFileRef.decode(readBytes(zip, MAX_INDEX_BYTES))
                    BackupArchive.SETTINGS_ENTRY -> settings = readProperties(zip)
                    BackupArchive.DATABASE_ENTRY -> {
                        copy(zip, databaseFile, buffer, onBytes)
                        sawDatabase = true
                    }
                    else -> throw BackupException.Corrupt("unexpected entry")
                }
                zip.closeEntry()
            }
            while (input.read(buffer) != -1) Unit
        }
        val m = manifest ?: throw BackupException.Corrupt("no manifest")
        val index = files ?: throw BackupException.Corrupt("no file list")
        if (!sawDatabase) throw BackupException.Corrupt("no database")
        return StagedBackup(m, settings, databaseFile, mediaDir, index.size) to index
    }

    /** Only the manifest and file list, which lead every version, so listing versions never reads a whole one. */
    fun readVersionHead(input: InputStream): Pair<BackupManifest, List<BackupFileRef>> = readingArchive {
        val zip = ZipInputStream(input)
        if (zip.nextEntry?.name != BackupArchive.MANIFEST_ENTRY) throw BackupException.Corrupt("no manifest")
        val manifest = BackupManifest.fromProperties(readProperties(zip))
        if (zip.nextEntry?.name != BackupArchive.FILE_INDEX_ENTRY) throw BackupException.Corrupt("no file list")
        manifest to BackupFileRef.decode(readBytes(zip, MAX_INDEX_BYTES))
    }

    private inline fun <T> readingArchive(block: () -> T): T = try {
        block()
    } catch (e: ZipException) {
        throw BackupException.Corrupt("archive is malformed", e)
    }

    private fun readProperties(zip: ZipInputStream): Properties =
        Properties().apply { load(ByteArrayInputStream(readBytes(zip, MAX_PROPERTIES_BYTES))) }

    private fun readBytes(zip: ZipInputStream, limit: Int): ByteArray {
        // Not readNBytes: that is API 33+ on Android.
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(4096)
        while (true) {
            val n = zip.read(chunk)
            if (n == -1) break
            out.write(chunk, 0, n)
            if (out.size() > limit) throw BackupException.Corrupt("entry too large")
        }
        return out.toByteArray()
    }

    private fun copy(zip: ZipInputStream, target: File, buffer: ByteArray, onBytes: (Long) -> Unit) {
        target.outputStream().use { out ->
            while (true) {
                val n = zip.read(buffer)
                if (n == -1) break
                out.write(buffer, 0, n)
                onBytes(n.toLong())
            }
        }
    }

    private const val MAX_PROPERTIES_BYTES = 64 * 1024
    private const val MAX_INDEX_BYTES = 64 * 1024 * 1024
}
