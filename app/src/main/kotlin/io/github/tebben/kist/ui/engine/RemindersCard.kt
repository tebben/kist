package io.github.tebben.kist.ui.engine

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.engine.PlannedReminder
import io.github.tebben.kist.core.engine.ReminderTiming
import io.github.tebben.kist.ui.components.FieldNote
import io.github.tebben.kist.ui.components.KeyCap
import io.github.tebben.kist.ui.components.Led
import io.github.tebben.kist.ui.components.SlideSwitch
import io.github.tebben.kist.ui.theme.LocalKistColors

data class RemindersUiState(
    val enabled: Boolean = false,
    val timing: ReminderTiming = ReminderTiming.DEFAULT,
    val upcoming: List<PlannedReminder> = emptyList(),
    val mutedCount: Int = 0,
    /** Android lets Kist post notifications (permission and the app's switch in system settings). */
    val canNotify: Boolean = true,
    /** Exact alarms allowed; otherwise Android may deliver a reminder some minutes late. */
    val exactTiming: Boolean = true
)

/** Local Engine **Reminders** card: on/off, when reminders fire, what comes next, and silenced memories. */
@Composable
fun RemindersCard(
    state: RemindersUiState,
    onSetEnabled: (Boolean) -> Unit,
    onSetTiming: (ReminderTiming) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onAllowExactTiming: () -> Unit,
    onUnmuteAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    val live = state.enabled && state.canNotify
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
            Text("REMINDERS", style = MaterialTheme.typography.labelSmall, color = colors.ink, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = remindersStatus(state),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state.enabled && !state.canNotify) colors.signal else colors.muted,
                    fontWeight = FontWeight.Bold
                )
                Led(color = if (live) colors.ledGreen else colors.border)
            }
        }
        Text(
            text = "Notifies you of events, tickets and due dates found in your memories. Planned on this phone, " +
                "follows the dates you correct.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )
        SlideSwitch(on = state.enabled, onChange = onSetEnabled, name = "Reminders")

        if (state.enabled && !state.canNotify) {
            FieldNote("Android blocks notifications from Kist. Allow them to get reminders.")
            WideKey(label = "open notification settings", onClick = onOpenNotificationSettings)
        }

        HorizontalDivider(thickness = 1.dp, color = colors.border)
        Text("WHEN", style = MaterialTheme.typography.labelSmall, color = colors.muted)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ReminderTiming.entries.forEach { timing ->
                KeyCap(
                    color = colors.signal,
                    armed = state.enabled && state.timing == timing,
                    onClick = { onSetTiming(timing) },
                    enabled = state.enabled,
                    modifier = Modifier.weight(1f).height(38.dp),
                    showLed = false
                ) { ink ->
                    Text(timing.label, style = MaterialTheme.typography.labelSmall, color = ink, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
        FieldNote(timingNote(state.timing))

        if (state.enabled) {
            HorizontalDivider(thickness = 1.dp, color = colors.border)
            Text("NEXT", style = MaterialTheme.typography.labelSmall, color = colors.muted)
            if (state.upcoming.isEmpty()) {
                FieldNote("Nothing coming up. Reminders appear here as soon as a memory names a date.")
            }
            state.upcoming.forEach { reminder ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${reminder.at.toLocalDate()} ${reminder.at.toLocalTime()}",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.ink,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = reminder.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            if (state.mutedCount > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${state.mutedCount} SILENCED",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted,
                        fontWeight = FontWeight.Bold
                    )
                    KeyCap(
                        color = colors.signal,
                        armed = false,
                        onClick = onUnmuteAll,
                        modifier = Modifier.height(34.dp),
                        showLed = false
                    ) { ink ->
                        Text("REMIND AGAIN", style = MaterialTheme.typography.labelSmall, color = ink, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp))
                    }
                }
            }
            if (!state.exactTiming) {
                FieldNote("Android may deliver a reminder a few minutes late. Allow alarms for on-the-minute timing.")
                WideKey(label = "allow exact timing", onClick = onAllowExactTiming)
            }
        }
        FieldNote("\"Stop reminding\" on a notification silences that memory.")
    }
}

@Composable
private fun WideKey(label: String, onClick: () -> Unit) {
    val colors = LocalKistColors.current
    KeyCap(
        color = colors.signal,
        armed = false,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(40.dp),
        showLed = false
    ) { _ ->
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.signal, fontWeight = FontWeight.Bold)
    }
}

internal fun remindersStatus(state: RemindersUiState): String = when {
    !state.enabled -> "OFF"
    !state.canNotify -> "BLOCKED"
    else -> state.timing.label
}

private fun timingNote(timing: ReminderTiming): String = when (timing) {
    ReminderTiming.ON_THE_DAY -> "Timed events 1 h before, all-day events at 08:00, due dates at 08:00 the day before."
    ReminderTiming.EVENING_AND_DAY -> "A heads-up at 20:00 the evening before, then again on the day."
    ReminderTiming.EVENING_BEFORE -> "One reminder at 20:00 the evening before."
}
