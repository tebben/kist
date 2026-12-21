package io.github.tebben.kist.ui.index

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.tebben.kist.BuildConfig
import io.github.tebben.kist.KistContainer
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.lock.LockTimeout
import io.github.tebben.kist.ui.KistAppState
import io.github.tebben.kist.ui.engine.BackupUiState
import io.github.tebben.kist.ui.theme.ThemeMode
import kotlinx.coroutines.launch

private enum class SetGroup(val title: String) {
    LOOK("Look"),
    AI("On-device AI"),
    PLACES("Places"),
    REMINDERS("Reminders"),
    PRIVACY("Privacy"),
    BACKUP("Backup and export")
}

/**
 * Settings in the Index look: six groups in plain words, each with what it is set to now. A group opens as its own
 * page.
 *
 * [onRestoreBackup] and [onPlainExport] open the system pickers, which the caller owns together with the backup
 * dialogs so those stay up when Settings is closed mid-backup.
 */
@Composable
internal fun IndexSettingsScreen(
    container: KistContainer,
    state: KistAppState,
    onRestoreBackup: () -> Unit,
    onPlainExport: () -> Unit,
    onDismiss: () -> Unit
) {
    var group by rememberSaveable { mutableStateOf<SetGroup?>(null) }
    Dialog(
        // Back leaves a group first, then Settings.
        onDismissRequest = { if (group != null) group = null else onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)
    ) {
        val c = LocalIndexColors.current
        val models by container.modelManager.models.collectAsStateWithLifecycle()
        val themeMode by container.themeMode.collectAsState()
        val lockState by container.appLock.state.collectAsState()
        val lastBackup by container.backupController.lastBackup.collectAsState()
        val places = rememberPlacesBinding(container, onPlacesChanged = { state.scope.launch { state.refresh() } })
        val reminders = rememberRemindersBinding(container)

        Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
            val open = group
            PageHeader("", open?.title ?: "Settings", {})
            IxRule()

            // Each page keeps its own scroll position.
            key(open) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
                    when (open) {
                        null -> {
                            val rows = listOf(
                                Triple(SetGroup.LOOK, lookStatus(themeMode), false),
                                Triple(SetGroup.AI, aiStatus(models, state.vaultStats.pendingLlmEnrichmentCount), false),
                                Triple(SetGroup.PLACES, places.status, false),
                                Triple(SetGroup.REMINDERS, reminders.status, reminders.blocked),
                                Triple(
                                    SetGroup.PRIVACY,
                                    when {
                                        !lockState.deviceSecure -> "App lock off, the phone has no screen lock"
                                        lockState.enabled -> "App lock on"
                                        else -> "App lock off"
                                    },
                                    false
                                ),
                                Triple(
                                    SetGroup.BACKUP,
                                    lastBackup?.let { "Last backup ${isoStampWords(it.atIso.take(10))}" } ?: "No backup yet",
                                    false
                                )
                            )
                            rows.forEachIndexed { index, (item, status, alert) ->
                                if (index > 0) SetHair()
                                SetRow(item.title, status, { group = item }, large = true, alert = alert)
                            }
                            IxRule(Modifier.padding(horizontal = 16.dp), thick = 1.dp, color = c.hair)
                            IxLabel(
                                "Kist ${BuildConfig.VERSION_NAME} · everything stays on this phone",
                                Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                                maxLines = 2
                            )
                        }

                        SetGroup.LOOK -> LookSettings(themeMode, container::setThemeMode)
                        SetGroup.AI -> AiSettings(container, state)
                        SetGroup.PLACES -> PlacesSettings(places)
                        SetGroup.REMINDERS -> RemindersSettings(reminders)
                        SetGroup.PRIVACY -> PrivacySettings(container)
                        SetGroup.BACKUP -> BackupSettings(container, onRestoreBackup, onPlainExport)
                    }
                }
            }
            PageFoot(if (open == null) "Back" else "Settings", { if (open != null) group = null else onDismiss() })
        }
    }
}

private fun lookStatus(theme: ThemeMode): String = when (theme) {
    ThemeMode.SYSTEM -> "Follows the phone"
    ThemeMode.LIGHT -> "Light"
    ThemeMode.DARK -> "Dark"
}

@Composable
private fun LookSettings(
    themeMode: ThemeMode,
    onSelectThemeMode: (ThemeMode) -> Unit
) {
    SetBody(Modifier.padding(top = 14.dp)) {
        SetLabel("Theme")
        SetChoice(
            options = listOf(ThemeMode.SYSTEM to "Phone setting", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark"),
            selected = themeMode,
            onSelect = onSelectThemeMode
        )
        SetNote("Phone setting follows Android's light or dark mode.")
    }
}

@Composable
private fun PrivacySettings(container: KistContainer) {
    val lock by container.appLock.state.collectAsState()
    SetBody(Modifier.padding(top = 14.dp)) {
        SetSwitch("App lock", on = lock.enabled, onChange = container.appLock::setEnabled, canTurnOn = lock.deviceSecure)
        SetNote(
            if (lock.deviceSecure) {
                "Asks for your fingerprint, face or screen lock when you open Kist or come back to it."
            } else {
                "Set a PIN, pattern or password in Android settings first. Kist unlocks with the phone's own lock."
            },
            alert = !lock.deviceSecure
        )
        SetLabel("Lock after leaving Kist for")
        SetChoice(
            options = LockTimeout.entries.map { it to it.label.replaceFirstChar { ch -> ch.uppercase() } },
            selected = lock.timeout,
            onSelect = container.appLock::setTimeout,
            enabled = lock.enabled
        )
        SetNote(
            "The camera, the pickers and the viewers always get 5 min." +
                if (BuildConfig.DEBUG) " Dev build: off by default." else ""
        )
    }
}

@Composable
private fun BackupSettings(container: KistContainer, onRestoreBackup: () -> Unit, onPlainExport: () -> Unit) {
    val backupState by container.backupController.state.collectAsState()
    val plainState by container.plainExportController.state.collectAsState()
    val lastBackup by container.backupController.lastBackup.collectAsState()
    val lastPlain by container.plainExportController.lastExport.collectAsState()
    val backupBusy = backupState is BackupUiState.Working
    val anyBusy = backupBusy || plainState is BackupUiState.Working

    SetBody(Modifier.padding(top = 14.dp)) {
        Text("Encrypted backup", style = Ix.title, color = LocalIndexColors.current.ink)
        SetNote(
            "One file with every memory, photo, file, place and your edits, locked with a passphrase. Save it off " +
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
                style = if (backupBusy) IxKeyStyle.OFF else IxKeyStyle.PRIMARY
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
