package io.github.tebben.kist.ui.index

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.KistContainer
import io.github.tebben.kist.core.data.FolderBackupStatus
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.ui.engine.BackupUiState

/** The Backup line on the first Settings page: a problem first, then the newest backup of either kind. */
internal fun backupStatusWords(drive: FolderBackupStatus?, lastFileIso: String?): String = when {
    drive?.problem != null -> "Backup to Google Drive stopped"
    drive != null && drive.isOverdue() -> "No backup since ${momentInText(drive.lastRunIso.orEmpty())}"
    drive?.lastRunIso != null -> (if (drive.automatic) "Automatic" else "By hand") + ", last backup ${momentInText(drive.lastRunIso.orEmpty())}"
    drive != null -> if (drive.automatic) "Automatic, first one still to come" else "By hand, not made yet"
    lastFileIso != null -> "Last backup ${isoStampWords(lastFileIso.take(10))}"
    else -> "No backup yet"
}

@Composable
internal fun BackupSettings(
    container: KistContainer,
    onRestoreBackup: () -> Unit,
    onPlainExport: () -> Unit
) {
    val backupState by container.backupController.state.collectAsState()
    val plainState by container.plainExportController.state.collectAsState()
    val lastBackup by container.backupController.lastBackup.collectAsState()
    val lastPlain by container.plainExportController.lastExport.collectAsState()
    val drive = container.driveBackupController
    val driveState by drive.state.collectAsState()
    val driveBackup by drive.status.collectAsState()
    val running by drive.running.collectAsState()
    val waiting by drive.waiting.collectAsState(initial = false)
    val backupBusy = backupState is BackupUiState.Working || driveState is BackupUiState.Working
    val anyBusy = backupBusy || plainState is BackupUiState.Working

    SetBody(Modifier.padding(top = 14.dp)) {
        LaunchedEffect(Unit) { drive.refresh() }
        DriveBackupPage(
            state = driveBackup?.let { driveBackupUi(it, drive.account, running, lastBackup, waiting) },
            available = drive.isAvailable,
            onConnect = drive::connect,
            onSwitch = drive::setAutomatic,
            onBackUpNow = drive::backUpNow,
            onSolve = if (driveBackup?.signedOut == true) drive::signInAgain else drive::backUpNow,
            onOpen = { entry ->
                val version = driveBackup?.history?.firstOrNull { it.name == entry.id }
                if (version != null) drive.open(version) else onRestoreBackup()
            },
            onDisconnect = drive::disconnect
        )

        SetSubhead("Backup as a file")
        SetNote(
            "A complete, separate file with everything in it, locked with its own passphrase. Save it off " +
                "this phone: a computer, a USB stick, a drive of your own. Models stay out; download or import them again."
        )
        Column {
            SetFact("Last backup", lastBackup?.let { isoStampWords(it.atIso) } ?: "Not yet")
            lastBackup?.let {
                SetFact("It held", "${countWords(it.memoryCount, "memory", "memories")} · ${EuropeanFormat.formatBytes(it.bytes)}")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IxKey(
                "Make a file",
                container.backupController::startExport,
                Modifier.weight(1f),
                style = if (backupBusy) IxKeyStyle.OFF else IxKeyStyle.OUTLINE
            )
            IxKey(
                "Restore a file",
                onRestoreBackup,
                Modifier.weight(1f),
                style = if (backupBusy) IxKeyStyle.OFF else IxKeyStyle.OUTLINE
            )
        }
        SetNote("Lose the passphrase and the backup is lost (AES-256-GCM). Restoring replaces what is in Kist now, after it asks.")

        SetSubhead("Plain export")
        SetNote(
            "Every memory as a Markdown file with its date, Space, type, place and tags, and its photo or file next " +
                "to it. Opens in any notes app or text editor. Kist cannot read it back; use the backup for that."
        )
        Column {
            SetFact("Last export", lastPlain?.let { isoStampWords(it.atIso) } ?: "Not yet")
            lastPlain?.let {
                SetFact(
                    "It held",
                    "${countWords(it.memoryCount, "memory", "memories")} · ${countWords(it.mediaCount, "file")} · ${EuropeanFormat.formatBytes(it.bytes)}"
                )
            }
        }
        IxKey(
            "Export to a folder",
            onPlainExport,
            Modifier.fillMaxWidth(),
            icon = IxGlyph.FILE,
            style = if (anyBusy) IxKeyStyle.OFF else IxKeyStyle.OUTLINE
        )
        SetNote("The export is not encrypted: anyone who can open the folder can read it.")
    }
}
