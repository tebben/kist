package io.github.tebben.kist.ui.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import io.github.tebben.kist.core.data.BackupHistoryEntry
import io.github.tebben.kist.core.data.BackupProgress
import io.github.tebben.kist.core.data.drive.DriveSignInCode
import io.github.tebben.kist.core.data.RestorePreview
import io.github.tebben.kist.core.data.VaultBackupManager
import io.github.tebben.kist.core.engine.backup.BackupException
import io.github.tebben.kist.core.model.EuropeanFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException

/** The last export made on this phone (kept locally, never inside a backup). */
data class LastBackupInfo(val atIso: String, val memoryCount: Int, val bytes: Long)

/** What the Settings **Backup** card and its dialogs show. */
sealed interface BackupUiState {
    data object Idle : BackupUiState

    /** Choose and repeat a passphrase; the system "save as" screen opens next. */
    data object AskExportPassphrase : BackupUiState

    /** A backup file was picked; ask for its passphrase. */
    data class AskRestorePassphrase(val uri: Uri, val error: String? = null) : BackupUiState

    /** Google waits for this code on its own page. */
    data class DriveSignIn(val code: DriveSignInCode) : BackupUiState

    /** Signed in. [existing]: there already is a backup, so ask for its passphrase instead of a new one. */
    data class DrivePassphrase(val existing: Boolean, val error: String? = null) : BackupUiState

    /** One backup from the list: restore it or delete it. */
    data class OpenVersion(val entry: BackupHistoryEntry) : BackupUiState

    data class DeleteVersion(val entry: BackupHistoryEntry) : BackupUiState

    /** [fraction] is `null` while the step has no measurable size (key stretching, snapshot, checks). */
    data class Working(val title: String, val step: String, val fraction: Float?) : BackupUiState

    data class ConfirmRestore(val preview: RestorePreview) : BackupUiState

    data class Done(val title: String, val message: String) : BackupUiState

    data class Failed(val title: String, val message: String) : BackupUiState
}

/** Turns [BackupProgress] into what the progress sheet shows. */
internal class BackupSteps {
    private var last: Pair<String, Int>? = null

    /** `null` when nothing visible changed: copy progress arrives every 64 KiB, the sheet shows whole percents. */
    fun next(title: String, progress: BackupProgress): BackupUiState.Working? {
        val (step, fraction) = when (progress) {
            BackupProgress.DerivingKey -> "STRETCHING PASSPHRASE" to null
            BackupProgress.Snapshotting -> "SNAPSHOTTING DATABASE" to null
            BackupProgress.Checking -> "CHECKING DATABASE" to null
            is BackupProgress.Copying -> {
                if (progress.totalBytes > 0) {
                    val f = (progress.doneBytes.toFloat() / progress.totalBytes).coerceIn(0f, 1f)
                    "${EuropeanFormat.formatBytes(progress.doneBytes)} / ${EuropeanFormat.formatBytes(progress.totalBytes)}" to f
                } else {
                    EuropeanFormat.formatBytes(progress.doneBytes) to null
                }
            }
        }
        val key = step.substringBefore(' ') to ((fraction ?: -1f) * 100).toInt()
        if (progress is BackupProgress.Copying && key == last) return null
        last = key
        return BackupUiState.Working(title, step, fraction)
    }
}

/**
 * Runs encrypted export and restore for Settings on the app scope, so closing the sheet or
 * rotating the phone does not stop a long backup. The passphrase lives here only between the dialog and the
 * file picker, and is wiped when the work starts.
 */
class BackupController(
    private val context: Context,
    private val manager: VaultBackupManager,
    private val scope: CoroutineScope,
    /** Clears per-vault UI flags (such as the dismissed re-index banner) before the restart. */
    private val onBeforeRestart: () -> Unit = {}
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow<BackupUiState>(BackupUiState.Idle)
    val state: StateFlow<BackupUiState> = _state.asStateFlow()

    private val _lastBackup = MutableStateFlow(readLastBackup())
    val lastBackup: StateFlow<LastBackupInfo?> = _lastBackup.asStateFlow()

    private var pendingExportPassphrase: CharArray? = null

    val suggestedFileName: String get() = manager.suggestedFileName()

    fun startExport() {
        _state.value = BackupUiState.AskExportPassphrase
    }

    /** Passphrase accepted; the caller now opens the "save as" picker. */
    fun setExportPassphrase(passphrase: String) {
        pendingExportPassphrase = passphrase.toCharArray()
        _state.value = BackupUiState.Idle
    }

    fun onRestoreFilePicked(uri: Uri?) {
        _state.value = if (uri == null) BackupUiState.Idle else BackupUiState.AskRestorePassphrase(uri)
    }

    fun dismiss() {
        val current = _state.value
        if (current is BackupUiState.Working) return
        pendingExportPassphrase?.fill(' ')
        pendingExportPassphrase = null
        if (current is BackupUiState.ConfirmRestore) scope.launch { manager.discardRestore() }
        _state.value = BackupUiState.Idle
    }

    fun onExportTargetPicked(uri: Uri?) {
        val passphrase = pendingExportPassphrase
        pendingExportPassphrase = null
        if (uri == null || passphrase == null) {
            passphrase?.fill(' ')
            // Android closed Kist while the picker was open: the passphrase is gone, and the picker made an empty file.
            if (uri != null) deleteQuietly(uri)
            _state.value = if (uri == null) BackupUiState.Idle
            else BackupUiState.Failed("Backup not saved", "Kist was closed while you picked a place. Nothing was saved. Start the backup again.")
            return
        }
        val title = "Exporting backup"
        _state.value = BackupUiState.Working(title, "PREPARING", null)
        scope.launch {
            try {
                val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("the file could not be opened")
                val result = manager.export(out, passphrase) { progress -> report(title, progress) }
                val info = LastBackupInfo(result.manifest.createdAtIso, result.manifest.memoryCount, result.bytesWritten)
                saveLastBackup(info)
                _state.value = BackupUiState.Done(
                    title = "Backup saved",
                    message = "${info.memoryCount} memories and ${result.manifest.mediaCount} files, " +
                        "${EuropeanFormat.formatBytes(info.bytes)}. Keep your passphrase somewhere safe: " +
                        "without it nobody can open this backup, not even you."
                )
            } catch (e: CancellationException) {
                deleteQuietly(uri)
                throw e
            } catch (e: Throwable) {
                deleteQuietly(uri)
                _state.value = BackupUiState.Failed("Backup failed", userMessage(e, "Nothing was saved."))
            } finally {
                passphrase.fill(' ')
            }
        }
    }

    fun unlockRestore(uri: Uri, passphrase: String) {
        val title = "Opening backup"
        _state.value = BackupUiState.Working(title, "PREPARING", null)
        val chars = passphrase.toCharArray()
        scope.launch {
            try {
                val input = context.contentResolver.openInputStream(uri) ?: throw IOException("the file could not be opened")
                val preview = manager.prepareRestore(input, chars, querySize(uri)) { progress -> report(title, progress) }
                _state.value = BackupUiState.ConfirmRestore(preview)
            } catch (e: BackupException.WrongPassphrase) {
                _state.value = BackupUiState.AskRestorePassphrase(uri, error = "Wrong passphrase. Try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.value = BackupUiState.Failed("Restore stopped", userMessage(e, "Nothing was changed."))
            } finally {
                chars.fill(' ')
            }
        }
    }

    /** A version from Google Drive is staged; from here on it is the same as a restore from a file. */
    fun offerRestore(preview: RestorePreview) {
        _state.value = BackupUiState.ConfirmRestore(preview)
    }

    fun confirmRestore(preview: RestorePreview) {
        _state.value = BackupUiState.Working("Restoring vault", "REPLACING VAULT", null)
        scope.launch {
            try {
                manager.commitRestore(preview)
                onBeforeRestart()
                _state.value = BackupUiState.Working("Restoring vault", "RESTARTING KIST", null)
                restartApp()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                manager.discardRestore()
                _state.value = BackupUiState.Failed(
                    "Restore failed",
                    userMessage(e, "Your previous vault was put back.")
                )
            }
        }
    }

    private val steps = BackupSteps()

    private fun report(title: String, progress: BackupProgress) {
        steps.next(title, progress)?.let { _state.value = it }
    }

    private fun querySize(uri: Uri): Long? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }
    }.getOrNull()

    private fun deleteQuietly(uri: Uri) {
        runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
    }

    private fun readLastBackup(): LastBackupInfo? {
        val at = prefs.getString(KEY_LAST_AT, null) ?: return null
        return LastBackupInfo(at, prefs.getInt(KEY_LAST_COUNT, 0), prefs.getLong(KEY_LAST_BYTES, 0L))
    }

    private fun saveLastBackup(info: LastBackupInfo) {
        prefs.edit()
            .putString(KEY_LAST_AT, info.atIso)
            .putInt(KEY_LAST_COUNT, info.memoryCount)
            .putLong(KEY_LAST_BYTES, info.bytes)
            .apply()
        _lastBackup.value = info
    }

    /** A fresh process, so every screen, cache and engine reads the restored vault (and App lock re-arms). */
    private fun restartApp() {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        if (intent != null) context.startActivity(intent)
        Runtime.getRuntime().exit(0)
    }

    private fun userMessage(e: Throwable, fallbackTail: String): String = when (e) {
        is BackupException -> e.message.orEmpty()
        is IOException -> "Could not read or write the file (${e.message ?: "I/O error"}). $fallbackTail"
        else -> "Something went wrong (${e.javaClass.simpleName}). $fallbackTail"
    }

    companion object {
        private const val PREFS_NAME = "kist_backup"
        private const val KEY_LAST_AT = "last_export_at"
        private const val KEY_LAST_COUNT = "last_export_memories"
        private const val KEY_LAST_BYTES = "last_export_bytes"
    }
}
