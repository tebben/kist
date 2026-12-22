package io.github.tebben.kist.ui.engine

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import io.github.tebben.kist.core.data.BackupHistoryEntry
import io.github.tebben.kist.core.data.BackupProgress
import io.github.tebben.kist.core.data.FolderBackupManager
import io.github.tebben.kist.core.data.FolderBackupStatus
import io.github.tebben.kist.core.data.FolderBackupStore
import io.github.tebben.kist.core.data.FolderBackupWorker
import io.github.tebben.kist.core.data.RestorePreview
import io.github.tebben.kist.core.data.RunningBackup
import io.github.tebben.kist.core.data.drive.DriveAuth
import io.github.tebben.kist.core.data.drive.DriveSignInCode
import io.github.tebben.kist.core.data.drive.DriveSignInStep
import io.github.tebben.kist.core.data.drive.DriveSignedOut
import io.github.tebben.kist.core.engine.backup.BackupException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * The backup to Google Drive in Settings (ADR 0031): signing in, the passphrase, "Back up now", and restoring or
 * deleting a version. Runs on the app scope like [BackupController], which takes over once a version is ready to be
 * restored. The backups themselves run in [FolderBackupWorker].
 */
class DriveBackupController(
    private val context: Context,
    private val manager: FolderBackupManager,
    private val store: FolderBackupStore,
    private val auth: DriveAuth,
    private val scope: CoroutineScope,
    private val onRestoreReady: (RestorePreview) -> Unit
) {
    private val _state = MutableStateFlow<BackupUiState>(BackupUiState.Idle)
    val state: StateFlow<BackupUiState> = _state.asStateFlow()
    val status: StateFlow<FolderBackupStatus?> = store.status
    val running: StateFlow<RunningBackup?> = manager.running

    /** True while a backup by hand has not started yet, mostly because there is no internet. */
    val waiting: Flow<Boolean> = FolderBackupWorker.isWaiting(context)
    val account: String get() = auth.account.orEmpty()

    /** False in a build made without Google's client id, where nobody can sign in. */
    val isAvailable: Boolean = auth.isConfigured

    private var signIn: Job? = null

    fun dismiss() {
        if (_state.value is BackupUiState.Working) return
        signIn?.cancel()
        _state.value = BackupUiState.Idle
    }

    /** Signs in unless that was done before, then asks for the passphrase. */
    fun connect() = work("Google Drive", "Not connected") {
        if (auth.account == null) askForSignIn() else try {
            askForPassphrase()
        } catch (_: DriveSignedOut) {
            askForSignIn()
        }
    }

    /** The same account again after Google signed Kist out; the backup goes on as it was. */
    fun signInAgain() = work("Google Drive", "Not connected") { askForSignIn() }

    private suspend fun askForSignIn() {
        val code = withContext(Dispatchers.IO) { auth.startSignIn() }
        _state.value = BackupUiState.DriveSignIn(code)
        signIn?.cancel()
        signIn = scope.launch { waitForSignIn(code) }
    }

    fun openGoogle(code: DriveSignInCode) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Kist code", code.userCode))
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(code.page)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            fail("Not connected", "There is no browser on this phone to sign in with.")
        }
    }

    private suspend fun waitForSignIn(code: DriveSignInCode) {
        var interval = code.intervalSeconds
        var waited = 0L
        while (waited < code.expiresInSeconds) {
            delay(interval * 1000)
            waited += interval
            val step = try {
                withContext(Dispatchers.IO) { auth.checkSignIn(code) }
            } catch (_: IOException) {
                continue // The connection often drops while the browser is in front.
            }
            when (step) {
                DriveSignInStep.Waiting -> Unit
                DriveSignInStep.SlowDown -> interval += 5
                DriveSignInStep.Refused -> return fail("Not connected", "Kist needs the permission for its own files on Google Drive.")
                DriveSignInStep.Expired -> return fail("Not connected", "The code is no longer valid. Try again for a new one.")
                is DriveSignInStep.Done -> return signedIn()
            }
        }
        fail("Not connected", "The code is no longer valid. Try again for a new one.")
    }

    private fun signedIn() {
        if (status.value == null) {
            work("Google Drive", "Not connected") { askForPassphrase() }
        } else {
            _state.value = BackupUiState.Idle
            store.solved()
            backUpNow()
        }
    }

    private suspend fun askForPassphrase() {
        _state.value = BackupUiState.DrivePassphrase(existing = manager.hasBackup())
    }

    fun setUp(existing: Boolean, passphrase: String) {
        val chars = passphrase.toCharArray()
        work("Google Drive", "Not connected", onWrongPassphrase = {
            _state.value = BackupUiState.DrivePassphrase(existing, "Wrong passphrase. Try again.")
        }) {
            try {
                manager.setUp(chars)
            } finally {
                chars.fill(' ')
            }
            FolderBackupWorker.schedule(context)
            if (existing) {
                // Most likely a new phone: the user wants something back first.
                val count = status.value?.history?.size ?: 0
                _state.value = BackupUiState.Done(
                    "Connected",
                    if (count == 1) "There is one backup. Tap it in the list to restore it."
                    else "There are $count backups. Tap one in the list to restore it."
                )
            } else {
                _state.value = BackupUiState.Idle
                backUpNow()
            }
        }
    }

    fun backUpNow() = FolderBackupWorker.runNow(context)

    fun setAutomatic(on: Boolean) {
        store.setAutomatic(on)
        if (on) FolderBackupWorker.schedule(context) else FolderBackupWorker.unschedule(context)
    }

    /** Looks at Drive for versions another phone made, or the user deleted there. Quiet when that does not work. */
    fun refresh() {
        if (status.value == null) return
        scope.launch {
            try {
                manager.refresh()
            } catch (_: IOException) {
            }
        }
    }

    fun disconnect() = work("Disconnecting", "Still connected") {
        FolderBackupWorker.cancelAll(context)
        manager.disconnect()
        withContext(Dispatchers.IO) { auth.signOut() }
        _state.value = BackupUiState.Idle
    }

    fun open(entry: BackupHistoryEntry) {
        _state.value = BackupUiState.OpenVersion(entry)
    }

    fun askDelete(entry: BackupHistoryEntry) {
        _state.value = BackupUiState.DeleteVersion(entry)
    }

    fun delete(entry: BackupHistoryEntry) = work("Deleting the backup", "Not deleted") {
        manager.delete(entry.name)
        _state.value = BackupUiState.Idle
    }

    fun restore(entry: BackupHistoryEntry) {
        val title = "Opening the backup"
        work(title, "Restore stopped") {
            val preview = manager.prepareRestore(entry.name) { report(title, it) }
            _state.value = BackupUiState.Idle
            onRestoreReady(preview)
        }
    }

    private fun work(title: String, failure: String, onWrongPassphrase: () -> Unit = {}, block: suspend () -> Unit) {
        if (_state.value is BackupUiState.Working) return
        _state.value = BackupUiState.Working(title, "ONE MOMENT", null)
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                _state.value = BackupUiState.Idle
                throw e
            } catch (_: BackupException.WrongPassphrase) {
                onWrongPassphrase()
            } catch (e: Exception) {
                fail(failure, FolderBackupManager.problemText(e))
            }
        }
    }

    private fun fail(title: String, message: String) {
        _state.value = BackupUiState.Failed(title, message)
    }

    private val steps = BackupSteps()

    private fun report(title: String, progress: BackupProgress) {
        steps.next(title, progress)?.let { _state.value = it }
    }
}
