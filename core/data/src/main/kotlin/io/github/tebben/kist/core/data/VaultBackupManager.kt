package io.github.tebben.kist.core.data

import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import androidx.work.WorkManager
import io.github.tebben.kist.core.engine.backup.BackupArchiveReader
import io.github.tebben.kist.core.engine.backup.BackupArchiveWriter
import io.github.tebben.kist.core.engine.backup.BackupCrypto
import io.github.tebben.kist.core.engine.backup.BackupException
import io.github.tebben.kist.core.engine.backup.BackupManifest
import io.github.tebben.kist.core.engine.backup.EncryptedBackupInputStream
import io.github.tebben.kist.core.engine.backup.EncryptedBackupOutputStream
import io.github.tebben.kist.core.engine.backup.StagedBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Properties

/** Where an export or restore is, for the Local Engine **Backup** card. */
sealed interface BackupProgress {
    /** Stretching the passphrase into a key (about a second, on purpose). */
    data object DerivingKey : BackupProgress
    data object Snapshotting : BackupProgress
    data class Copying(val doneBytes: Long, val totalBytes: Long) : BackupProgress
    data object Checking : BackupProgress
}

/** A decrypted, checked backup waiting in the staging folder for the user's go-ahead. */
data class RestorePreview(
    val manifest: BackupManifest,
    /** Memories in the vault that the restore would replace. */
    val currentMemoryCount: Int,
    /** Media paths the restored database names that are missing from the backup (0 for a healthy backup). */
    val missingMediaCount: Int,
    internal val staged: StagedBackup
)

data class ExportResult(val manifest: BackupManifest, val bytesWritten: Long)

/**
 * Encrypted export and restore of the whole vault (roadmap 4.2, ADR 0013): a consistent SQLite snapshot,
 * every file in `filesDir/media/`, and a short allowlist of settings, sealed with a passphrase. Location
 * (EXIF place text, location tables, GPS tags in photos) is stripped unless the user includes it.
 *
 * Models are left out (they are large and can be downloaded or imported again), and so are the app-lock
 * setting and the Hugging Face token, which belong to one phone. The live vault is only replaced in
 * [commitRestore], after the backup has been fully decrypted, authenticated and opened as a database; until
 * then a wrong passphrase or a damaged file changes nothing.
 */
class VaultBackupManager(
    context: Context,
    private val dbHelper: KistDatabaseHelper,
    /** SharedPreferences file name → keys that travel with a backup. */
    private val settingsAllowlist: Map<String, Set<String>>,
    /** Location settings (e.g. a home zone): exported only when the user includes location. */
    private val locationSettingsAllowlist: Map<String, Set<String>> = emptyMap(),
    private val appVersion: String,
    private val iterations: Int = BackupCrypto.DEFAULT_ITERATIONS
) {
    private val appContext = context.applicationContext
    private val mutex = Mutex()

    private val filesDir: File get() = appContext.filesDir
    private val mediaDir: File get() = File(filesDir, MediaStoreManager.MEDIA_DIR_NAME)
    private val stagingDir: File get() = File(filesDir, STAGING_DIR)
    private val previousDir: File get() = File(filesDir, PREVIOUS_DIR)
    private val snapshotDir: File get() = File(appContext.cacheDir, SNAPSHOT_DIR)

    /** Default file name offered in the system "save as" screen. */
    fun suggestedFileName(now: LocalDateTime = LocalDateTime.now()): String {
        val stamp = now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm"))
        val flavour = if (appContext.packageName.endsWith(".debug")) "kist-dev" else "kist"
        return "$flavour-backup-$stamp.$FILE_EXTENSION"
    }

    /**
     * Writes an encrypted backup to [out] and closes it. The caller deletes the target document if this throws,
     * so a half-written file is never left looking like a backup.
     */
    suspend fun export(
        out: OutputStream,
        passphrase: CharArray,
        includeLocation: Boolean = false,
        onProgress: (BackupProgress) -> Unit = {}
    ): ExportResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            snapshotDir.deleteRecursively()
            snapshotDir.mkdirs()
            try {
                onProgress(BackupProgress.Snapshotting)
                val snapshot = snapshotDatabase(File(snapshotDir, KistDatabaseHelper.DATABASE_NAME))
                if (!includeLocation) stripLocation(snapshot)
                val (dbVersion, memoryCount) = readDatabaseFacts(snapshot)
                val media = mediaDir.listFiles()?.filter { it.isFile }?.sortedBy { it.name }.orEmpty()
                val manifest = BackupManifest(
                    createdAtIso = LocalDateTime.now().withNano(0).toString(),
                    sourceAppId = appContext.packageName,
                    sourceAppVersion = appVersion,
                    databaseVersion = dbVersion,
                    memoryCount = memoryCount,
                    mediaCount = media.size,
                    mediaBytes = media.sumOf { it.length() },
                    locationIncluded = includeLocation
                )
                val total = snapshot.length() + manifest.mediaBytes
                var done = 0L
                val tick: (Long) -> Unit = { n ->
                    done += n
                    onProgress(BackupProgress.Copying(done, total))
                }

                onProgress(BackupProgress.DerivingKey)
                val counting = CountingOutputStream(out)
                val encrypted = EncryptedBackupOutputStream.open(counting, passphrase, iterations = iterations)
                BackupArchiveWriter(encrypted).use { writer ->
                    writer.writeManifest(manifest)
                    writer.writeSettings(readSettings(includeLocation))
                    writer.writeDatabase(snapshot, tick)
                    media.forEach { file ->
                        if (includeLocation) {
                            writer.writeMedia(file, onBytes = tick)
                        } else {
                            val copy = withoutGpsExif(file)
                            try {
                                writer.writeMedia(copy, name = file.name) { tick(it) }
                            } finally {
                                if (copy != file) copy.delete()
                            }
                        }
                    }
                }
                ExportResult(manifest, counting.count)
            } finally {
                snapshotDir.deleteRecursively()
            }
        }
    }

    /**
     * Decrypts [input] into a staging folder and checks it: passphrase, every chunk's integrity, archive layout,
     * database integrity and schema version. Throws [BackupException] with a user-facing message; the live vault
     * is never touched here.
     */
    suspend fun prepareRestore(
        input: InputStream,
        passphrase: CharArray,
        totalBytes: Long?,
        onProgress: (BackupProgress) -> Unit = {}
    ): RestorePreview = mutex.withLock {
        withContext(Dispatchers.IO) {
            stagingDir.deleteRecursively()
            stagingDir.mkdirs()
            try {
                onProgress(BackupProgress.DerivingKey)
                val staged = input.use { raw ->
                    val counting = CountingInputStream(raw)
                    EncryptedBackupInputStream.open(counting, passphrase).use { decrypted ->
                        BackupArchiveReader.extract(decrypted, stagingDir) {
                            onProgress(BackupProgress.Copying(counting.count, totalBytes ?: -1L))
                        }
                    }
                }
                onProgress(BackupProgress.Checking)
                val missing = checkStagedDatabase(staged)
                val current = runCatching { readDatabaseFacts(dbHelper.readableDatabase).second }.getOrDefault(0)
                RestorePreview(staged.manifest, current, missing, staged)
            } catch (e: Throwable) {
                stagingDir.deleteRecursively()
                throw e
            }
        }
    }

    /** Drops a prepared restore the user cancelled. */
    suspend fun discardRestore() = mutex.withLock {
        withContext(Dispatchers.IO) { stagingDir.deleteRecursively() }
    }

    /**
     * Swaps the staged vault in: the current database and media move aside, the backup moves in, the new
     * database is opened once (running any schema upgrade), and only then is the old vault deleted. Any failure
     * moves the old vault back. The app must restart afterwards so no screen keeps showing the old vault.
     */
    suspend fun commitRestore(preview: RestorePreview) = mutex.withLock {
        withContext(Dispatchers.IO) {
            val staged = preview.staged
            check(staged.databaseFile.exists()) { "restore was not prepared" }
            cancelBackgroundWork()

            previousDir.deleteRecursively()
            previousDir.mkdirs()
            dbHelper.close()
            val moved = mutableListOf<Pair<File, File>>()
            var placing = false
            try {
                liveDbFiles().forEach { moveAside(it, File(previousDir, it.name), moved) }
                moveAside(mediaDir, File(previousDir, MediaStoreManager.MEDIA_DIR_NAME), moved)

                placing = true
                val dbFile = liveDbFile()
                dbFile.parentFile?.mkdirs()
                if (!staged.databaseFile.renameTo(dbFile)) throw IOException("could not place restored database")
                if (!staged.mediaDir.renameTo(mediaDir)) throw IOException("could not place restored media")
                // Opens the restored database once: runs onUpgrade for an older backup and proves it opens.
                dbHelper.writableDatabase
                dbHelper.close()
                File(previousDir, COMMITTED_MARKER).createNewFile()
            } catch (e: Throwable) {
                dbHelper.close()
                // Roll back: drop whatever was placed and move the previous vault back where it was.
                if (placing) {
                    liveDbFiles().forEach { it.delete() }
                    mediaDir.deleteRecursively()
                }
                moved.asReversed().forEach { (original, aside) -> aside.renameTo(original) }
                previousDir.deleteRecursively()
                throw e
            }
            applySettings(staged.settings)
            previousDir.deleteRecursively()
            stagingDir.deleteRecursively()
        }
    }

    /**
     * Leftovers of an interrupted export or restore; call once at start-up before the database is opened.
     * A restore that died mid-swap (no commit marker) is rolled back to the previous vault.
     */
    fun cleanUpLeftovers() {
        snapshotDir.deleteRecursively()
        if (previousDir.exists() && !File(previousDir, COMMITTED_MARKER).exists()) {
            val previousDb = File(previousDir, KistDatabaseHelper.DATABASE_NAME)
            if (previousDb.exists()) {
                liveDbFiles().forEach { it.delete() }
                DB_SUFFIXES.forEach { suffix ->
                    File(previousDir, KistDatabaseHelper.DATABASE_NAME + suffix).renameTo(File(liveDbFile().path + suffix))
                }
                val previousMedia = File(previousDir, MediaStoreManager.MEDIA_DIR_NAME)
                if (previousMedia.exists()) {
                    mediaDir.deleteRecursively()
                    previousMedia.renameTo(mediaDir)
                }
            }
        }
        previousDir.deleteRecursively()
        stagingDir.deleteRecursively()
    }

    private fun liveDbFile(): File = appContext.getDatabasePath(KistDatabaseHelper.DATABASE_NAME)

    private fun liveDbFiles(): List<File> = DB_SUFFIXES.map { File(liveDbFile().path + it) }.filter { it.exists() }

    private fun moveAside(from: File, to: File, moved: MutableList<Pair<File, File>>) {
        if (!from.exists()) return
        if (!from.renameTo(to)) throw IOException("could not move ${from.name} aside")
        moved += from to to
    }

    private fun cancelBackgroundWork() {
        val work = WorkManager.getInstance(appContext)
        work.cancelUniqueWork(EnrichmentWorker.UNIQUE_WORK_NAME)
        work.cancelUniqueWork(HeavyEnrichmentWorker.UNIQUE_WORK_NAME)
    }

    /**
     * A consistent single-file copy of the live database. `VACUUM INTO` (SQLite 3.27, Android 11+) does this in
     * one statement; on Android 10 the main file and its WAL are copied under a write lock and folded together.
     */
    private fun snapshotDatabase(target: File): File {
        val db = dbHelper.writableDatabase
        target.delete()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            db.execSQL("VACUUM INTO ?", arrayOf(target.path))
        } else {
            val live = File(db.path)
            val wal = File(live.path + "-wal")
            db.beginTransaction() // BEGIN EXCLUSIVE on Android: no writer can change the files while copying.
            try {
                live.copyTo(target, overwrite = true)
                if (wal.exists()) wal.copyTo(File(target.path + "-wal"), overwrite = true)
            } finally {
                db.endTransaction()
            }
            // Opening the copy replays its WAL; checkpoint + DELETE journal folds it into one file.
            SQLiteDatabase.openDatabase(target.path, null, SQLiteDatabase.OPEN_READWRITE).use { copy ->
                copy.rawQuery("PRAGMA journal_mode=DELETE", null).use { it.moveToFirst() }
            }
            File(target.path + "-wal").delete()
            File(target.path + "-shm").delete()
        }
        return target
    }

    /**
     * Removes location from the snapshot copy (never the live vault): the EXIF place text, its FTS column,
     * and every [LOCATION_TABLES] table. FTS `optimize` and `VACUUM` rewrite the file so the old values do not
     * linger in deleted index segments or free pages. AI summaries and embeddings that mention a place by name
     * are left as they are.
     */
    private fun stripLocation(snapshot: File) {
        SQLiteDatabase.openDatabase(snapshot.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            val tables = db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { c ->
                buildSet { while (c.moveToNext()) add(c.getString(0)) }
            }
            db.beginTransaction()
            try {
                db.execSQL("UPDATE raw_memories SET exif_location = NULL")
                if ("memory_fts" in tables) db.execSQL("UPDATE memory_fts SET exif_location = ''")
                LOCATION_TABLES.filter { it in tables }.forEach { db.execSQL("DELETE FROM $it") }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            if ("memory_fts" in tables) db.execSQL("INSERT INTO memory_fts(memory_fts) VALUES('optimize')")
            db.execSQL("VACUUM")
        }
        File(snapshot.path + "-wal").delete()
        File(snapshot.path + "-shm").delete()
    }

    /**
     * A temporary copy of [file] without GPS EXIF tags, or [file] itself when it carries none. Throws when a
     * photo has a location that cannot be removed, rather than leak it.
     */
    private fun withoutGpsExif(file: File): File {
        if (file.extension.lowercase() !in EXIF_EXTENSIONS) return file
        val hasGps = runCatching {
            ExifInterface(file).let { it.latLong != null || it.getAttribute(ExifInterface.TAG_GPS_LATITUDE) != null }
        }.getOrDefault(false)
        if (!hasGps) return file
        val copy = File(snapshotDir, "media-" + file.name)
        file.copyTo(copy, overwrite = true)
        try {
            val exif = ExifInterface(copy)
            GPS_TAGS.forEach { exif.setAttribute(it, null) }
            exif.saveAttributes()
            check(ExifInterface(copy).latLong == null)
        } catch (e: Exception) {
            copy.delete()
            throw IOException("could not remove the location from ${file.name}; export with location included instead", e)
        }
        return copy
    }

    /**
     * Opens the staged copy and checks it; returns how many media files it names but lacks. Read-write because
     * SQLite's check of the FTS4 index needs it; this is the throwaway staging copy, never the live vault.
     */
    private fun checkStagedDatabase(staged: StagedBackup): Int {
        val db = try {
            SQLiteDatabase.openDatabase(staged.databaseFile.path, null, SQLiteDatabase.OPEN_READWRITE)
        } catch (e: Exception) {
            throw BackupException.Corrupt("database does not open", e)
        }
        db.use {
            val check = runCatching {
                it.rawQuery("PRAGMA quick_check", null).use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }
            if (check.getOrNull() != "ok") {
                throw BackupException.Corrupt("database failed its integrity check")
            }
            val (version, _) = try {
                readDatabaseFacts(it)
            } catch (e: Exception) {
                throw BackupException.Corrupt("database has no memories table", e)
            }
            if (version > KistDatabaseHelper.DATABASE_VERSION) {
                throw BackupException.UnsupportedVersion(version)
            }
            if (version < 1) throw BackupException.Corrupt("database has no schema version")
            var missing = 0
            it.rawQuery("SELECT media_rel_path FROM raw_memories WHERE media_rel_path IS NOT NULL AND media_rel_path != ''", null)
                .use { c ->
                    while (c.moveToNext()) {
                        val name = c.getString(0).removePrefix(MediaStoreManager.MEDIA_DIR_NAME + "/")
                        if (!File(staged.mediaDir, name).isFile) missing++
                    }
                }
            return missing
        }
    }

    private fun readDatabaseFacts(file: File): Pair<Int, Int> =
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { readDatabaseFacts(it) }

    private fun readDatabaseFacts(db: SQLiteDatabase): Pair<Int, Int> {
        val version = db.rawQuery("PRAGMA user_version", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        val count = db.rawQuery("SELECT COUNT(*) FROM raw_memories", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        return version to count
    }

    /** Settings as `file/key = type:value`, limited to the allowlists. */
    private fun readSettings(includeLocation: Boolean): Properties {
        val props = Properties()
        val lists = if (includeLocation) listOf(settingsAllowlist, locationSettingsAllowlist) else listOf(settingsAllowlist)
        lists.flatMap { it.entries }.forEach { (file, keys) ->
            val prefs = appContext.getSharedPreferences(file, Context.MODE_PRIVATE)
            keys.forEach { key ->
                when (val value = prefs.all[key]) {
                    is String -> props.setProperty("$file/$key", "s:$value")
                    is Boolean -> props.setProperty("$file/$key", "b:$value")
                    is Int -> props.setProperty("$file/$key", "i:$value")
                    is Long -> props.setProperty("$file/$key", "l:$value")
                    else -> Unit
                }
            }
        }
        return props
    }

    /** Writes back only allowlisted keys; anything else in the backup is ignored. */
    private fun applySettings(props: Properties) {
        val editors = mutableMapOf<String, SharedPreferences.Editor>()
        props.stringPropertyNames().forEach { name ->
            val file = name.substringBefore('/', "")
            val key = name.substringAfter('/', "")
            if (key !in settingsAllowlist[file].orEmpty() && key !in locationSettingsAllowlist[file].orEmpty()) return@forEach
            val raw = props.getProperty(name)
            val editor = editors.getOrPut(file) { appContext.getSharedPreferences(file, Context.MODE_PRIVATE).edit() }
            val value = raw.substring(2)
            when (raw.take(2)) {
                "s:" -> editor.putString(key, value)
                "b:" -> value.toBooleanStrictOrNull()?.let { editor.putBoolean(key, it) }
                "i:" -> value.toIntOrNull()?.let { editor.putInt(key, it) }
                "l:" -> value.toLongOrNull()?.let { editor.putLong(key, it) }
            }
        }
        editors.values.forEach { it.commit() }
    }

    private class CountingOutputStream(private val out: OutputStream) : OutputStream() {
        var count = 0L
            private set

        override fun write(b: Int) {
            out.write(b)
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            count += len
        }

        override fun flush() = out.flush()
        override fun close() = out.close()
    }

    private class CountingInputStream(private val input: InputStream) : InputStream() {
        var count = 0L
            private set

        override fun read(): Int = input.read().also { if (it != -1) count++ }

        override fun read(b: ByteArray, off: Int, len: Int): Int =
            input.read(b, off, len).also { if (it > 0) count += it }

        override fun close() = input.close()
    }

    companion object {
        const val FILE_EXTENSION = "kistbackup"
        private const val STAGING_DIR = "backup-restore-staging"
        private const val PREVIOUS_DIR = "backup-restore-previous"
        private const val SNAPSHOT_DIR = "backup-snapshot"
        private const val COMMITTED_MARKER = "COMMITTED"

        /** Tables holding coordinates or place names, emptied when a backup leaves location out. */
        val LOCATION_TABLES: List<String> = listOf("memory_places", "memory_locations", "known_places")

        private val EXIF_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")

        private val GPS_TAGS = listOf(
            ExifInterface.TAG_GPS_VERSION_ID,
            ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_GPS_ALTITUDE,
            ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
            ExifInterface.TAG_GPS_SATELLITES, ExifInterface.TAG_GPS_STATUS, ExifInterface.TAG_GPS_MEASURE_MODE,
            ExifInterface.TAG_GPS_DOP, ExifInterface.TAG_GPS_SPEED_REF, ExifInterface.TAG_GPS_SPEED,
            ExifInterface.TAG_GPS_TRACK_REF, ExifInterface.TAG_GPS_TRACK,
            ExifInterface.TAG_GPS_IMG_DIRECTION_REF, ExifInterface.TAG_GPS_IMG_DIRECTION,
            ExifInterface.TAG_GPS_MAP_DATUM,
            ExifInterface.TAG_GPS_DEST_LATITUDE_REF, ExifInterface.TAG_GPS_DEST_LATITUDE,
            ExifInterface.TAG_GPS_DEST_LONGITUDE_REF, ExifInterface.TAG_GPS_DEST_LONGITUDE,
            ExifInterface.TAG_GPS_DEST_BEARING_REF, ExifInterface.TAG_GPS_DEST_BEARING,
            ExifInterface.TAG_GPS_DEST_DISTANCE_REF, ExifInterface.TAG_GPS_DEST_DISTANCE,
            ExifInterface.TAG_GPS_PROCESSING_METHOD, ExifInterface.TAG_GPS_AREA_INFORMATION,
            ExifInterface.TAG_GPS_DIFFERENTIAL, ExifInterface.TAG_GPS_H_POSITIONING_ERROR
        )
        private val DB_SUFFIXES = listOf("", "-wal", "-shm", "-journal")
    }
}
