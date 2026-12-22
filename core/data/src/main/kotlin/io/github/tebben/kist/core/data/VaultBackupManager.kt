package io.github.tebben.kist.core.data

import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import androidx.work.WorkManager
import io.github.tebben.kist.core.engine.backup.BackupArchiveReader
import io.github.tebben.kist.core.engine.backup.BackupArchiveWriter
import io.github.tebben.kist.core.engine.backup.BackupCrypto
import io.github.tebben.kist.core.engine.backup.BackupException
import io.github.tebben.kist.core.engine.backup.BackupManifest
import io.github.tebben.kist.core.engine.backup.EncryptedBackupInputStream
import io.github.tebben.kist.core.engine.backup.EncryptedBackupOutputStream
import io.github.tebben.kist.core.engine.backup.StagedBackup
import io.github.tebben.kist.core.model.KistClock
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

/** Where an export or restore is, for the Settings **Backup** card. */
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
 * Encrypted export and restore of the whole vault (roadmap 4.2, ADR 0014): a consistent SQLite snapshot,
 * every file in `filesDir/media/`, and a short allowlist of settings, sealed with a passphrase. Everything the
 * database holds travels as is, location and place data included, and photos keep their EXIF.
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
        onProgress: (BackupProgress) -> Unit = {}
    ): ExportResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            withSnapshot(onProgress) { snapshot ->
                val total = snapshot.database.length() + snapshot.manifest.mediaBytes
                var done = 0L
                val tick: (Long) -> Unit = { n ->
                    done += n
                    onProgress(BackupProgress.Copying(done, total))
                }

                onProgress(BackupProgress.DerivingKey)
                val counting = CountingOutputStream(out)
                val encrypted = EncryptedBackupOutputStream.open(counting, passphrase, iterations = iterations)
                BackupArchiveWriter(encrypted).use { writer ->
                    writer.writeManifest(snapshot.manifest)
                    writer.writeSettings(snapshot.settings)
                    writer.writeDatabase(snapshot.database, tick)
                    snapshot.media.forEach { writer.writeMedia(it, tick) }
                }
                ExportResult(snapshot.manifest, counting.count)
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
            onProgress(BackupProgress.DerivingKey)
            stage(onProgress) { dir ->
                input.use { raw ->
                    val counting = CountingInputStream(raw)
                    EncryptedBackupInputStream.open(counting, passphrase).use { decrypted ->
                        BackupArchiveReader.extract(decrypted, dir) {
                            onProgress(BackupProgress.Copying(counting.count, totalBytes ?: -1L))
                        }
                    }
                }
            }
        }
    }

    /** Runs [block] with no other backup, restore or automatic backup at work ([FolderBackupManager] shares this lock). */
    internal suspend fun <T> exclusive(block: suspend () -> T): T = mutex.withLock { withContext(Dispatchers.IO) { block() } }

    /** Lets [fill] unpack a backup into the staging folder, then checks it. Call with the lock held. */
    internal suspend fun stage(onProgress: (BackupProgress) -> Unit, fill: suspend (File) -> StagedBackup): RestorePreview {
        stagingDir.deleteRecursively()
        stagingDir.mkdirs()
        try {
            val staged = fill(stagingDir)
            onProgress(BackupProgress.Checking)
            val missing = checkStagedDatabase(staged)
            val current = runCatching { readDatabaseFacts(dbHelper.readableDatabase).second }.getOrDefault(0)
            return RestorePreview(staged.manifest, current, missing, staged)
        } catch (e: Throwable) {
            stagingDir.deleteRecursively()
            throw e
        }
    }

    /** What one backup is made from; [settings] and [manifest] describe the same moment as [database]. */
    internal class VaultSnapshot(val database: File, val media: List<File>, val settings: Properties, val manifest: BackupManifest)

    /**
     * Snapshots the vault into the cache for the length of [block]. The media is listed after the database, so every
     * file the snapshot names is in the list. Call with the lock held.
     */
    internal suspend fun <T> withSnapshot(onProgress: (BackupProgress) -> Unit, block: suspend (VaultSnapshot) -> T): T {
        snapshotDir.deleteRecursively()
        snapshotDir.mkdirs()
        try {
            onProgress(BackupProgress.Snapshotting)
            val database = snapshotDatabase(File(snapshotDir, KistDatabaseHelper.DATABASE_NAME))
            val (dbVersion, memoryCount) = readDatabaseFacts(database)
            val media = mediaDir.listFiles()?.filter { it.isFile }?.sortedBy { it.name }.orEmpty()
            val manifest = BackupManifest(
                createdAtIso = KistClock.now().withNano(0).toString(),
                sourceAppId = appContext.packageName,
                sourceAppVersion = appVersion,
                databaseVersion = dbVersion,
                memoryCount = memoryCount,
                mediaCount = media.size,
                mediaBytes = media.sumOf { it.length() }
            )
            return block(VaultSnapshot(database, media, readSettings(), manifest))
        } finally {
            snapshotDir.deleteRecursively()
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
            // Every other thread's database request waits until the restored file is in place and has opened once.
            dbHelper.withDatabaseSwap {
                val moved = mutableListOf<Pair<File, File>>()
                var placing = false
                try {
                    liveDbFiles().forEach { moveAside(it, File(previousDir, it.name), moved) }
                    moveAside(mediaDir, File(previousDir, MediaStoreManager.MEDIA_DIR_NAME), moved)
                    beforePlacingForTest?.invoke()

                    placing = true
                    val dbFile = liveDbFile()
                    dbFile.parentFile?.mkdirs()
                    if (!staged.databaseFile.renameTo(dbFile)) throw IOException("could not place restored database")
                    if (!moveDirectory(staged.mediaDir, mediaDir)) throw IOException("could not place restored media")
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
            // Same hold as commitRestore: nothing may open the database while it is moved back.
            if (!dbHelper.withDatabaseSwap { rollBackInterruptedSwap() }) return
        }
        previousDir.deleteRecursively()
        stagingDir.deleteRecursively()
    }

    /** Moves the previous vault back over a half-placed restore. False when media could not be moved back. */
    private fun rollBackInterruptedSwap(): Boolean {
        val previousDb = File(previousDir, KistDatabaseHelper.DATABASE_NAME)
        if (!previousDb.exists()) return true
        liveDbFiles().forEach { it.delete() }
        DB_SUFFIXES.forEach { suffix ->
            File(previousDir, KistDatabaseHelper.DATABASE_NAME + suffix).renameTo(File(liveDbFile().path + suffix))
        }
        val previousMedia = File(previousDir, MediaStoreManager.MEDIA_DIR_NAME)
        if (!previousMedia.exists()) return true
        // Whatever is in media/ now came from the half-placed backup.
        mediaDir.listFiles()?.forEach { it.deleteRecursively() }
        // On failure keep the previous vault on disk rather than lose it; the next start tries again.
        return moveDirectory(previousMedia, mediaDir)
    }

    /**
     * Moves [from] to [to]. A plain rename fails when [to] already exists (for example when something touched
     * the media folder and recreated it), so then the files move one by one. Returns false if any file stayed.
     */
    private fun moveDirectory(from: File, to: File): Boolean {
        if (!to.exists() && from.renameTo(to)) return true
        to.mkdirs()
        var ok = true
        from.listFiles()?.forEach { child ->
            val target = File(to, child.name)
            target.deleteRecursively()
            if (!child.renameTo(target)) ok = false
        }
        if (ok) from.deleteRecursively()
        return ok
    }

    private fun liveDbFile(): File = appContext.getDatabasePath(KistDatabaseHelper.DATABASE_NAME)

    private fun liveDbFiles(): List<File> = DB_SUFFIXES.map { File(liveDbFile().path + it) }.filter { it.exists() }

    private fun moveAside(from: File, to: File, moved: MutableList<Pair<File, File>>) {
        if (!from.exists()) return
        if (!from.renameTo(to)) throw IOException("could not move ${from.name} aside")
        moved += from to to
    }

    /**
     * Stops every worker that reads or writes the vault: enrichment, the AI pass, place naming and the geocoder.
     * A worker that is mid-call when the swap starts waits on [KistDatabaseHelper.withDatabaseSwap] and then sees
     * the restored vault; the app restarts right after a restore anyway.
     */
    private fun cancelBackgroundWork() {
        val work = WorkManager.getInstance(appContext)
        VAULT_WORK_NAMES.forEach(work::cancelUniqueWork)
    }

    /** Test hook: runs after the live vault moved aside and before the backup is placed. */
    @Volatile
    var beforePlacingForTest: (() -> Unit)? = null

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
            // Backups from before v17 have one file per memory, named in the memory itself.
            val media = if (version >= FILE_TABLE_VERSION) {
                "SELECT media_rel_path FROM memory_files"
            } else {
                "SELECT media_rel_path FROM raw_memories WHERE media_rel_path IS NOT NULL AND media_rel_path != ''"
            }
            it.rawQuery(media, null)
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

    /** Settings as `file/key = type:value`, limited to [settingsAllowlist]. */
    private fun readSettings(): Properties {
        val props = Properties()
        settingsAllowlist.forEach { (file, keys) ->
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
            if (key !in settingsAllowlist[file].orEmpty()) return@forEach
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
        /** Schema version that moved media paths to `memory_files` (ADR 0030). */
        private const val FILE_TABLE_VERSION = 17
        const val FILE_EXTENSION = "kistbackup"
        private const val STAGING_DIR = "backup-restore-staging"
        private const val PREVIOUS_DIR = "backup-restore-previous"
        private const val SNAPSHOT_DIR = "backup-snapshot"
        private const val COMMITTED_MARKER = "COMMITTED"

        /**
         * Unique work that touches the database; [cancelBackgroundWork] stops all of it before a restore. Not
         * [FolderBackupWorker]: it waits on the same lock as a restore, and cancelling it would end its schedule.
         */
        val VAULT_WORK_NAMES = listOf(
            EnrichmentWorker.UNIQUE_WORK_NAME,
            HeavyEnrichmentWorker.UNIQUE_WORK_NAME,
            PlaceResolveWorker.UNIQUE_WORK_NAME,
            GeocodeWorker.BACKFILL_WORK_NAME,
            GeocodeWorker.NEW_WORK_NAME
        )

        private val DB_SUFFIXES = listOf("", "-wal", "-shm", "-journal")
    }
}
