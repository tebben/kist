package io.github.tebben.kist.ui.index

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** Who made a backup. The words and the icon say it, not a colour: colour is for Spaces and the action. */
enum class BackupOrigin(val label: String, internal val glyph: IxGlyph) {
    AUTOMATIC("Automatic", IxGlyph.CLOCK),
    BY_HAND("By hand", IxGlyph.CHECK),
    FILE("By hand, as a file", IxGlyph.FILE)
}

/** One line of the backup list: when, who made it, and what was new in it. */
data class BackupEntry(val id: String, val at: String, val origin: BackupOrigin, val detail: String)

/** The automatic backup as Settings shows it. */
data class DriveBackupUi(
    val account: String,
    val on: Boolean,
    val last: String,
    val next: String,
    /** While a backup runs: what it is doing and how far it is. */
    val running: Pair<String, Float>? = null,
    /** What went wrong, and the key that solves it. */
    val problem: Pair<String, String>? = null,
    val entries: List<BackupEntry> = emptyList()
)

/** Everything about the backup on Google Drive; `null` [state] is before signing in. */
@Composable
internal fun DriveBackupPage(
    state: DriveBackupUi?,
    onConnect: () -> Unit,
    onSwitch: (Boolean) -> Unit,
    onBackUpNow: () -> Unit,
    onSolve: () -> Unit,
    onOpen: (BackupEntry) -> Unit
) {
    if (state == null) {
        Text("Automatic backup", style = Ix.title, color = LocalIndexColors.current.ink)
        SetNote(
            "Every night Kist puts what is new on your Google Drive. Everything is encrypted on this phone first, " +
                "with a passphrase only you know. Google cannot read it."
        )
        IxKey("Connect Google Drive", onConnect, Modifier.fillMaxWidth(), style = IxKeyStyle.PRIMARY)
        SetNote("Lost your phone? Connect the same Google Drive on a new one, enter your passphrase, and it all comes back.")
        return
    }
    SetSwitch("Automatic backup", state.on, onSwitch)
    Column {
        SetFact("Goes to", "Google Drive\n${state.account}")
        SetFact("Last", state.last, alert = state.problem != null)
        SetFact("Next", if (state.on) state.next else "Only when you tap Back up now")
    }
    state.problem?.let { (text, _) -> SetNote(text, alert = true) }
    val running = state.running
    when {
        running != null -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SetProgress(running.second)
            IxLabel(running.first)
        }
        state.problem != null -> IxKey(state.problem.second, onSolve, Modifier.fillMaxWidth(), style = IxKeyStyle.PRIMARY)
        else -> IxKey("Back up now", onBackUpNow, Modifier.fillMaxWidth(), style = IxKeyStyle.PRIMARY)
    }
    SetSubhead("Your backups", countWords(state.entries.size, "backup"))
    Column {
        state.entries.forEachIndexed { index, entry ->
            if (index > 0) IxRule(thick = 1.dp, color = LocalIndexColors.current.hair)
            BackupEntryRow(entry) { onOpen(entry) }
        }
    }
    SetNote("Tap one to restore or delete it. Automatic ones are cleared after four weeks; the ones you make by hand stay.")
}

@Composable
private fun BackupEntryRow(entry: BackupEntry, onClick: () -> Unit) {
    val c = LocalIndexColors.current
    val byHand = entry.origin != BackupOrigin.AUTOMATIC
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IxIcon(entry.origin.glyph, if (byHand) c.ink else c.ink3, 20.dp)
        Column(Modifier.padding(start = 12.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(entry.at, style = Ix.title, color = c.ink)
            IxLabel(entry.detail)
        }
        IxLabel(entry.origin.label, Modifier.padding(start = 10.dp), color = if (byHand) c.ink else c.ink3)
    }
}

/** Signing in: Google asks for this code on its own page, so Kist never sees the password. */
@Composable
internal fun ConnectDriveContent(code: String, onOpenGoogle: () -> Unit, onDismiss: () -> Unit) {
    val c = LocalIndexColors.current
    Text("Connect Google Drive", style = Ix.heavy(26f, -0.03f), color = c.ink)
    Text(
        "Kist opens Google's page. Paste this code there and choose your account. The code is already copied.",
        style = Ix.body,
        color = c.ink2,
        modifier = Modifier.padding(top = 8.dp)
    )
    Text(code, style = Ix.heavy(38f, 0f), color = c.ink, modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))
    IxLabel("Kist only sees the files it makes itself", maxLines = 2)
    Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IxKey("Cancel", onDismiss, Modifier.weight(1f))
        IxKey("Open Google", onOpenGoogle, Modifier.weight(1.4f), style = IxKeyStyle.PRIMARY)
    }
}
