package io.github.tebben.kist.ui.index

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.data.FolderRestoreSource
import io.github.tebben.kist.core.data.FolderVersion
import io.github.tebben.kist.core.data.RestorePreview
import io.github.tebben.kist.core.engine.backup.BackupCrypto
import io.github.tebben.kist.core.engine.backup.BackupManifest
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.ui.engine.BackupUiState

/**
 * The sheet for [state], if any: every step of a backup, a restore or a plain export comes up from the bottom as
 * one sheet with a heavy title, what it needs to say, and its keys at the foot.
 */
@Composable
fun BackupDialogs(
    state: BackupUiState,
    onExportPassphrase: (String) -> Unit,
    onRestorePassphrase: (Uri, String) -> Unit,
    onConfirmRestore: (RestorePreview) -> Unit,
    onDismiss: () -> Unit,
    currentAppId: String,
    onFolderPassphrase: (BackupUiState.AskFolderPassphrase, String) -> Unit = { _, _ -> },
    onVersion: (FolderRestoreSource, FolderVersion) -> Unit = { _, _ -> }
) {
    when (state) {
        BackupUiState.Idle -> Unit
        BackupUiState.AskExportPassphrase -> IxDialog(onDismiss) { ExportPassphraseContent(onExportPassphrase, onDismiss) }
        is BackupUiState.AskRestorePassphrase -> IxDialog(onDismiss) {
            RestorePassphraseContent(state.error, { onRestorePassphrase(state.uri, it) }, onDismiss)
        }
        is BackupUiState.AskFolderPassphrase -> IxDialog(onDismiss) {
            val onConfirm = { passphrase: String -> onFolderPassphrase(state, passphrase) }
            if (state.existing) RestorePassphraseContent(state.error, onConfirm, onDismiss, folderText(state.forRestore))
            else ExportPassphraseContent(onConfirm, onDismiss, confirm = "Start backup")
        }
        is BackupUiState.PickVersion -> IxDialog(onDismiss) {
            PickVersionContent(state.source.versions, { onVersion(state.source, it) }, onDismiss)
        }
        // Work in progress cannot be dismissed: neither Back nor a tap outside closes it.
        is BackupUiState.Working -> IxDialog(onDismiss = {}) { BackupWorkingContent(state) }
        is BackupUiState.ConfirmRestore -> IxDialog(onDismiss) {
            ConfirmRestoreContent(
                manifest = state.preview.manifest,
                currentMemoryCount = state.preview.currentMemoryCount,
                missingMediaCount = state.preview.missingMediaCount,
                currentAppId = currentAppId,
                onConfirm = { onConfirmRestore(state.preview) },
                onDismiss = onDismiss
            )
        }
        is BackupUiState.Done -> IxDialog(onDismiss) { BackupMessageContent(state.title, state.message, isError = false, onDismiss = onDismiss) }
        is BackupUiState.Failed -> IxDialog(onDismiss) { BackupMessageContent(state.title, state.message, isError = true, onDismiss = onDismiss) }
    }
}

/** Choosing the passphrase of a new backup, twice. The bodies are separate so screenshots can render them in place. */
@Composable
internal fun ExportPassphraseContent(onConfirm: (String) -> Unit, onDismiss: () -> Unit, confirm: String = "Choose file") {
    val c = LocalIndexColors.current
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val longEnough = first.length >= BackupCrypto.MIN_PASSPHRASE_LENGTH
    val matches = first == second
    SheetTitle("Encrypt the backup")
    SheetText("Choose a passphrase for this backup. Four or five random words work well.")
    SheetWarning(
        "Kist cannot recover it. Without the passphrase nobody can open the backup, not even you. " +
            "Write it down or keep it in a password manager."
    )
    PassphraseLabel("Passphrase", visible) { visible = !visible }
    PassphraseField(first, { first = it }, visible, "At least ${BackupCrypto.MIN_PASSPHRASE_LENGTH} characters")
    IxLabel("Repeat", modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
    PassphraseField(second, { second = it }, visible, "Type it again")
    val mismatch = second.isNotEmpty() && !matches
    IxLabel(
        when {
            first.isEmpty() -> " "
            !longEnough -> "${first.length} / ${BackupCrypto.MIN_PASSPHRASE_LENGTH} characters"
            mismatch -> "The two do not match"
            else -> "${first.length} characters"
        },
        modifier = Modifier.padding(top = 8.dp),
        color = if (mismatch) c.accentInk else c.ink3
    )
    SheetKeys(confirm, enabled = longEnough && matches, onConfirm = { onConfirm(first) }, onDismiss = onDismiss)
}

/** Entering the passphrase of a backup that is being restored; [error] is what went wrong the last time. */
@Composable
internal fun RestorePassphraseContent(
    error: String?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    text: String = "Enter the passphrase you chose when you made this backup. Kist checks the whole file before it changes anything."
) {
    val c = LocalIndexColors.current
    var value by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    SheetTitle("Unlock the backup")
    SheetText(text)
    PassphraseLabel("Passphrase", visible) { visible = !visible }
    PassphraseField(value, { value = it }, visible, "Passphrase")
    // A whole sentence, so it is set as one and not in capitals.
    if (error != null) Text(error, style = Ix.body.copy(fontWeight = FontWeight(600)), color = c.accentInk, modifier = Modifier.padding(top = 8.dp))
    SheetKeys("Unlock", enabled = value.isNotEmpty(), onConfirm = { onConfirm(value) }, onDismiss = onDismiss)
}

private fun folderText(forRestore: Boolean): String =
    if (forRestore) "Enter the passphrase of the backup in this folder. You choose a version next."
    else "This folder already has a Kist backup. Enter its passphrase to carry on with it. Nothing in it is lost."

/** The versions in a backup folder, newest first; tapping one opens it. */
@Composable
internal fun PickVersionContent(versions: List<FolderVersion>, onPick: (FolderVersion) -> Unit, onDismiss: () -> Unit) {
    SheetTitle("Choose a version")
    SheetText("Kist opens and checks it first, and asks before it replaces anything.")
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
        versions.forEachIndexed { index, version ->
            if (index > 0) IxRule(thick = 1.dp, color = LocalIndexColors.current.hair)
            val manifest = version.manifest
            Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { onPick(version) }.padding(vertical = 11.dp)) {
                Text(isoStampWords(manifest.createdAtIso), style = Ix.title, color = LocalIndexColors.current.ink)
                IxLabel(
                    "${countWords(manifest.memoryCount, "memory", "memories")} · ${countWords(manifest.mediaCount, "file")} · " +
                        EuropeanFormat.formatBytes(manifest.mediaBytes),
                    Modifier.padding(top = 3.dp)
                )
            }
        }
    }
    IxKey("Cancel", onDismiss, Modifier.fillMaxWidth().padding(top = 16.dp))
}

/** The last question before a restore: what is in the backup, and what it replaces here. */
@Composable
internal fun ConfirmRestoreContent(
    manifest: BackupManifest,
    currentMemoryCount: Int,
    missingMediaCount: Int,
    currentAppId: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    SheetTitle("Replace everything here?")
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        SetFact("Made", isoStampWords(manifest.createdAtIso))
        SetFact("From", appLabel(manifest.sourceAppId, currentAppId) + manifest.sourceAppVersion.let { if (it.isBlank()) "" else " $it" })
        SetFact("Memories", groupedCount(manifest.memoryCount))
        SetFact("Files", "${groupedCount(manifest.mediaCount)} · ${EuropeanFormat.formatBytes(manifest.mediaBytes)}")
        SetFact("On this phone now", countWords(currentMemoryCount, "memory", "memories"), alert = currentMemoryCount > 0)
    }
    SheetText(
        buildString {
            append("The backup replaces everything in this vault")
            if (currentMemoryCount > 0) append(", including the $currentMemoryCount memories here now")
            append(". Models, App lock and your Hugging Face token stay as they are. Kist restarts when it is done.")
        }
    )
    if (missingMediaCount > 0) {
        SheetWarning("${countWords(missingMediaCount, "photo or file", "photos or files")} could not be read from this backup. The text of those memories is kept.")
    }
    // Replacing the vault is not the orange everyday action: it is set in ink, like every other delete.
    SheetKeys("Restore", enabled = true, onConfirm = onConfirm, onDismiss = onDismiss, style = IxKeyStyle.FILLED)
}

/** Work in progress: the running rule, the step, and how far it is when that is known. */
@Composable
internal fun BackupWorkingContent(state: BackupUiState.Working) {
    val c = LocalIndexColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(state.title, style = Ix.heavy(26f, -0.03f), color = c.ink, modifier = Modifier.weight(1f))
        if (state.fraction != null) Text("${(state.fraction * 100).toInt()} %", style = Ix.heavy(26f, -0.03f), color = c.ink)
        else IxBlink()
    }
    if (state.fraction != null) SetProgress(state.fraction, Modifier.padding(top = 12.dp)) else IxWorkingRule(Modifier.padding(top = 12.dp))
    IxLabel(state.step, modifier = Modifier.padding(top = 8.dp), maxLines = 2)
    SheetText("Keep Kist open until this finishes.")
}

/** How it ended: done, or what went wrong. */
@Composable
internal fun BackupMessageContent(title: String, message: String, isError: Boolean, onDismiss: () -> Unit) {
    val c = LocalIndexColors.current
    if (isError) IxLabel("Not done", modifier = Modifier.padding(bottom = 4.dp), color = c.accentInk)
    SheetTitle(title)
    SheetText(message)
    IxKey("OK", onDismiss, Modifier.fillMaxWidth().padding(top = 16.dp), style = if (isError) IxKeyStyle.OUTLINE else IxKeyStyle.PRIMARY)
}

// --- parts ---

@Composable
private fun SheetTitle(text: String) {
    Text(text, style = Ix.heavy(26f, -0.03f), color = LocalIndexColors.current.ink)
}

@Composable
private fun SheetText(text: String) {
    Text(text, style = Ix.body, color = LocalIndexColors.current.ink2, modifier = Modifier.padding(top = 8.dp))
}

/** The one thing the user must not miss: set in ink behind a heavy orange rule, not in a box. */
@Composable
private fun SheetWarning(text: String) {
    val c = LocalIndexColors.current
    Row(Modifier.fillMaxWidth().padding(top = 12.dp).height(IntrinsicSize.Min)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(c.accent))
        Text(text, style = Ix.body.copy(fontWeight = FontWeight(600)), color = c.ink, modifier = Modifier.padding(start = 10.dp))
    }
}

/** The field's label with the Show / Hide switch for everything typed on the sheet. */
@Composable
private fun PassphraseLabel(text: String, visible: Boolean, onToggle: () -> Unit) {
    val c = LocalIndexColors.current
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.Bottom) {
        IxLabel(text, modifier = Modifier.weight(1f).padding(bottom = 6.dp))
        Text(
            if (visible) "HIDE" else "SHOW",
            style = Ix.label.copy(fontWeight = FontWeight(600), textDecoration = TextDecoration.Underline),
            color = c.ink,
            modifier = Modifier.clickable(role = Role.Button, onClick = onToggle).padding(start = 12.dp, top = 10.dp, bottom = 6.dp)
        )
    }
}

@Composable
private fun PassphraseField(value: String, onValueChange: (String) -> Unit, visible: Boolean, placeholder: String) {
    val c = LocalIndexColors.current
    Box(
        modifier = Modifier.fillMaxWidth().height(48.dp).border(IxStroke.tile, c.line).padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (value.isEmpty()) Text(placeholder, style = Ix.field, color = c.ink3, maxLines = 1)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = Ix.field.copy(color = c.ink),
            cursorBrush = SolidColor(c.accent),
            singleLine = true,
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** Cancel and the one action, side by side at the foot of the sheet. */
@Composable
private fun SheetKeys(confirm: String, enabled: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit, style: IxKeyStyle = IxKeyStyle.PRIMARY) {
    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IxKey("Cancel", onDismiss, Modifier.weight(1f))
        IxKey(confirm, onConfirm, Modifier.weight(1.4f), style = if (enabled) style else IxKeyStyle.OFF)
    }
}

private fun appLabel(sourceAppId: String, currentAppId: String): String {
    val name = if (sourceAppId.endsWith(".debug")) "Kist Dev" else if (sourceAppId.startsWith("io.github.tebben.kist")) "Kist" else sourceAppId
    return if (sourceAppId == currentAppId) "$name (this app)" else name
}
