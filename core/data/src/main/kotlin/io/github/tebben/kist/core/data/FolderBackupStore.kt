package io.github.tebben.kist.core.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keeps a secret readable by this app on this phone only. */
interface SecretWrapper {
    fun wrap(secret: ByteArray): ByteArray
    fun unwrap(wrapped: ByteArray): ByteArray
}

/** AES-GCM under a key that never leaves the Android Keystore. Needs no unlock, so a nightly run can use it. */
class KeystoreSecretWrapper(private val alias: String = "kist-folder-backup") : SecretWrapper {
    private fun key(): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            generateKey()
        }
    }

    override fun wrap(secret: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return cipher.iv + cipher.doFinal(secret)
    }

    override fun unwrap(wrapped: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, wrapped, 0, IV_BYTES))
        return cipher.doFinal(wrapped, IV_BYTES, wrapped.size - IV_BYTES)
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}

/** One version in the list of backups. */
data class BackupHistoryEntry(
    val name: String,
    val atIso: String,
    val byHand: Boolean,
    val memoryCount: Int,
    val fileCount: Int,
    val newFiles: Int,
    /** What this version added: its own size and that of its new files. */
    val newBytes: Long
)

/** What Settings shows about the backup; `null` in [FolderBackupStore.status] while there is none. */
data class FolderBackupStatus(
    /** Runs by itself once a day; off, the user can still back up by hand. */
    val automatic: Boolean,
    /** When a run last finished well, also when nothing had changed. */
    val lastRunIso: String? = null,
    /** Why the last run failed, as a sentence; `null` after a good one. */
    val problem: String? = null,
    /** The user has to sign in again before anything can run. */
    val signedOut: Boolean = false,
    /** Newest first, as last seen in the folder. */
    val history: List<BackupHistoryEntry> = emptyList()
)

/** The backup's key and how the last run went. Belongs to this phone, so it never travels in a backup. */
class FolderBackupStore(context: Context, private val secrets: SecretWrapper = KeystoreSecretWrapper()) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _status = MutableStateFlow(read())
    val status: StateFlow<FolderBackupStatus?> = _status.asStateFlow()

    internal class Setup(val folderKey: ByteArray, val sealedKey: ByteArray)

    internal fun setup(): Setup? {
        val wrapped = prefs.getString(KEY_WRAPPED, null) ?: return null
        val sealed = prefs.getString(KEY_SEALED, null) ?: return null
        return Setup(secrets.unwrap(decode(wrapped)), decode(sealed))
    }

    internal fun save(setup: Setup) {
        val wrapped = secrets.wrap(setup.folderKey)
        prefs.edit().clear()
            .putString(KEY_WRAPPED, encode(wrapped))
            .putString(KEY_SEALED, encode(setup.sealedKey))
            .putBoolean(KEY_AUTOMATIC, true)
            .apply()
        publish()
    }

    fun setAutomatic(on: Boolean) = change { putBoolean(KEY_AUTOMATIC, on) }

    /** Fingerprint and file name of the newest version, to tell when nothing changed since. */
    internal val lastFingerprint: String? get() = prefs.getString(KEY_FINGERPRINT, null)
    internal val lastVersionName: String? get() = prefs.getString(KEY_VERSION, null)

    internal fun versionWritten(name: String, fingerprint: String) = change {
        putString(KEY_VERSION, name)
        putString(KEY_FINGERPRINT, fingerprint)
        remove(KEY_NEW_FILES)
        remove(KEY_NEW_BYTES)
    }

    /** Files stored since the newest version, counted across runs that were stopped. */
    internal val newFiles: Pair<Int, Long> get() = prefs.getInt(KEY_NEW_FILES, 0) to prefs.getLong(KEY_NEW_BYTES, 0)

    internal fun fileStored(bytes: Long) {
        val (count, sum) = newFiles
        prefs.edit().putInt(KEY_NEW_FILES, count + 1).putLong(KEY_NEW_BYTES, sum + bytes).apply()
    }

    internal fun setHistory(entries: List<BackupHistoryEntry>) = change {
        putString(KEY_HISTORY, entries.joinToString("\n") {
            listOf(it.name, it.atIso, it.byHand, it.memoryCount, it.fileCount, it.newFiles, it.newBytes).joinToString("\t")
        })
    }

    internal fun finished(atIso: String) = change {
        putString(KEY_RUN_AT, atIso)
        remove(KEY_PROBLEM)
        remove(KEY_SIGNED_OUT)
    }

    internal fun failed(problem: String, signedOut: Boolean) = change {
        putString(KEY_PROBLEM, problem)
        putBoolean(KEY_SIGNED_OUT, signedOut)
    }

    /** The user signed in again, so the old problem no longer holds. */
    fun solved() = change {
        remove(KEY_PROBLEM)
        remove(KEY_SIGNED_OUT)
    }

    internal fun clear() {
        prefs.edit().clear().apply()
        publish()
    }

    /** Nothing is kept once the backup was disconnected, even by a run that was still going. */
    private fun change(edit: SharedPreferences.Editor.() -> Unit) {
        if (!prefs.contains(KEY_WRAPPED)) return
        prefs.edit().apply(edit).apply()
        publish()
    }

    private fun publish() {
        _status.value = read()
    }

    private fun read(): FolderBackupStatus? {
        if (!prefs.contains(KEY_WRAPPED)) return null
        return FolderBackupStatus(
            automatic = prefs.getBoolean(KEY_AUTOMATIC, false),
            lastRunIso = prefs.getString(KEY_RUN_AT, null),
            problem = prefs.getString(KEY_PROBLEM, null),
            signedOut = prefs.getBoolean(KEY_SIGNED_OUT, false),
            history = prefs.getString(KEY_HISTORY, null).orEmpty().lineSequence().mapNotNull(::readEntry).toList()
        )
    }

    private fun readEntry(line: String): BackupHistoryEntry? {
        val f = line.split('\t')
        if (f.size != 7) return null
        return BackupHistoryEntry(
            f[0], f[1], f[2].toBoolean(), f[3].toIntOrNull() ?: 0, f[4].toIntOrNull() ?: 0, f[5].toIntOrNull() ?: 0, f[6].toLongOrNull() ?: 0
        )
    }

    private fun encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun decode(text: String): ByteArray = Base64.decode(text, Base64.NO_WRAP)

    private companion object {
        const val PREFS_NAME = "kist_folder_backup"
        const val KEY_WRAPPED = "wrapped_key"
        const val KEY_SEALED = "sealed_key"
        const val KEY_AUTOMATIC = "automatic"
        const val KEY_VERSION = "last_version"
        const val KEY_FINGERPRINT = "last_fingerprint"
        const val KEY_NEW_FILES = "new_files"
        const val KEY_NEW_BYTES = "new_bytes"
        const val KEY_HISTORY = "history"
        const val KEY_RUN_AT = "last_run_at"
        const val KEY_PROBLEM = "problem"
        const val KEY_SIGNED_OUT = "signed_out"
    }
}
