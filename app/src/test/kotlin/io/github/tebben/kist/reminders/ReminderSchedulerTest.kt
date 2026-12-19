package io.github.tebben.kist.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.engine.ReminderTiming
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Reminders: nothing before the switch is on, the alarm aims at the next reminder, and it posts once when due. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class ReminderSchedulerTest {

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()
    private val scheduler get() = app.container.reminderScheduler
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val notifications get() = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val alarms get() = shadowOf(app.getSystemService(AlarmManager::class.java))

    @Before
    fun grant() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(zone))
    }

    @After
    fun restoreClock() {
        KistClock.use(Clock.fixed(Instant.parse(ScreenshotKistApplication.SCREENSHOT_NOW), zone))
    }

    private fun at(text: String) = KistClock.use(Clock.fixed(LocalDateTime.parse(text).atZone(zone).toInstant(), zone))

    @Test
    fun `plans the next reminder and posts it once when due`() = runBlocking {
        // Wednesday 2026-12-16 10:30: "morgen 20:00" is Thursday 20:00, reminded at 19:00.
        val id = app.container.repository.captureQuickMemory("Concert Typhoon morgen 20:00", scheduleAsyncEnrichment = false)!!.raw.id

        scheduler.run()
        assertNull("off by default", alarms.nextScheduledAlarm)

        scheduler.settings.setEnabled(true, KistClock.now())
        scheduler.run()
        val expected = LocalDateTime.parse("2026-12-17T19:00").atZone(zone).toInstant().toEpochMilli()
        assertEquals(expected, alarms.nextScheduledAlarm!!.triggerAtTime)
        assertTrue(notifications.allNotifications.isEmpty())

        at("2026-12-17T19:00:05")
        scheduler.run()
        val posted = notifications.allNotifications.single()
        assertEquals("Concert Typhoon morgen 20:00", posted.extras.getString("android.title"))
        assertEquals("Today 20:00 · in 1 h", posted.extras.getString("android.text"))

        // A second run (app start, a vault change) does not post it again.
        app.getSystemService(NotificationManager::class.java).cancelAll()
        scheduler.run()
        assertTrue(notifications.allNotifications.isEmpty())
        assertTrue(id > 0)
    }

    @Test
    fun `stop reminding silences one memory, the timing key moves the alarm`() = runBlocking {
        val id = app.container.repository.captureQuickMemory("Tandarts over 3 dagen 09:30", scheduleAsyncEnrichment = false)!!.raw.id
        scheduler.settings.setEnabled(true, KistClock.now())
        scheduler.settings.setTiming(ReminderTiming.EVENING_BEFORE)
        scheduler.run()
        // Saved Wednesday 16th: over 3 dagen = Saturday 19th; the evening before is Friday 20:00.
        val evening = LocalDateTime.parse("2026-12-18T20:00").atZone(zone).toInstant().toEpochMilli()
        assertEquals(evening, alarms.nextScheduledAlarm!!.triggerAtTime)

        scheduler.settings.setMuted(id, true)
        scheduler.run()
        assertTrue(scheduler.upcoming().none { it.memoryId == id })
    }
}
