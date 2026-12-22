package io.github.tebben.kist.ui.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import io.github.tebben.kist.core.data.BackupProgress
import io.github.tebben.kist.core.data.FolderBackupManager
import io.github.tebben.kist.core.data.FolderBackupResult
import io.github.tebben.kist.core.data.FolderBackupStatus
import io.github.tebben.kist.core.data.FolderBackupStore
import io.github.tebben.kist.core.data.FolderBackupWorker
import io.github.tebben.kist.core.data.FolderRestoreSource
import io.github.tebben.kist.core.data.FolderVersion
import io.github.tebben.kist.core.data.RestorePreview
import io.github.tebben.kist.core.engine.backup.BackupException
import io.github.tebben.kist.core.model.KistClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/** Days without a good run after which Settings says so; a phone that seldom charges long still gets a few tries. */
private const val OVERDUE_DAYS = 7L

/** True when the automatic backup has not finished well for a week. */
internal fun FolderBackupStatus.isOverdue(now: LocalDateTime = KistClock.now()): Boolean {
    val last = lastCheckedIso?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: return false
    return last.plusDays(OVERDUE_DAYS).isBefore(now)
}

/**
 * The automatic backup in Settings: choosing its folder, "Back up now", and going back to a version. Runs on the
 * app scope like [BackupController], which takes over once a version is ready to be restored.
 */
class FolderBackupController(
    private val context: Context,
    private val manager: FolderBackupManager,
    private val store: FolderBackupStore,
    private val scope: CoroutineScope,
    private val onRestoreReady: (RestorePreview) -> Unit
) {
    private val _state = MutableStateFlow<BackupUiState>(BackupUiState.Idle)
    val state: StateFlow<BackupUiState> = _state.asStateFlow()
    val status: StateFlow<FolderBackupStatus?> = store.status

    fun dismiss() {
        if (_state.value !is BackupUiState.Working) _state.value = BackupUiState.Idle
    }

    /** The folder for the backup was picked; ask for a new passphrase, or for the one of the backup already in it. */
    fun onFolderPicked(uri: Uri?) {
        if (uri == null) return
        work("Opening the folder", "Not set up") {
            _state.value = BackupUiState.AskFolderPassphrase(uri, existing = manager.hasBackup(uri.toString()))
        }
    }

    fun setUp(uri: Uri, existing: Boolean, passphrase: String) {
        val chars = passphrase.toCharArray()
        work("Setting up the backup", "Not set up", onWrongPassphrase = { error ->
            _state.value = BackupUiState.AskFolderPassphrase(uri, existing, error)
        }) {
            val before = status.value?.folderUri
            // Kept across restarts of the phone, so the nightly run can write there.
            context.contentResolver.takePersistableUriPermission(uri, ACCESS)
            try {
                manager.setUp(uri.toString(), folderLabel(uri), chars)
            } catch (e: Throwable) {
                if (before != uri.toString()) release(uri.toString())
                throw e
            } finally {
                chars.fill(' ')
            }
            if (before != null && before != uri.toString()) release(before)
            FolderBackupWorker.schedule(context)
            // From here on it is set up; a first run that fails is tried again by the daily one.
            try {
                backUp("Making the first backup")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = BackupUiState.Failed("First backup failed", FolderBackupManager.problemText(e))
            }
        }
    }

    fun backUpNow() = work("Backing up", "Backup failed") { backUp("Backing up") }

    private suspend fun backUp(title: String) {
        val result = manager.run { report(title, it) }
        _state.value = BackupUiState.Done(if (result.versionWritten) "Backed up" else "Nothing new", doneText(result))
    }

    private fun doneText(result: FolderBackupResult): String = when {
        result.memoryCount == 0 -> "There are no memories yet. Kist backs up once a day while the phone charges."
        !result.versionWritten -> "Nothing changed since the last backup."
        else -> "${result.memoryCount} memories and ${result.fileCount} files are safe in the folder. " +
            "${result.newFiles} of the files were new. Kist does this once a day while the phone charges."
    }

    fun turnOff() = work("Turning it off", "Still on") {
        FolderBackupWorker.cancel(context)
        val uri = status.value?.folderUri
        manager.turnOff()
        uri?.let(::release)
        _state.value = BackupUiState.Idle
    }

    // --- restore ---

    /** Lists the versions in the folder of the running backup. */
    fun startRestore() = work("Opening the backup", "Restore stopped") {
        _state.value = BackupUiState.PickVersion(manager.openOwnForRestore())
    }

    /** A folder was picked on a phone without an automatic backup. */
    fun onRestoreFolderPicked(uri: Uri?) {
        if (uri != null) _state.value = BackupUiState.AskFolderPassphrase(uri, existing = true, forRestore = true)
    }

    fun unlockRestore(uri: Uri, passphrase: String) {
        val chars = passphrase.toCharArray()
        work("Opening the backup", "Restore stopped", onWrongPassphrase = { error ->
            _state.value = BackupUiState.AskFolderPassphrase(uri, existing = true, forRestore = true, error = error)
        }) {
            try {
                _state.value = BackupUiState.PickVersion(manager.openForRestore(uri.toString(), chars))
            } finally {
                chars.fill(' ')
            }
        }
    }

    fun restore(source: FolderRestoreSource, version: FolderVersion) {
        val title = "Opening the backup"
        work(title, "Restore stopped") {
            val preview = manager.prepareRestore(source, version) { report(title, it) }
            _state.value = BackupUiState.Idle
            onRestoreReady(preview)
        }
    }

    private fun work(
        title: String,
        failure: String,
        onWrongPassphrase: ((String) -> Unit)? = null,
        block: suspend () -> Unit
    ) {
        if (_state.value is BackupUiState.Working) return
        _state.value = BackupUiState.Working(title, "PREPARING", null)
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                _state.value = BackupUiState.Idle
                throw e
            } catch (e: Exception) {
                if (e is BackupException.WrongPassphrase && onWrongPassphrase != null) onWrongPassphrase("Wrong passphrase. Try again.")
                else _state.value = BackupUiState.Failed(failure, FolderBackupManager.problemText(e))
            }
        }
    }

    private val steps = BackupSteps()

    private fun report(title: String, progress: BackupProgress) {
        steps.next(title, progress)?.let { _state.value = it }
    }

    private fun release(uri: String) {
        runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(uri), ACCESS) }
    }

    /** `Documents/Kist` for a folder on the phone, else the name its storage app gives it. */
    private fun folderLabel(uri: Uri): String {
        val id = DocumentsContract.getTreeDocumentId(uri)
        if (uri.authority == PHONE_STORAGE) return id.substringAfter(':').ifEmpty { id }
        val document = DocumentsContract.buildDocumentUriUsingTree(uri, id)
        return runCatching {
            context.contentResolver.query(document, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: "The folder you chose"
    }

    private companion object {
        const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        const val PHONE_STORAGE = "com.android.externalstorage.documents"
    }
}
