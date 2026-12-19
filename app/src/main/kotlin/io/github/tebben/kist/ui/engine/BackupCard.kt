package io.github.tebben.kist.ui.engine

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.tebben.kist.core.engine.backup.BackupCrypto
import io.github.tebben.kist.core.engine.backup.BackupManifest
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.ui.components.FieldNote
import io.github.tebben.kist.ui.components.ActivityMeter
import io.github.tebben.kist.ui.components.FieldLabel
import io.github.tebben.kist.ui.components.FieldTextAction
import io.github.tebben.kist.ui.components.KeyCap
import io.github.tebben.kist.ui.components.Led
import io.github.tebben.kist.ui.components.SegmentMeter
import io.github.tebben.kist.ui.theme.LocalKistColors

/**
 * Local Engine **Backup** card (roadmap 4.2, ADR 0014): export the vault to one encrypted file the user saves
 * anywhere through the system picker, or restore one. Orange keys write; the restore confirmation is red
 * because it replaces the vault.
 */
@Composable
fun BackupCard(
    lastBackup: LastBackupInfo?,
    busy: Boolean,
    onExport: () -> Unit,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("ENCRYPTED BACKUP", style = MaterialTheme.typography.labelSmall, color = colors.ink, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (lastBackup == null) "NO BACKUP YET" else "LAST ${lastBackup.atIso.toStamp()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    fontWeight = FontWeight.Bold
                )
                Led(color = if (lastBackup != null) colors.ledGreen else colors.border, blinking = busy)
            }
        }
        Text(
            text = "One file with every memory, photo, file, place and your edits, locked with a passphrase. " +
                "Save it off this phone (Drive, a computer, a USB stick). Models stay out; download or import them again.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            KeyCap(
                color = colors.signal,
                armed = false,
                enabled = !busy,
                onClick = onExport,
                modifier = Modifier.weight(1f).height(42.dp)
            ) { ink ->
                Text("↓ export", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
            }
            KeyCap(
                color = colors.signal,
                armed = false,
                enabled = !busy,
                onClick = onRestore,
                modifier = Modifier.weight(1f).height(42.dp)
            ) { ink ->
                Text("↑ restore", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
            }
        }
        if (lastBackup != null) {
            HorizontalDivider(thickness = 1.dp, color = colors.border)
            Text(
                text = "${lastBackup.memoryCount} MEMORIES · ${EuropeanFormat.formatBytes(lastBackup.bytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted
            )
        }
        FieldNote("Lose the passphrase and the backup is lost (AES-256-GCM).")
    }
}

/** The dialog for [state], if any. */
@Composable
fun BackupDialogs(
    state: BackupUiState,
    onExportPassphrase: (String) -> Unit,
    onRestorePassphrase: (android.net.Uri, String) -> Unit,
    onConfirmRestore: (io.github.tebben.kist.core.data.RestorePreview) -> Unit,
    onDismiss: () -> Unit,
    currentAppId: String
) {
    when (state) {
        BackupUiState.Idle -> Unit
        BackupUiState.AskExportPassphrase -> ExportPassphraseDialog(onConfirm = onExportPassphrase, onDismiss = onDismiss)
        is BackupUiState.AskRestorePassphrase -> RestorePassphraseDialog(
            error = state.error,
            onConfirm = { onRestorePassphrase(state.uri, it) },
            onDismiss = onDismiss
        )
        is BackupUiState.Working -> BackupWorkingDialog(state)
        is BackupUiState.ConfirmRestore -> ConfirmRestoreDialog(
            manifest = state.preview.manifest,
            currentMemoryCount = state.preview.currentMemoryCount,
            missingMediaCount = state.preview.missingMediaCount,
            currentAppId = currentAppId,
            onConfirm = { onConfirmRestore(state.preview) },
            onDismiss = onDismiss
        )
        is BackupUiState.Done -> BackupMessageDialog(state.title, state.message, isError = false, onDismiss = onDismiss)
        is BackupUiState.Failed -> BackupMessageDialog(state.title, state.message, isError = true, onDismiss = onDismiss)
    }
}

@Composable
fun ExportPassphraseDialog(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    BackupDialogFrame(onDismiss = onDismiss) { ExportPassphraseContent(onConfirm, onDismiss) }
}

/** Body of [ExportPassphraseDialog]; separate so JVM screenshots can render it without a dialog window. */
@Composable
internal fun ExportPassphraseContent(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    val colors = LocalKistColors.current
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val longEnough = first.length >= BackupCrypto.MIN_PASSPHRASE_LENGTH
    val matches = first == second
    DialogSurface {
        DialogTitle("ENCRYPT BACKUP", led = colors.signal)
        Text(
            text = "Choose a passphrase for this backup. Four or five random words work well.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )
        WarningPanel(
            "Kist cannot recover it. Without the passphrase nobody can open the backup, not even you. " +
                "Write it down or keep it in a password manager."
        )
        FieldLabel("PASSPHRASE")
        PassphraseInput(first, { first = it }, visible, "at least ${BackupCrypto.MIN_PASSPHRASE_LENGTH} characters")
        FieldLabel("REPEAT")
        PassphraseInput(second, { second = it }, visible, "type it again")
        Text(
            text = when {
                first.isEmpty() -> " "
                !longEnough -> "${first.length} / ${BackupCrypto.MIN_PASSPHRASE_LENGTH} CHARACTERS"
                second.isNotEmpty() && !matches -> "THE TWO DO NOT MATCH"
                else -> "${first.length} CHARACTERS"
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (second.isNotEmpty() && !matches) colors.danger else colors.muted
        )
        DialogActions(
            leading = { FieldTextAction(if (visible) "HIDE" else "SHOW", onClick = { visible = !visible }) },
            confirmLabel = "CHOOSE FILE",
            confirmColor = colors.signal,
            confirmEnabled = longEnough && matches,
            onConfirm = { onConfirm(first) },
            onDismiss = onDismiss
        )
    }
}

@Composable
fun RestorePassphraseDialog(error: String?, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    BackupDialogFrame(onDismiss = onDismiss) { RestorePassphraseContent(error, onConfirm, onDismiss) }
}

/** Body of [RestorePassphraseDialog]. */
@Composable
internal fun RestorePassphraseContent(error: String?, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    val colors = LocalKistColors.current
    var value by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    DialogSurface {
        DialogTitle("UNLOCK BACKUP", led = colors.signal)
        Text(
            text = "Enter the passphrase you chose when you made this backup. Kist checks the whole file before it changes anything.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )
        FieldLabel("PASSPHRASE")
        PassphraseInput(value, { value = it }, visible, "passphrase")
        if (error != null) {
            Text(error.uppercase(), style = MaterialTheme.typography.labelSmall, color = colors.danger)
        }
        DialogActions(
            leading = { FieldTextAction(if (visible) "HIDE" else "SHOW", onClick = { visible = !visible }) },
            confirmLabel = "UNLOCK",
            confirmColor = colors.signal,
            confirmEnabled = value.isNotEmpty(),
            onConfirm = { onConfirm(value) },
            onDismiss = onDismiss
        )
    }
}

@Composable
fun ConfirmRestoreDialog(
    manifest: BackupManifest,
    currentMemoryCount: Int,
    missingMediaCount: Int,
    currentAppId: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalKistColors.current
    BackupDialogFrame(onDismiss = onDismiss) { DialogSurface {
        DialogTitle("REPLACE VAULT?", led = colors.danger)
        Column(modifier = Modifier.fillMaxWidth()) {
            InfoRow("MADE", manifest.createdAtIso.toStamp())
            InfoRow("FROM", appLabel(manifest.sourceAppId, currentAppId) + manifest.sourceAppVersion.let { if (it.isBlank()) "" else " $it" })
            InfoRow("MEMORIES", "${manifest.memoryCount}")
            InfoRow("FILES", "${manifest.mediaCount} · ${EuropeanFormat.formatBytes(manifest.mediaBytes)}")
            InfoRow("ON THIS PHONE NOW", "$currentMemoryCount MEMORIES", highlight = currentMemoryCount > 0)
        }
        Text(
            text = buildString {
                append("The backup replaces everything in this vault")
                if (currentMemoryCount > 0) append(", including the $currentMemoryCount memories here now")
                append(". Models, App lock and your Hugging Face token stay as they are. Kist restarts when it is done.")
            },
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )
        if (missingMediaCount > 0) {
            WarningPanel("$missingMediaCount memories in this backup point to files that are not in it. Their text is kept.")
        }
        DialogActions(
            confirmLabel = "RESTORE",
            confirmColor = colors.danger,
            onConfirm = onConfirm,
            onDismiss = onDismiss
        )
    } }
}

@Composable
fun BackupWorkingDialog(state: BackupUiState.Working) {
    val colors = LocalKistColors.current
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        DialogSurface {
            DialogTitle(state.title.uppercase(), led = colors.signal, blinking = true)
            if (state.fraction != null) {
                SegmentMeter(fraction = state.fraction, color = colors.signal)
            } else {
                ActivityMeter(busy = true, color = colors.signal)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(state.step, style = MaterialTheme.typography.labelSmall, color = colors.muted)
                if (state.fraction != null) {
                    Text(
                        "${(state.fraction * 100).toInt()} %",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.ink,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Text(
                text = "Keep Kist open until this finishes.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted
            )
        }
    }
}

@Composable
fun BackupMessageDialog(title: String, message: String, isError: Boolean, onDismiss: () -> Unit) {
    val colors = LocalKistColors.current
    BackupDialogFrame(onDismiss = onDismiss) { DialogSurface {
        DialogTitle(title.uppercase(), led = if (isError) colors.danger else colors.ledGreen)
        Text(text = message, style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        Row(modifier = Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            ActionButton(label = "OK", color = colors.signal, enabled = true, onClick = onDismiss)
        }
    } }
}

// --- building blocks ---

@Composable
private fun BackupDialogFrame(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        content()
    }
}

@Composable
private fun DialogSurface(content: @Composable () -> Unit) {
    val colors = LocalKistColors.current
    Surface(shape = RoundedCornerShape(10.dp), color = colors.card, border = BorderStroke(1.dp, colors.border)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun DialogTitle(text: String, led: Color, blinking: Boolean = false) {
    val colors = LocalKistColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Led(color = led, blinking = blinking)
        Text(text, style = MaterialTheme.typography.labelMedium, color = colors.ink, fontWeight = FontWeight.Bold)
    }
}

/** Hairline panel for the one thing the user must not miss. */
@Composable
private fun WarningPanel(text: String) {
    val colors = LocalKistColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.recessed)
            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
            .padding(10.dp)
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = colors.ink)
    }
}

@Composable
private fun PassphraseInput(value: String, onValueChange: (String) -> Unit, visible: Boolean, placeholder: String) {
    val colors = LocalKistColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.recessed)
            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        if (value.isEmpty()) {
            Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.ink),
            cursorBrush = SolidColor(colors.signal),
            singleLine = true,
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String, highlight: Boolean = false) {
    val colors = LocalKistColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.muted)
        Text(
            value,
            style = MaterialTheme.typography.labelMedium,
            color = if (highlight) colors.danger else colors.ink,
            fontWeight = FontWeight.Bold
        )
    }
    HorizontalDivider(thickness = 1.dp, color = colors.border)
}

@Composable
private fun DialogActions(
    confirmLabel: String,
    confirmColor: Color,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmEnabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        leading?.invoke()
        Spacer(Modifier.weight(1f))
        FieldTextAction(label = "CANCEL", onClick = onDismiss)
        Spacer(Modifier.width(8.dp))
        ActionButton(label = confirmLabel, color = confirmColor, enabled = confirmEnabled, onClick = onConfirm)
    }
}

@Composable
private fun ActionButton(label: String, color: Color, enabled: Boolean, onClick: () -> Unit) {
    val colors = LocalKistColors.current
    Surface(
        modifier = Modifier.clip(RoundedCornerShape(7.dp)).clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(7.dp),
        color = if (enabled) color else colors.border
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = colors.onKey,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}

/** `2026-12-16T21:40:00` → `2026-12-16 21:40`. */
internal fun String.toStamp(): String = replace('T', ' ').take(16)

private fun appLabel(sourceAppId: String, currentAppId: String): String {
    val name = if (sourceAppId.endsWith(".debug")) "KIST DEV" else if (sourceAppId.startsWith("io.github.tebben.kist")) "KIST" else sourceAppId
    return if (sourceAppId == currentAppId) "$name (THIS APP)" else name
}

/**
 * Local Engine **Plain export** card (ADR 0024): every memory as a Markdown file with its photo or file next to it,
 * in a new folder inside one the user picks. Unlike [BackupCard] it is not encrypted and cannot be restored; it is
 * the way out of Kist into any notes app.
 */
@Composable
fun PlainExportCard(
    lastExport: LastPlainExportInfo?,
    busy: Boolean,
    onExport: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("PLAIN EXPORT", style = MaterialTheme.typography.labelSmall, color = colors.ink, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (lastExport == null) "NOT EXPORTED YET" else "LAST ${lastExport.atIso.toStamp()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    fontWeight = FontWeight.Bold
                )
                Led(color = if (lastExport != null) colors.ledGreen else colors.border, blinking = busy)
            }
        }
        Text(
            text = "Every memory as a Markdown file with its date, space, type, place and tags, and its photo or file " +
                "next to it. Opens in any notes app or text editor. Kist cannot read it back; use the backup for that.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )
        KeyCap(
            color = colors.signal,
            armed = false,
            enabled = !busy,
            onClick = onExport,
            modifier = Modifier.fillMaxWidth().height(42.dp)
        ) { ink ->
            Text("↓ export to folder", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
        }
        if (lastExport != null) {
            HorizontalDivider(thickness = 1.dp, color = colors.border)
            Text(
                text = "${lastExport.memoryCount} MEMORIES · ${lastExport.mediaCount} FILES · " +
                    EuropeanFormat.formatBytes(lastExport.bytes),
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted
            )
        }
        FieldNote("Not encrypted: anyone with the folder can read it.")
    }
}
