package io.github.tebben.kist.ui.engine

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import io.github.tebben.kist.KistContainer
import io.github.tebben.kist.ui.KistAppState
import io.github.tebben.kist.ui.index.BackupDialogs
import io.github.tebben.kist.ui.index.IndexSettingsScreen

/**
 * Settings and everything it needs from the container: the system pickers for backup, restore and the Markdown
 * export, plus the backup and export dialogs (which stay up when Settings is closed mid-backup).
 */
@Composable
internal fun SettingsHost(
    container: KistContainer,
    state: KistAppState,
    visible: Boolean,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val backupState by container.backupController.state.collectAsState()
    val backupExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri -> container.backupController.onExportTargetPicked(uri) }
    val backupRestoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> container.backupController.onRestoreFilePicked(uri) }
    val folderState by container.folderBackupController.state.collectAsState()
    val backupFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> container.folderBackupController.onFolderPicked(uri) }
    val restoreFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> container.folderBackupController.onRestoreFolderPicked(uri) }
    val plainExportState by container.plainExportController.state.collectAsState()
    val plainExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> container.plainExportController.onFolderPicked(uri) }

    if (visible) {
        IndexSettingsScreen(
            container = container,
            state = state,
            onRestoreBackup = { backupRestoreLauncher.launch(arrayOf("*/*")) },
            onBackupFolder = { backupFolderLauncher.launch(null) },
            onRestoreFolder = { restoreFolderLauncher.launch(null) },
            onPlainExport = { plainExportLauncher.launch(null) },
            onDismiss = onDismiss
        )
    }

    // Outside the sheet so progress and results stay visible if Settings is closed mid-backup.
    BackupDialogs(
        state = backupState,
        onExportPassphrase = { passphrase ->
            container.backupController.setExportPassphrase(passphrase)
            backupExportLauncher.launch(container.backupController.suggestedFileName)
        },
        onRestorePassphrase = container.backupController::unlockRestore,
        onConfirmRestore = container.backupController::confirmRestore,
        onDismiss = container.backupController::dismiss,
        currentAppId = context.packageName
    )
    BackupDialogs(
        state = folderState,
        onExportPassphrase = {},
        onRestorePassphrase = { _, _ -> },
        onConfirmRestore = {},
        onDismiss = container.folderBackupController::dismiss,
        currentAppId = context.packageName,
        onFolderPassphrase = { asked, passphrase ->
            if (asked.forRestore) container.folderBackupController.unlockRestore(asked.uri, passphrase)
            else container.folderBackupController.setUp(asked.uri, asked.existing, passphrase)
        },
        onVersion = container.folderBackupController::restore
    )
    BackupDialogs(
        state = plainExportState,
        onExportPassphrase = {},
        onRestorePassphrase = { _, _ -> },
        onConfirmRestore = {},
        onDismiss = container.plainExportController::dismiss,
        currentAppId = context.packageName
    )
}
