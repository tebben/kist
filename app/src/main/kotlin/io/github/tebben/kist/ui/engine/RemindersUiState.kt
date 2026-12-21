package io.github.tebben.kist.ui.engine

import io.github.tebben.kist.core.engine.PlannedReminder
import io.github.tebben.kist.core.engine.ReminderTiming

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

internal fun timingNote(timing: ReminderTiming): String = when (timing) {
    ReminderTiming.ON_THE_DAY -> "Timed events 1 h before, all-day events at 08:00, due dates at 08:00 the day before."
    ReminderTiming.EVENING_AND_DAY -> "A heads-up at 20:00 the evening before, then again on the day."
    ReminderTiming.EVENING_BEFORE -> "One reminder at 20:00 the evening before."
}
