package io.github.tebben.kist.screenshots

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.core.model.KistClock
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The inspector EVENT row with its REMIND switch, on and silenced. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_8_PRO, application = ScreenshotKistApplication::class)
class RemindKeyScreenshotTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    private fun settle() {
        repeat(8) {
            Thread.sleep(250)
            composeRule.mainClock.advanceTimeBy(500)
        }
        composeRule.waitForIdle()
    }

    private fun capture(name: String) =
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/reminders/$name.png")

    @Test
    @Config(qualifiers = "+night")
    fun darkRemindSwitch() {
        val id = runBlocking {
            app.container.repository.captureQuickMemory("Concert Typhoon morgen 20:00", scheduleAsyncEnrichment = false)!!
                .also { app.container.repository.enrichMemory(it.raw.id) }.raw.id
        }
        app.container.reminderScheduler.settings.setEnabled(true, KistClock.now())
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onAllNodesWithText("Concert Typhoon", substring = true)[1].performClick()
            settle()
            composeRule.onNodeWithText("EVENT").performScrollTo().performClick()
            settle()
            composeRule.onNodeWithText("REMIND").performScrollTo()
            settle()
            capture("dark_inspector_remind_on")
            app.container.reminderScheduler.settings.setMuted(id, true)
            settle()
            capture("dark_inspector_remind_silenced")
        }
    }
}
