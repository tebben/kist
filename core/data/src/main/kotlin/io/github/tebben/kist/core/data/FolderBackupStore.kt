package io.github.tebben.kist.core.data

import android.content.Context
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

/** What Settings shows about the automatic backup; `null` in [FolderBackupStore.status] while it is off. */
data class FolderBackupStatus(
    val folderUri: String,
    val folderName: String,
    /** When the newest version was written. */
    val lastVersionIso: String? = null,
    /** When a run last finished well, also when nothing had changed. */
    val lastCheckedIso: String? = null,
    val memoryCount: Int = 0,
    val fileCount: Int = 0,
    /** Why the last run failed, as a sentence; `null` after a good one. */
    val problem: String? = null
)

/** Where the automatic backup goes and how the last run went. Belongs to this phone, so it never travels in a backup. */
class FolderBackupStore(context: Context, private val secrets: SecretWrapper = KeystoreSecretWrapper()) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _status = MutableStateFlow(read())
    val status: StateFlow<FolderBackupStatus?> = _status.asStateFlow()

    /** @property insideKistFolder the user picked Kist's own backup folder, not the folder around it. */
    internal class Setup(val folderUri: String, val insideKistFolder: Boolean, val folderKey: ByteArray, val sealedKey: ByteArray)

    internal fun setup(): Setup? {
        val uri = prefs.getString(KEY_URI, null) ?: return null
        val wrapped = prefs.getString(KEY_WRAPPED, null) ?: return null
        val sealed = prefs.getString(KEY_SEALED, null) ?: return null
        return Setup(uri, prefs.getBoolean(KEY_INSIDE, false), secrets.unwrap(decode(wrapped)), decode(sealed))
    }

    internal fun save(setup: Setup, folderName: String) {
        val wrapped = secrets.wrap(setup.folderKey)
        prefs.edit().clear()
            .putString(KEY_URI, setup.folderUri)
            .putString(KEY_NAME, folderName)
            .putBoolean(KEY_INSIDE, setup.insideKistFolder)
            .putString(KEY_WRAPPED, encode(wrapped))
            .putString(KEY_SEALED, encode(setup.sealedKey))
            .apply()
        _status.value = read()
    }

    /** Fingerprint and file name of the newest version, to tell when nothing changed since. */
    internal val lastFingerprint: String? get() = prefs.getString(KEY_FINGERPRINT, null)
    internal val lastVersionName: String? get() = prefs.getString(KEY_VERSION, null)

    internal fun versionWritten(name: String, fingerprint: String, atIso: String, memories: Int, files: Int) {
        prefs.edit()
            .putString(KEY_VERSION, name)
            .putString(KEY_FINGERPRINT, fingerprint)
            .putString(KEY_VERSION_AT, atIso)
            .putInt(KEY_MEMORIES, memories)
            .putInt(KEY_FILES, files)
            .apply()
    }

    internal fun finished(atIso: String) {
        prefs.edit().putString(KEY_CHECKED_AT, atIso).remove(KEY_PROBLEM).apply()
        _status.value = read()
    }

    internal fun failed(problem: String) {
        // Turned off while the run was going: nothing to report on.
        if (!prefs.contains(KEY_URI)) return
        prefs.edit().putString(KEY_PROBLEM, problem).apply()
        _status.value = read()
    }

    internal fun clear() {
        prefs.edit().clear().apply()
        _status.value = null
    }

    private fun read(): FolderBackupStatus? {
        val uri = prefs.getString(KEY_URI, null) ?: return null
        return FolderBackupStatus(
            folderUri = uri,
            folderName = prefs.getString(KEY_NAME, null).orEmpty(),
            lastVersionIso = prefs.getString(KEY_VERSION_AT, null),
            lastCheckedIso = prefs.getString(KEY_CHECKED_AT, null),
            memoryCount = prefs.getInt(KEY_MEMORIES, 0),
            fileCount = prefs.getInt(KEY_FILES, 0),
            problem = prefs.getString(KEY_PROBLEM, null)
        )
    }

    private fun encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun decode(text: String): ByteArray = Base64.decode(text, Base64.NO_WRAP)

    private companion object {
        const val PREFS_NAME = "kist_folder_backup"
        const val KEY_URI = "folder_uri"
        const val KEY_NAME = "folder_name"
        const val KEY_INSIDE = "inside_kist_folder"
        const val KEY_WRAPPED = "wrapped_key"
        const val KEY_SEALED = "sealed_key"
        const val KEY_VERSION = "last_version"
        const val KEY_VERSION_AT = "last_version_at"
        const val KEY_FINGERPRINT = "last_fingerprint"
        const val KEY_CHECKED_AT = "last_checked_at"
        const val KEY_MEMORIES = "last_memories"
        const val KEY_FILES = "last_files"
        const val KEY_PROBLEM = "problem"
    }
}
