package io.github.tebben.kist.ui.index

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.KistContainer
import io.github.tebben.kist.core.data.FolderBackupStatus
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.ui.engine.BackupUiState
import io.github.tebben.kist.ui.engine.isOverdue

/** The Backup line on the first Settings page: a problem first, then the newest backup of either kind. */
internal fun backupStatusWords(folder: FolderBackupStatus?, lastFileIso: String?): String = when {
    folder?.problem != null -> "Automatic backup failed"
    folder != null && folder.isOverdue() -> "No automatic backup since ${isoStampWords(folder.lastCheckedIso.orEmpty().take(10))}"
    folder?.lastCheckedIso != null -> "Automatic, last ${isoStampWords(folder.lastCheckedIso.orEmpty().take(10))}"
    folder != null -> "Automatic, not made yet"
    lastFileIso != null -> "Last backup ${isoStampWords(lastFileIso.take(10))}"
    else -> "No backup yet"
}

/** The automatic backup to a folder: what it is while off, how it is doing while on. */
@Composable
internal fun AutomaticBackup(
    status: FolderBackupStatus?,
    busy: Boolean,
    onChooseFolder: () -> Unit,
    onBackUpNow: () -> Unit,
    onRestore: () -> Unit,
    onTurnOff: () -> Unit
) {
    val primary = if (busy) IxKeyStyle.OFF else IxKeyStyle.PRIMARY
    val outline = if (busy) IxKeyStyle.OFF else IxKeyStyle.OUTLINE
    Text("Automatic backup", style = Ix.title, color = LocalIndexColors.current.ink)
    if (status == null) {
        SetNote(
            "Once a day while the phone charges, Kist adds what is new to a folder you choose, encrypted with a " +
                "passphrase. Each photo is written once, so it stays quick."
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IxKey("Choose a folder", onChooseFolder, Modifier.weight(1f), style = primary)
            IxKey("Restore one", onRestore, Modifier.weight(1f), style = outline)
        }
        SetNote("A folder on this phone is lost with the phone. Pick one that another app syncs, or a card or USB stick.")
        return
    }
    // A day on which nothing changed makes no new version, but it was looked at.
    val checkedLater = status.lastCheckedIso != null && status.lastCheckedIso?.take(10) != status.lastVersionIso?.take(10)
    Column {
        SetFact("Folder", status.folderName)
        SetFact("Last backup", status.lastVersionIso?.let(::isoStampWords) ?: "Not yet", alert = !checkedLater && status.isOverdue())
        if (status.lastVersionIso != null) {
            SetFact("It held", "${countWords(status.memoryCount, "memory", "memories")} · ${countWords(status.fileCount, "file")}")
        }
        if (checkedLater) {
            SetFact("Last checked", isoStampWords(status.lastCheckedIso.orEmpty()), alert = status.isOverdue())
        }
    }
    status.problem?.let { SetNote(it, alert = true) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IxKey("Back up now", onBackUpNow, Modifier.weight(1f), style = primary)
        IxKey("Restore one", onRestore, Modifier.weight(1f), style = outline)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IxKey("Change folder", onChooseFolder, Modifier.weight(1f), style = outline)
        IxKey("Turn off", onTurnOff, Modifier.weight(1f), style = outline)
    }
    SetNote(
        "Runs once a day while the phone charges. It keeps the last 7 days and one version a week for 4 weeks. Turning " +
            "it off leaves the backup in the folder. On another phone you need the passphrase."
    )
}

@Composable
internal fun BackupSettings(
    container: KistContainer,
    onRestoreBackup: () -> Unit,
    onBackupFolder: () -> Unit,
    onRestoreFolder: () -> Unit,
    onPlainExport: () -> Unit
) {
    val backupState by container.backupController.state.collectAsState()
    val plainState by container.plainExportController.state.collectAsState()
    val lastBackup by container.backupController.lastBackup.collectAsState()
    val lastPlain by container.plainExportController.lastExport.collectAsState()
    val folderState by container.folderBackupController.state.collectAsState()
    val folderBackup by container.folderBackupController.status.collectAsState()
    val backupBusy = backupState is BackupUiState.Working || folderState is BackupUiState.Working
    val anyBusy = backupBusy || plainState is BackupUiState.Working

    SetBody(Modifier.padding(top = 14.dp)) {
        AutomaticBackup(
            status = folderBackup,
            busy = backupBusy,
            onChooseFolder = onBackupFolder,
            onBackUpNow = container.folderBackupController::backUpNow,
            onRestore = if (folderBackup == null) onRestoreFolder else container.folderBackupController::startRestore,
            onTurnOff = container.folderBackupController::turnOff
        )

        SetSubhead("One backup file")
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
                "Make a backup",
                container.backupController::startExport,
                Modifier.weight(1f),
                style = if (backupBusy) IxKeyStyle.OFF else IxKeyStyle.OUTLINE
            )
            IxKey(
                "Restore one",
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
