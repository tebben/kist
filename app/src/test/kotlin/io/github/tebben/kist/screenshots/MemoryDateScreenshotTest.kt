package io.github.tebben.kist.screenshots

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** ADR 0022: the Inspector's DATE row with found dates and the day picker, and a memory moved back in time. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_8_PRO, application = ScreenshotKistApplication::class)
class MemoryDateScreenshotTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    private fun seed(moveTo: LocalDate? = null) = runBlocking {
        val repo = app.container.repository
        repo.captureQuickMemory(rawText = "Koffie met Marieke bij De Kas", scheduleAsyncEnrichment = false)!!
            .also { repo.enrichMemory(it.raw.id) }
        val record = repo.captureQuickMemory(
            rawText = "Badkamertegels Jansen Tegelhandel\nFactuurdatum: 02-01-2026\nVervaldatum: 16-01-2026\n" +
                "Afgeleverd op 14 december 2025\nTotaal € 412,80",
            scheduleAsyncEnrichment = false
        )!!
        repo.enrichMemory(record.raw.id)
        moveTo?.let { repo.setUserDate(record.raw.id, it) }
    }

    private fun settle() {
        repeat(8) {
            Thread.sleep(250)
            composeRule.mainClock.advanceTimeBy(500)
        }
        composeRule.waitForIdle()
    }

    private fun capture(name: String) =
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/memory-date/$name.png")

    private fun renderPicker(prefix: String) {
        seed()
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithText("Badkamertegels", substring = true).performClick()
            settle()
            composeRule.onNodeWithText("DATE").performScrollTo().performClick()
            settle()
            composeRule.onNodeWithText("FOUND IN THIS MEMORY").performScrollTo()
            settle()
            capture("${prefix}_1_found_dates")
            composeRule.onNodeWithText("SAVED 2026-12-16").performScrollTo()
            settle()
            capture("${prefix}_2_day_grid")
        }
    }

    @Test
    @Config(qualifiers = "+night")
    fun darkPicker() = renderPicker("dark")

    @Test
    fun lightPicker() = renderPicker("light")

    @Test
    @Config(qualifiers = "+night")
    fun darkMoved() {
        seed(moveTo = LocalDate.of(2026, 1, 2))
        ActivityScenario.launch(MainActivity::class.java).use {
            settle()
            capture("dark_3_stream_after_move")
            composeRule.onNodeWithText("Badkamertegels", substring = true).performScrollTo().performClick()
            settle()
            composeRule.onNodeWithText("DATE").performScrollTo()
            settle()
            capture("dark_4_inspector_after_move")
        }
    }
}
