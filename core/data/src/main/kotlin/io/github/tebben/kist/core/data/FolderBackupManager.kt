package io.github.tebben.kist.core.data

import android.content.Context
import android.net.Uri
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.util.Properties

/** How a run of the automatic backup ended. */
data class FolderBackupResult(
    /** False when nothing changed since the newest version, or the vault is empty. */
    val versionWritten: Boolean,
    val newFiles: Int,
    val memoryCount: Int,
    val fileCount: Int
)

/** One version the user can go back to. */
data class FolderVersion(val name: String, val manifest: BackupManifest)

/** An unlocked backup folder to restore from. */
class FolderRestoreSource internal constructor(internal val folder: BackupFolder, internal val key: ByteArray, val versions: List<FolderVersion>)

/**
 * The automatic backup (ADR 0031): a folder with each photo and file encrypted once, plus one small encrypted version
 * per run holding the database, the settings and the list of files. The layout is in [FolderBackup].
 *
 * A run writes the missing files first and the version last, so a version always finds its files, and a run that was
 * stopped goes on where it was. Shares [VaultBackupManager]'s lock: a manual run, the nightly one, an export and a
 * restore never overlap. Only files with Kist's own names are ever deleted; anything else in the folder is left alone.
 */
class FolderBackupManager(
    context: Context,
    private val vault: VaultBackupManager,
    private val store: FolderBackupStore,
    private val iterations: Int = BackupCrypto.DEFAULT_ITERATIONS,
    private val openTree: (String) -> BackupFolder = { SafBackupFolder.fromTree(context.applicationContext.contentResolver, Uri.parse(it)) }
) {
    private val appContext = context.applicationContext
    private val versionFile: File get() = File(appContext.cacheDir, "folder-backup-version")
    private val isDev: Boolean get() = appContext.packageName.endsWith(".debug")
    private val ownFolderName: String get() = if (isDev) DEV_FOLDER else RELEASE_FOLDER

    val isOn: Boolean get() = store.status.value != null

    /** True when [treeUri] already holds a backup, which then keeps its passphrase. */
    suspend fun hasBackup(treeUri: String): Boolean = vault.exclusive {
        existingFolder(openTree(treeUri), listOf(ownFolderName))?.let { it.holdsKey() && it.completeVersions().isNotEmpty() } ?: false
    }

    /**
     * Turns the automatic backup on for [treeUri]. A folder that already holds a backup is carried on with, and
     * [passphrase] must be the one it was made with ([BackupException.WrongPassphrase]).
     */
    suspend fun setUp(treeUri: String, folderName: String, passphrase: CharArray) = vault.exclusive {
        val tree = openTree(treeUri)
        val inside = tree.holdsKey()
        val folder = if (inside) tree else tree.folder(ownFolderName, create = true) ?: throw BackupFolderUnreachable()
        val existing = if (folder.holdsKey() && folder.completeVersions().isNotEmpty()) folder.readKeyFile() else null
        val key = existing?.let { FolderBackup.openKey(it, passphrase) } ?: FolderBackup.newFolderKey()
        val sealed = existing ?: FolderBackup.sealKey(key, passphrase, iterations).also { folder.write(FolderBackup.KEY_FILE, it) }
        store.save(FolderBackupStore.Setup(treeUri, inside, key, sealed), folderName)
    }

    /** Forgets the folder and its key. The backup in it stays, and opens with its passphrase. */
    suspend fun turnOff() = vault.exclusive { store.clear() }

    /** Backs up what is new. How it went is kept in [FolderBackupStore.status] too. */
    suspend fun run(onProgress: (BackupProgress) -> Unit = {}): FolderBackupResult = vault.exclusive {
        try {
            val setup = readSetup()
            val tree = openTree(setup.folderUri)
            tree.list() // Tells a folder that is gone from one that is empty.
            val folder = if (setup.insideKistFolder) tree else tree.folder(ownFolderName, create = true) ?: throw BackupFolderUnreachable()
            folder.checkKey(setup)
            val result = vault.withSnapshot(onProgress) { backUp(folder, setup.folderKey, it, onProgress) }
            store.finished(KistClock.now().withNano(0).toString())
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            store.failed(problemText(e))
            throw e
        }
    }

    private fun readSetup(): FolderBackupStore.Setup = try {
        store.setup() ?: throw IOException("the automatic backup is off")
    } catch (e: GeneralSecurityException) {
        throw BackupKeyLost(e)
    }

    private suspend fun backUp(
        folder: BackupFolder,
        key: ByteArray,
        snapshot: VaultBackupManager.VaultSnapshot,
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
        val unchanged = fingerprint == store.lastFingerprint && versions.any { it.name == store.lastVersionName }
        if (!unchanged) {
            val manifest = snapshot.manifest.copy(mediaCount = refs.size, mediaBytes = refs.sumOf { it.size })
            val version = folder.writeVersion(key, manifest, snapshot, refs, versions, tick)
            store.versionWritten(version.name, fingerprint, manifest.createdAtIso, memories, refs.size)
            prune(folder, filesFolder, key)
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
                EncryptedBackupOutputStream.openWithFolderKey(out, key, name).use { sealed -> it.copyActive(sealed, tick) }
            }
        }
        if (copied != ref.size) delete(name)
        return copied == ref.size
    }

    private suspend fun BackupFolder.writeVersion(
        key: ByteArray,
        manifest: BackupManifest,
        snapshot: VaultBackupManager.VaultSnapshot,
        refs: List<BackupFileRef>,
        existing: List<FolderBackupVersion>,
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
            val name = FolderBackup.versionName(at, local.length())
            local.inputStream().use { input -> writing(name) { out -> out.use { input.copyActive(it) } } }
            return FolderBackupVersion(name, at, local.length())
        } finally {
            local.delete()
        }
    }

    /**
     * Deletes versions past their time, then the files no kept version needs. Best effort: the new version is already
     * safe, so a failure here is left for the next run. When any kept version cannot be read, no file is deleted.
     */
    private suspend fun prune(folder: BackupFolder, filesFolder: BackupFolder, key: ByteArray) {
        try {
            val entries = folder.list()
            val kept = FolderBackupRetention.keep(entries.mapNotNull { it.completeVersion() })
            val keptNames = kept.mapTo(HashSet()) { it.name }
            val old = entries.filter { FolderBackup.parseVersion(it.name) != null && it.name !in keptNames }
            if (old.isEmpty()) return
            old.forEach { folder.delete(it.name) }
            val needed = kept.flatMapTo(HashSet()) { version ->
                currentCoroutineContext().ensureActive()
                folder.readHead(version.name, key).second.map { FolderBackup.storedName(key, it) }
            }
            filesFolder.list().filter { FolderBackup.isStoredName(it.name) && it.name !in needed }.forEach {
                currentCoroutineContext().ensureActive()
                filesFolder.delete(it.name)
            }
        } catch (_: IOException) {
        } catch (_: BackupException) {
        }
    }

    // --- restore ---

    /** Opens the backup in [treeUri] with its passphrase, also one made by the other Kist (Dev or release). */
    suspend fun openForRestore(treeUri: String, passphrase: CharArray): FolderRestoreSource = vault.exclusive {
        val folder = existingFolder(openTree(treeUri), listOf(ownFolderName, RELEASE_FOLDER, DEV_FOLDER)) ?: throw BackupException.NoFolderBackup()
        restoreSource(folder, FolderBackup.openKey(folder.readKeyFile(), passphrase))
    }

    /** Opens the folder of the running automatic backup; the phone still has its key. */
    suspend fun openOwnForRestore(): FolderRestoreSource = vault.exclusive {
        val setup = readSetup()
        val tree = openTree(setup.folderUri)
        val folder = if (setup.insideKistFolder) tree else tree.folder(ownFolderName, create = false) ?: throw BackupException.NoFolderBackup()
        restoreSource(folder, setup.folderKey)
    }

    private fun restoreSource(folder: BackupFolder, key: ByteArray): FolderRestoreSource {
        val versions = folder.completeVersions().sortedByDescending { it.at }.mapNotNull { version ->
            try {
                FolderVersion(version.name, folder.readHead(version.name, key).first)
            } catch (_: BackupException) {
                null // A damaged version must not hide the good ones.
            }
        }
        if (versions.isEmpty()) throw BackupException.NoFolderBackup()
        return FolderRestoreSource(folder, key, versions)
    }

    /**
     * Decrypts [version] and its files into the staging folder and checks them; [VaultBackupManager.commitRestore]
     * puts it in place. A photo that is missing or damaged is counted in the preview instead of blocking the rest.
     */
    suspend fun prepareRestore(source: FolderRestoreSource, version: FolderVersion, onProgress: (BackupProgress) -> Unit = {}): RestorePreview =
        vault.exclusive {
            vault.stage(onProgress) { dir ->
                val total = version.manifest.mediaBytes
                var done = 0L
                val (staged, refs) = EncryptedBackupInputStream
                    .openWithFolderKey(source.folder.open(version.name), source.key, FolderBackup.VERSION_CONTEXT)
                    .use { BackupArchiveReader.extractVersion(it, dir) }
                val filesFolder = source.folder.folder(FolderBackup.FILES_FOLDER, create = false)
                val stored = filesFolder?.list().orEmpty().mapTo(HashSet()) { it.name }
                for (ref in refs) {
                    val name = FolderBackup.storedName(source.key, ref)
                    if (filesFolder == null || name !in stored) continue
                    val target = File(staged.mediaDir, ref.name)
                    try {
                        filesFolder.open(name).use { raw ->
                            EncryptedBackupInputStream.openWithFolderKey(raw, source.key, name).use { input ->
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

    /** The folder with the key file: [tree] itself, or a Kist folder in it. */
    private fun existingFolder(tree: BackupFolder, names: List<String>): BackupFolder? =
        if (tree.holdsKey()) tree else names.firstNotNullOfOrNull { name -> tree.folder(name, create = false)?.takeIf { it.holdsKey() } }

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

    /** Creates [name] and removes it again when [block] fails or is cancelled. [block] closes the stream. */
    private suspend fun <T> BackupFolder.writing(name: String, block: suspend (OutputStream) -> T): T {
        val out = create(name)
        try {
            return block(out)
        } catch (e: Throwable) {
            runCatching { out.close() }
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
        const val RELEASE_FOLDER = "Kist backup"
        const val DEV_FOLDER = "Kist Dev backup"
        private const val COPY_BUFFER = 64 * 1024
        private const val MAX_KEY_FILE_BYTES = 4096

        /** What went wrong, as a sentence for Settings. */
        fun problemText(e: Throwable): String = when (e) {
            is BackupFolderUnreachable -> "Kist cannot reach the folder. Was it moved or deleted? Choose it again."
            is BackupFolderTaken -> "Another Kist backup is in this folder now. Choose the folder again."
            is BackupKeyLost -> "This phone lost the key of the backup. Choose the folder again and enter its passphrase."
            is BackupException -> e.message.orEmpty()
            is IOException -> if ("ENOSPC" in e.message.orEmpty()) "There is no space left for the backup." else "Writing the backup failed (${e.message ?: "I/O error"})."
            else -> "The backup failed (${e.javaClass.simpleName})."
        }
    }
}

/** The key file in the folder is not the one this phone made or opened. */
class BackupFolderTaken : IOException("the folder holds another backup")

/** The Android Keystore no longer opens the folder key. */
class BackupKeyLost(cause: Throwable) : IOException("the backup key cannot be read", cause)
