package io.github.tebben.kist.core.data

import android.content.Context
import io.github.tebben.kist.core.engine.backup.BackupArchive
import io.github.tebben.kist.core.engine.backup.BackupArchiveReader
import io.github.tebben.kist.core.engine.backup.BackupArchiveWriter
import io.github.tebben.kist.core.engine.backup.BackupCrypto
import io.github.tebben.kist.core.engine.backup.BackupException
import io.github.tebben.kist.core.engine.backup.BackupFileRef
import io.github.tebben.kist.core.engine.backup.BackupManifest
import io.github.tebben.kist.core.engine.backup.EncryptedBackupInputStream
import io.github.tebben.kist.core.engine.backup.EncryptedBackupOutputStream
import io.github.tebben.kist.core.engine.backup.FolderBackup
import io.github.tebben.kist.core.engine.backup.FolderBackupRetention
import io.github.tebben.kist.core.engine.backup.FolderBackupVersion
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.data.drive.DriveFull
import io.github.tebben.kist.core.data.drive.DriveSignedOut
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.util.Properties

/** How a run of the backup ended. */
data class FolderBackupResult(
    /** False when nothing changed since the newest version, or the vault is empty. */
    val versionWritten: Boolean,
    val newFiles: Int,
    val memoryCount: Int,
    val fileCount: Int
)

/** A run that is going on now. */
data class RunningBackup(val byHand: Boolean, val progress: BackupProgress)

/**
 * The backup to Google Drive (ADR 0031): a folder with each photo and file encrypted once, plus one small encrypted
 * version per run holding the database, the settings and the list of files. The layout is in [FolderBackup].
 *
 * A run writes the missing files first and the version last, so a version always finds its files, and a run that was
 * stopped goes on where it was. Shares [VaultBackupManager]'s lock: a run by hand, the daily one, an export and a
 * restore never overlap. Only files with Kist's own names are ever deleted; anything else in the folder is left alone.
 */
class FolderBackupManager(
    context: Context,
    private val vault: VaultBackupManager,
    private val store: FolderBackupStore,
    private val iterations: Int = BackupCrypto.DEFAULT_ITERATIONS,
    /** The place Kist makes its own folder in. */
    private val openRoot: () -> BackupFolder
) {
    private val appContext = context.applicationContext
    private val versionFile: File get() = File(appContext.cacheDir, "folder-backup-version")

    /** Kist and Kist Dev can share one Google account. */
    val folderName: String = if (appContext.packageName.endsWith(".debug")) "Kist Dev backup" else "Kist backup"

    val status: StateFlow<FolderBackupStatus?> get() = store.status
    private val _running = MutableStateFlow<RunningBackup?>(null)
    val running: StateFlow<RunningBackup?> = _running.asStateFlow()

    /** True when there already is a backup, for example of an old phone; it then keeps its passphrase. */
    suspend fun hasBackup(): Boolean = vault.exclusive { openRoot().folder(folderName, create = false)?.isBackup() ?: false }

    /**
     * Connects this phone to the backup. One that is already there is carried on with, and [passphrase] must be the
     * one it was made with ([BackupException.WrongPassphrase]).
     */
    suspend fun setUp(passphrase: CharArray) = vault.exclusive {
        val folder = kistFolder()
        val existing = if (folder.isBackup()) folder.readKeyFile() else null
        val key = existing?.let { FolderBackup.openKey(it, passphrase) } ?: FolderBackup.newFolderKey()
        val sealed = existing ?: FolderBackup.sealKey(key, passphrase, iterations).also { folder.write(FolderBackup.KEY_FILE, it) }
        store.save(FolderBackupStore.Setup(key, sealed))
        refreshHistory(folder, key)
    }

    /** Forgets the key. The backup stays where it is, and opens with its passphrase. */
    suspend fun disconnect() = vault.exclusive { store.clear() }

    /** Backs up what is new. How it went is kept in [status] too. */
    suspend fun run(byHand: Boolean): FolderBackupResult = vault.exclusive {
        val onProgress: (BackupProgress) -> Unit = { _running.value = RunningBackup(byHand, it) }
        try {
            onProgress(BackupProgress.Snapshotting)
            val setup = readSetup()
            val folder = kistFolder()
            folder.checkKey(setup)
            val result = vault.withSnapshot(onProgress) { backUp(folder, setup.folderKey, it, byHand, onProgress) }
            refreshHistory(folder, setup.folderKey, listOfNotNull(store.lastVersionName.takeIf { result.versionWritten }))
            store.finished(KistClock.now().withNano(0).toString())
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            store.failed(problemText(e), signedOut = e is DriveSignedOut)
            throw e
        } finally {
            _running.value = null
        }
    }

    /** Looks again at which versions there are. */
    suspend fun refresh() = vault.exclusive { refreshHistory(kistFolder(), readSetup().folderKey) }

    /** Deletes one version, and the files only it needed. */
    suspend fun delete(versionName: String) = vault.exclusive {
        val key = readSetup().folderKey
        val folder = kistFolder()
        folder.list()
        folder.delete(versionName)
        // The versions this phone knows count too, in case Drive's list lags behind.
        val known = store.status.value?.history.orEmpty().mapNotNull { FolderBackup.parseVersion(it.name) }
        val kept = (folder.completeVersions() + known).distinct().filter { it.name != versionName }
        folder.folder(FolderBackup.FILES_FOLDER, create = false)?.let { deleteUnused(folder, it, key, kept) }
        refreshHistory(folder, key)
    }

    private fun kistFolder(): BackupFolder = openRoot().folder(folderName, create = true) ?: throw BackupFolderUnreachable()

    /** Reads only the versions this phone has not seen before; the rest it still knows. */
    private fun refreshHistory(folder: BackupFolder, key: ByteArray, written: List<String> = emptyList()) {
        val known = store.status.value?.history.orEmpty().associateBy { it.name }
        store.setHistory(
            (folder.completeVersions() + written.mapNotNull(FolderBackup::parseVersion)).distinct().sortedByDescending { it.at }.mapNotNull { version ->
                known[version.name] ?: try {
                    val manifest = folder.readHead(version.name, key).first
                    BackupHistoryEntry(
                        name = version.name,
                        atIso = manifest.createdAtIso,
                        byHand = version.byHand,
                        memoryCount = manifest.memoryCount,
                        fileCount = manifest.mediaCount,
                        newFiles = manifest.newFiles,
                        newBytes = manifest.newBytes + version.bytes
                    )
                } catch (_: BackupException) {
                    null // A damaged version must not hide the good ones.
                }
            }
        )
    }

    private fun readSetup(): FolderBackupStore.Setup = try {
        store.setup() ?: throw IOException("the backup is not connected")
    } catch (e: GeneralSecurityException) {
        throw BackupKeyLost(e)
    }

    private suspend fun backUp(
        folder: BackupFolder,
        key: ByteArray,
        snapshot: VaultBackupManager.VaultSnapshot,
        byHand: Boolean,
        onProgress: (BackupProgress) -> Unit
    ): FolderBackupResult {
        val memories = snapshot.manifest.memoryCount
        // An empty vault is a new or reset phone; its versions would push the real ones out.
        if (memories == 0) return FolderBackupResult(versionWritten = false, newFiles = 0, memoryCount = 0, fileCount = 0)

        val filesFolder = folder.folder(FolderBackup.FILES_FOLDER, create = true) ?: throw BackupFolderUnreachable()
        val stored = filesFolder.list().associateBy { it.name }
        val media = snapshot.media
            .filter { BackupArchive.mediaFileName(BackupArchive.MEDIA_PREFIX + it.name) != null }
            .map { it to BackupFileRef(it.name, it.length()) }
        val (present, missing) = media.partition { (_, ref) -> filesFolder.isWhole(stored[FolderBackup.storedName(key, ref)], ref) }

        var done = 0L
        val total = missing.sumOf { it.second.size } + snapshot.database.length()
        val tick: (Long) -> Unit = { n ->
            done += n
            onProgress(BackupProgress.Copying(done, total))
        }
        val written = missing.filter { (file, ref) -> filesFolder.store(key, file, ref, tick) }
        val refs = (present + written).map { it.second }.sortedBy { it.name }

        val fingerprint = fingerprint(snapshot.database, snapshot.settings, refs)
        val versions = folder.completeVersions()
        val newest = versions.firstOrNull { it.name == store.lastVersionName }
        // A version made by hand is kept for good, so an automatic one that will be cleared does not stand in for it.
        val unchanged = fingerprint == store.lastFingerprint && newest != null && (newest.byHand || !byHand)
        if (!unchanged) {
            val (newFiles, newBytes) = store.newFiles
            val manifest = snapshot.manifest.copy(
                mediaCount = refs.size, mediaBytes = refs.sumOf { it.size }, newFiles = newFiles, newBytes = newBytes
            )
            val version = folder.writeVersion(key, manifest, snapshot, refs, versions, byHand, tick)
            store.versionWritten(version.name, fingerprint)
            prune(folder, filesFolder, key, version)
        }
        return FolderBackupResult(!unchanged, written.size, memories, refs.size)
    }

    /** Encrypts one file into the folder. False when it changed or went away meanwhile; the next run sees it again. */
    private suspend fun BackupFolder.store(key: ByteArray, file: File, ref: BackupFileRef, tick: (Long) -> Unit): Boolean {
        val name = FolderBackup.storedName(key, ref)
        val input = try {
            file.inputStream()
        } catch (_: FileNotFoundException) {
            return false
        }
        val copied = input.use {
            writing(name) { out ->
                // Closed only when all went well: closing is what makes it a file.
                val sealed = EncryptedBackupOutputStream.openWithFolderKey(out, key, name)
                it.copyActive(sealed, tick).also { sealed.close() }
            }
        }
        if (copied != ref.size) {
            delete(name)
            return false
        }
        store.fileStored(ref.size)
        return true
    }

    private suspend fun BackupFolder.writeVersion(
        key: ByteArray,
        manifest: BackupManifest,
        snapshot: VaultBackupManager.VaultSnapshot,
        refs: List<BackupFileRef>,
        existing: List<FolderBackupVersion>,
        byHand: Boolean,
        tick: (Long) -> Unit
    ): FolderBackupVersion {
        // Made on the phone first: its size goes in its name.
        val local = versionFile
        try {
            BackupArchiveWriter(EncryptedBackupOutputStream.openWithFolderKey(local.outputStream(), key, FolderBackup.VERSION_CONTEXT)).use {
                it.writeManifest(manifest)
                it.writeFileIndex(refs)
                it.writeSettings(snapshot.settings)
                it.writeDatabase(snapshot.database, tick)
            }
            var at = KistClock.now().withNano(0)
            while (existing.any { it.at == at }) at = at.plusSeconds(1)
            val name = FolderBackup.versionName(at, local.length(), byHand)
            local.inputStream().use { input -> writing(name) { out -> input.copyActive(out).also { out.close() } } }
            return FolderBackupVersion(name, at, local.length(), byHand)
        } finally {
            local.delete()
        }
    }

    /**
     * Deletes versions past their time and what only they needed. Best effort: the new version is already safe, so a
     * failure here is left for a later run.
     */
    private suspend fun prune(folder: BackupFolder, filesFolder: BackupFolder, key: ByteArray, written: FolderBackupVersion) {
        try {
            val entries = folder.list()
            // Drive's list can lag behind, and a version that is overlooked would lose its files.
            val kept = FolderBackupRetention.keep((entries.mapNotNull { it.completeVersion() } + written).distinct())
            val keptNames = kept.mapTo(HashSet()) { it.name }
            val old = entries.filter { FolderBackup.parseVersion(it.name) != null && it.name !in keptNames }
            if (old.isEmpty()) return
            old.forEach { folder.delete(it.name) }
            deleteUnused(folder, filesFolder, key, kept)
        } catch (_: IOException) {
        }
    }

    /** Deletes stored files that none of the [kept] versions needs. When one cannot be read, nothing is deleted. */
    private suspend fun deleteUnused(folder: BackupFolder, filesFolder: BackupFolder, key: ByteArray, kept: Collection<FolderBackupVersion>) {
        val needed = try {
            kept.flatMapTo(HashSet()) { version ->
                currentCoroutineContext().ensureActive()
                folder.readHead(version.name, key).second.map { FolderBackup.storedName(key, it) }
            }
        } catch (_: IOException) {
            return
        } catch (_: BackupException) {
            return
        }
        filesFolder.list().filter { FolderBackup.isStoredName(it.name) && it.name !in needed }.forEach {
            currentCoroutineContext().ensureActive()
            filesFolder.delete(it.name)
        }
    }

    /**
     * Decrypts a version and its files into the staging folder and checks them; [VaultBackupManager.commitRestore]
     * puts it in place. A photo that is missing or damaged is counted in the preview instead of blocking the rest.
     */
    suspend fun prepareRestore(versionName: String, onProgress: (BackupProgress) -> Unit = {}): RestorePreview = vault.exclusive {
        val key = readSetup().folderKey
        val folder = kistFolder()
        vault.stage(onProgress) { dir ->
            var done = 0L
            val (staged, refs) = EncryptedBackupInputStream
                .openWithFolderKey(folder.open(versionName), key, FolderBackup.VERSION_CONTEXT)
                .use { BackupArchiveReader.extractVersion(it, dir) }
            val total = staged.manifest.mediaBytes
            val filesFolder = folder.folder(FolderBackup.FILES_FOLDER, create = false)
            val stored = filesFolder?.list().orEmpty().mapTo(HashSet()) { it.name }
            for (ref in refs) {
                val name = FolderBackup.storedName(key, ref)
                if (filesFolder == null || name !in stored) continue
                val target = File(staged.mediaDir, ref.name)
                try {
                    filesFolder.open(name).use { raw ->
                        EncryptedBackupInputStream.openWithFolderKey(raw, key, name).use { input ->
                            target.outputStream().use { out ->
                                input.copyActive(out) { n ->
                                    done += n
                                    onProgress(BackupProgress.Copying(done, total))
                                }
                            }
                        }
                    }
                } catch (_: BackupException) {
                    target.delete()
                }
            }
            staged
        }
    }

    // --- folder helpers ---

    /** A key file without a version is a set-up that was never finished; it is made anew. */
    private fun BackupFolder.isBackup(): Boolean = holdsKey() && completeVersions().isNotEmpty()

    private fun BackupFolder.holdsKey(): Boolean = list().any { it.name == FolderBackup.KEY_FILE }

    private fun BackupFolder.readKeyFile(): ByteArray = open(FolderBackup.KEY_FILE).use { input ->
        // A few hundred bytes; anything far larger is not a key file.
        val buffer = ByteArray(MAX_KEY_FILE_BYTES)
        var size = 0
        while (size < buffer.size) {
            val n = input.read(buffer, size, buffer.size - size)
            if (n == -1) break
            size += n
        }
        buffer.copyOf(size)
    }

    /** Puts a lost or cut-off key file back; refuses a folder that now belongs to another backup. */
    private suspend fun BackupFolder.checkKey(setup: FolderBackupStore.Setup) {
        val current = if (holdsKey()) readKeyFile() else ByteArray(0)
        if (current.contentEquals(setup.sealedKey)) return
        if (current.size == setup.sealedKey.size) throw BackupFolderTaken()
        write(FolderBackup.KEY_FILE, setup.sealedKey)
    }

    private fun BackupFolder.completeVersions(): List<FolderBackupVersion> = list().mapNotNull { it.completeVersion() }

    private fun BackupFolder.Entry.completeVersion(): FolderBackupVersion? =
        FolderBackup.parseVersion(name)?.takeIf { size == null || size == it.bytes }

    private fun BackupFolder.isWhole(entry: BackupFolder.Entry?, ref: BackupFileRef): Boolean {
        if (entry == null) return false
        val size = entry.size ?: open(entry.name).use { input ->
            val buffer = ByteArray(COPY_BUFFER)
            var count = 0L
            while (true) {
                val n = input.read(buffer)
                if (n == -1) break
                count += n
            }
            count
        }
        return size == EncryptedBackupOutputStream.encryptedSize(ref.size)
    }

    private fun BackupFolder.readHead(name: String, key: ByteArray): Pair<BackupManifest, List<BackupFileRef>> =
        EncryptedBackupInputStream.openWithFolderKey(open(name), key, FolderBackup.VERSION_CONTEXT).use(BackupArchiveReader::readVersionHead)

    private suspend fun BackupFolder.write(name: String, bytes: ByteArray) = writing(name) { out -> out.use { it.write(bytes) } }

    /** Creates [name] and removes it again when [block] fails or is cancelled. [block] closes the stream once all is written. */
    private suspend fun <T> BackupFolder.writing(name: String, block: suspend (OutputStream) -> T): T {
        val out = create(name)
        try {
            return block(out)
        } catch (e: Throwable) {
            if (out is AbortableOutput) out.abort() else runCatching { out.close() }
            runCatching { delete(name) }
            throw e
        }
    }

    private suspend fun InputStream.copyActive(out: OutputStream, onBytes: (Long) -> Unit = {}): Long {
        val buffer = ByteArray(COPY_BUFFER)
        var count = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = read(buffer)
            if (n == -1) return count
            out.write(buffer, 0, n)
            count += n
            onBytes(n.toLong())
        }
    }

    private fun fingerprint(database: File, settings: Properties, refs: List<BackupFileRef>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        database.inputStream().use { input ->
            val buffer = ByteArray(COPY_BUFFER)
            while (true) {
                val n = input.read(buffer)
                if (n == -1) break
                digest.update(buffer, 0, n)
            }
        }
        settings.stringPropertyNames().sorted().forEach { digest.update("$it=${settings.getProperty(it)}\n".toByteArray()) }
        digest.update(BackupFileRef.encode(refs))
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    companion object {
        private const val COPY_BUFFER = 64 * 1024
        private const val MAX_KEY_FILE_BYTES = 4096

        /** What went wrong, as a sentence for Settings. */
        fun problemText(e: Throwable): String = when (e) {
            is DriveSignedOut -> "Google signed Kist out, so backups have stopped."
            is DriveFull -> "Your Google Drive is full."
            is BackupFolderTaken -> "Another Kist backup took its place on Google Drive. Disconnect and connect again."
            is BackupKeyLost -> "This phone lost the key of the backup. Disconnect, connect again and enter the passphrase."
            is BackupException -> e.message.orEmpty()
            is UnknownHostException, is SocketTimeoutException, is ConnectException -> "Kist could not reach Google Drive."
            is IOException -> if ("ENOSPC" in e.message.orEmpty()) "There is no space left on this phone." else "The backup did not finish (${e.message ?: "I/O error"})."
            else -> "The backup failed (${e.javaClass.simpleName})."
        }
    }
}

/** The key file in the folder is not the one this phone made or opened. */
class BackupFolderTaken : IOException("the folder holds another backup")

/** The Android Keystore no longer opens the folder key. */
class BackupKeyLost(cause: Throwable) : IOException("the backup key cannot be read", cause)
