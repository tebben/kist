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
import io.github.tebben.kist.core.data.BackupHistoryEntry
import io.github.tebben.kist.core.data.BackupProgress
import io.github.tebben.kist.core.data.FolderBackupStatus
import io.github.tebben.kist.core.data.RunningBackup
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.ui.engine.LastBackupInfo
import java.time.LocalDateTime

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
    val running: Pair<String, Float?>? = null,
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
    onOpen: (BackupEntry) -> Unit,
    onDisconnect: () -> Unit,
    available: Boolean = true
) {
    if (state == null) {
        Text("Automatic backup", style = Ix.title, color = LocalIndexColors.current.ink)
        SetNote(
            "Once a day Kist puts what is new on your Google Drive. Everything is encrypted on this phone first, " +
                "with a passphrase only you know. Google cannot read it."
        )
        IxKey("Connect Google Drive", onConnect, Modifier.fillMaxWidth(), style = if (available) IxKeyStyle.PRIMARY else IxKeyStyle.OFF)
        if (!available) {
            SetNote("This Kist was built without a Google client id, so it cannot sign in. See the README.")
            return
        }
        SetNote("Lost your phone? Connect the same Google Drive on a new one, enter your passphrase, and it all comes back.")
        return
    }
    SetSwitch("Automatic backup", state.on, onSwitch)
    Column {
        SetFact("Goes to", listOf("Google Drive", state.account).filter { it.isNotEmpty() }.joinToString("\n"))
        SetFact("Last", state.last, alert = state.problem != null)
        SetFact("Next", if (state.on) state.next else "When you tap Back up now")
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
    SetNote(
        if (state.entries.isEmpty()) "None yet."
        else "Tap one to restore or delete it. Automatic ones are cleared after four weeks; the ones you make by hand stay."
    )
    IxKey("Disconnect Google Drive", onDisconnect, Modifier.fillMaxWidth(), style = if (running == null) IxKeyStyle.OUTLINE else IxKeyStyle.OFF)
    SetNote("Your backups stay on Google Drive. To go on with them later you need the passphrase.")
}

/** Days without a good run after which Settings says so. */
private const val OVERDUE_DAYS = 7L

/** True when the automatic backup has not finished well for a week. */
internal fun FolderBackupStatus.isOverdue(): Boolean {
    val last = lastRunIso?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: return false
    return automatic && last.plusDays(OVERDUE_DAYS).isBefore(KistClock.now())
}

/** `Today, 03:15`, `Yesterday, 21:40`, `Mon 14 Dec, 20:05`, and with the year when it is another one. */
internal fun backupMoment(iso: String): String {
    val at = runCatching { LocalDateTime.parse(iso) }.getOrNull() ?: return iso
    val date = at.toLocalDate()
    val today = KistClock.today()
    val day = when {
        date == today -> "Today"
        date == today.minusDays(1) -> "Yesterday"
        date.year == today.year -> "${IxDates.weekday(date)} ${IxDates.short(date)}"
        else -> IxDates.full(date)
    }
    return "$day, %02d:%02d".format(at.hour, at.minute)
}

/** [backupMoment] inside a sentence: `today, 03:15`, but `Mon 14 Dec, 20:05`. */
internal fun momentInText(iso: String): String = backupMoment(iso).let {
    if (it.startsWith("Today") || it.startsWith("Yesterday")) it.replaceFirstChar(Char::lowercase) else it
}

/** What the page shows for the backup's [status]; [lastFile] joins the list as the newest backup saved as a file. */
internal fun driveBackupUi(
    status: FolderBackupStatus,
    account: String,
    running: RunningBackup?,
    lastFile: LastBackupInfo?,
    waiting: Boolean = false
): DriveBackupUi {
    val versions = status.history.map { entry ->
        val files = if (entry.newFiles == 0) "Only notes" else countWords(entry.newFiles, "new file")
        entry.atIso to BackupEntry(
            id = entry.name,
            at = backupMoment(entry.atIso),
            origin = if (entry.byHand) BackupOrigin.BY_HAND else BackupOrigin.AUTOMATIC,
            detail = "$files · ${EuropeanFormat.formatBytes(entry.newBytes)}"
        )
    }
    val file = lastFile?.let {
        it.atIso to BackupEntry("file", backupMoment(it.atIso), BackupOrigin.FILE, "Everything · ${EuropeanFormat.formatBytes(it.bytes)}")
    }
    val overdue = "Nothing was backed up for a week. It needs Wi-Fi and the charger at the same time.".takeIf { status.isOverdue() }
    return DriveBackupUi(
        account = account,
        on = status.automatic,
        last = status.lastRunIso?.let(::backupMoment) ?: "Not yet",
        next = if (status.signedOut) "After you sign in" else "Once a day, on Wi-Fi while charging",
        running = when {
            running != null -> (if (running.byHand) "By hand" else "Automatic") + " · " + progressWords(running.progress) to running.progress.fraction()
            // After a failure the reason is what matters, with a key to try again.
            waiting && status.problem == null -> "By hand · waiting for internet" to null
            else -> null
        },
        problem = (status.problem ?: overdue)?.let { it to if (status.signedOut) "Sign in again" else "Try again now" },
        entries = (versions + listOfNotNull(file)).sortedByDescending { it.first }.map { it.second }
    )
}

private fun BackupProgress.fraction(): Float? =
    (this as? BackupProgress.Copying)?.takeIf { it.totalBytes > 0 }?.let { (it.doneBytes.toFloat() / it.totalBytes).coerceIn(0f, 1f) }

private fun progressWords(progress: BackupProgress): String = when (progress) {
    is BackupProgress.Copying -> "${EuropeanFormat.formatBytes(progress.doneBytes)} of ${EuropeanFormat.formatBytes(progress.totalBytes)}"
    else -> "Looking for what is new"
}

/** One backup from the list, with what can be done with it. */
@Composable
internal fun VersionContent(entry: BackupHistoryEntry, onRestore: () -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    SheetTitle(backupMoment(entry.atIso))
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        SetFact("Made", if (entry.byHand) "By hand" else "Automatically")
        SetFact("Holds", "${countWords(entry.memoryCount, "memory", "memories")} · ${countWords(entry.fileCount, "file")}")
    }
    SheetText("Kist downloads and checks it first, and asks before it replaces anything.")
    IxKey("Restore this one", onRestore, Modifier.fillMaxWidth().padding(top = 16.dp), style = IxKeyStyle.PRIMARY)
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IxKey("Cancel", onDismiss, Modifier.weight(1f))
        IxKey("Delete", onDelete, Modifier.weight(1f), icon = IxGlyph.TRASH)
    }
}

@Composable
internal fun DeleteVersionContent(entry: BackupHistoryEntry, onDelete: () -> Unit, onDismiss: () -> Unit) {
    SheetTitle("Delete this backup?")
    SheetText("The backup of ${momentInText(entry.atIso)} goes from Google Drive for good. Your other backups and what is in Kist stay.")
    SheetKeys("Delete", enabled = true, onConfirm = onDelete, onDismiss = onDismiss, style = IxKeyStyle.FILLED)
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
