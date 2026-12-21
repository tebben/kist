package io.github.tebben.kist.reminders

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.R
import io.github.tebben.kist.core.data.KistRepository
import io.github.tebben.kist.core.engine.PlannedReminder
import io.github.tebben.kist.core.engine.ReminderPlanner
import io.github.tebben.kist.core.engine.ReminderSource
import io.github.tebben.kist.core.model.KistClock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Local reminders for memory events: plans with [ReminderPlanner], posts what is due, and sets one AlarmManager alarm
 * for the next reminder. Runs on app start, after every vault change, when the alarm fires, and after a reboot or a
 * clock change. No network, no WorkManager delay: an exact alarm when Android allows Kist one, else the closest
 * inexact one that still fires in Doze.
 */
class ReminderScheduler(
    private val context: Context,
    private val repository: KistRepository,
    val settings: ReminderSettings
) {
    private val mutex = Mutex()
    private val alarmManager get() = context.getSystemService(AlarmManager::class.java)

    /** Posts reminders that came due since the last run, then sets the alarm for the next one. */
    suspend fun run() = mutex.withLock {
        val state = settings.current
        if (!state.enabled) {
            cancelAlarm()
            return@withLock
        }
        val now = KistClock.now()
        val last = settings.lastRunAt?.takeIf { !it.isAfter(now) } ?: now
        val sources = loadSources(state.muted)
        val due = ReminderPlanner.plan(sources, state.timing, after = last).filter { !it.at.isAfter(now.plusSeconds(EARLY_SECONDS)) }
        // After a long time off (phone dead for a day) only what is still useful is posted.
        due.filter { it.at.isAfter(now.minusHours(STALE_HOURS)) }
            .groupBy { it.memoryId }
            .forEach { (_, reminders) -> post(reminders.last()) }
        val ranUntil = (due.maxOfOrNull { it.at } ?: now).let { if (it.isAfter(now)) it else now }
        settings.lastRunAt = ranUntil
        val next = ReminderPlanner.plan(sources, state.timing, after = ranUntil).firstOrNull()
        if (next == null) cancelAlarm() else setAlarm(next.at)
    }

    /** The upcoming reminders, for the "next" line in Settings. */
    suspend fun upcoming(limit: Int = 3): List<PlannedReminder> {
        val state = settings.current
        return ReminderPlanner.plan(loadSources(state.muted), state.timing, after = KistClock.now()).take(limit)
    }

    fun canPostNotifications(): Boolean =
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager?.canScheduleExactAlarms() == true

    /** Clears a memory's posted reminder (after "Stop reminding" or when it is deleted). */
    fun dismiss(memoryId: Long) {
        NotificationManagerCompat.from(context).cancel(notificationId(memoryId))
    }

    private suspend fun loadSources(muted: Set<Long>): List<ReminderSource> {
        val today = KistClock.today()
        return repository.searchVault(limit = null).records
            .filter { it.raw.id !in muted }
            .mapNotNull { ReminderPlanner.sourceOf(it, today) }
            // Only events that have not ended; the planner drops past moments too, this keeps the list short.
            .filter { it.event.isUpcoming(today.minusDays(1)) }
    }

    // canPostNotifications() checks POST_NOTIFICATIONS first; a SecurityException is still caught below.
    @SuppressLint("MissingPermission")
    private fun post(reminder: PlannedReminder) {
        if (!canPostNotifications()) return
        ensureChannel()
        val open = PendingIntent.getActivity(
            context,
            reminder.memoryId.toInt(),
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_OPEN_MEMORY)
                .putExtra(EXTRA_MEMORY_ID, reminder.memoryId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val mute = PendingIntent.getBroadcast(
            context,
            reminder.memoryId.toInt(),
            Intent(context, ReminderReceiver::class.java)
                .setAction(ReminderReceiver.ACTION_STOP_REMINDING)
                .putExtra(EXTRA_MEMORY_ID, reminder.memoryId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val accent = ContextCompat.getColor(context, R.color.widget_signal)
        // The lock screen shows only that a reminder is waiting; App lock users keep their vault private.
        val public = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_reminder)
            .setColor(accent)
            .setContentTitle("Kist reminder")
            .build()
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_reminder)
            .setColor(accent)
            .setContentTitle(reminder.title)
            .setContentText(reminder.text)
            .setSubText("Reminder")
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(0, "Stop reminding", mute)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(notificationId(reminder.memoryId), notification) }
    }

    private fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Events, tickets and due dates found in your memories"
            }
        )
    }

    private fun alarmIntent(): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_FIRE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun setAlarm(at: LocalDateTime) {
        val manager = alarmManager ?: return
        val millis = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        runCatching {
            if (canScheduleExact()) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, alarmIntent())
            } else {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, alarmIntent())
            }
        }.onFailure { android.util.Log.w("Kist", "Reminder alarm not set", it) }
    }

    private fun cancelAlarm() {
        alarmManager?.cancel(alarmIntent())
    }

    companion object {
        const val CHANNEL_ID = "reminders"
        const val ACTION_OPEN_MEMORY = "io.github.tebben.kist.action.OPEN_MEMORY"
        const val EXTRA_MEMORY_ID = "memory_id"
        private const val EARLY_SECONDS = 60L
        private const val STALE_HOURS = 12L

        /** One notification per memory: a later reminder for the same event replaces the earlier one. */
        fun notificationId(memoryId: Long): Int = (memoryId xor (memoryId ushr 32)).toInt() + 1_000
    }
}
