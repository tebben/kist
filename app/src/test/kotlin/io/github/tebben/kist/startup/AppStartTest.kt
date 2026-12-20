package io.github.tebben.kist.startup

import android.app.KeyguardManager
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.screenshots.PIXEL_8_PRO
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Collections

/** Kist opens with the app lock on and reminders planned over events, without an uncaught exception on any thread. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_8_PRO, application = ScreenshotKistApplication::class)
class AppStartTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `starts with the app lock on and a vault with events`() {
        val errors = Collections.synchronizedList(mutableListOf<Throwable>())
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> errors += e }
        try {
            runBlocking {
                val repo = app.container.repository
                listOf(
                    "Tandarts afspraak 2026-12-22 14:30",
                    "Concert Paradiso 9 januari 20:00",
                    "Note without a date",
                    "Verjaardag oma maandagavond",
                    "Over drie dagen borrel"
                ).forEach { text ->
                    val rec = repo.captureQuickMemory(rawText = text, scheduleAsyncEnrichment = false)!!
                    repo.enrichMemory(rec.raw.id)
                }
            }
            app.container.reminderScheduler.settings.setEnabled(true, io.github.tebben.kist.core.model.KistClock.now())
            shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(true)
            ActivityScenario.launch(MainActivity::class.java).use {
                repeat(10) {
                    Thread.sleep(200)
                    composeRule.mainClock.advanceTimeBy(500)
                    composeRule.waitForIdle()
                }
            }
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
        errors.forEach { it.printStackTrace() }
        assertTrue("Uncaught: $errors", errors.isEmpty())
    }
}
