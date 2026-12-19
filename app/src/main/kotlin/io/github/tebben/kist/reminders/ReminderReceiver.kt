package io.github.tebben.kist.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.tebben.kist.KistApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** The reminder alarm and "Stop reminding" on a notification; not exported, reached only through Kist's own PendingIntents. */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? KistApplication ?: return
        val scheduler = app.container.reminderScheduler
        val pending = goAsync()
        scope.launch {
            try {
                if (intent.action == ACTION_STOP_REMINDING) {
                    val id = intent.getLongExtra(ReminderScheduler.EXTRA_MEMORY_ID, -1L)
                    if (id >= 0) {
                        scheduler.settings.setMuted(id, true)
                        scheduler.dismiss(id)
                    }
                }
                scheduler.run()
            } catch (e: Exception) {
                android.util.Log.w("Kist", "Reminder run failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_FIRE = "io.github.tebben.kist.action.REMINDER_FIRE"
        const val ACTION_STOP_REMINDING = "io.github.tebben.kist.action.STOP_REMINDING"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

/**
 * System moments that lose or shift a set alarm: reboot, app update, clock or time zone change, and the exact-alarm
 * permission being granted. Exported for those system broadcasts only; it just plans again.
 */
class ReminderSystemReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in SYSTEM_ACTIONS) return
        val app = context.applicationContext as? KistApplication ?: return
        val pending = goAsync()
        scope.launch {
            try {
                app.container.reminderScheduler.run()
            } catch (e: Exception) {
                android.util.Log.w("Kist", "Reminder re-plan failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val SYSTEM_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
