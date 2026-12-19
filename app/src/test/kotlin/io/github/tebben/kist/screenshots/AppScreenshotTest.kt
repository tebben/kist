package io.github.tebben.kist.screenshots

import android.animation.ValueAnimator
import android.content.Intent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.share.ShareReceiverActivity
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.junit.Before

/**
 * Renders Kist's main screens on the JVM (Robolectric native graphics) so the UI can be reviewed without a
 * device or emulator. Run `./gradlew :app:recordRoborazziDebug`; PNGs land in `app/build/outputs/roborazzi/`.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_8_PRO, application = ScreenshotKistApplication::class)
open class AppScreenshotTest {

    /** Folder per theme: `light/` here, `dark/` in [DarkAppScreenshotTest]. */
    protected open val theme: String = "light"


    @get:Rule
    val composeRule = createEmptyComposeRule()

    /** Platform ripples on tapped keys run on real time; end them instantly so every run renders the same frame. */
    @Before
    fun instantPlatformAnimations() {
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
    }

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    private fun seedMemories() = runBlocking {
        val repo = app.container.repository
        SAMPLE_NOTES.forEach { text ->
            val record = repo.captureQuickMemory(rawText = text, scheduleAsyncEnrichment = false)
            if (record != null) repo.enrichMemory(record.raw.id)
        }
    }

    private fun shot(name: String) {
        // Let ripples and sheet animations settle before capturing.
        composeRule.mainClock.advanceTimeBy(1_500)
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("$OUT/$theme/$name.png")
    }

    @Test
    fun mainScreens() {
        seedMemories()
        ActivityScenario.launch(MainActivity::class.java).use {
            shot("01_stream")
            composeRule.onNodeWithContentDescription("Vault").performClick()
            shot("02_vault")
            composeRule.onNodeWithContentDescription("Ask").performClick()
            shot("03_ask")
            composeRule.onNode(hasSetTextAction()).performTextInput("When is the dentist?")
            composeRule.onNode(hasSetTextAction()).performImeAction()
            // Recall runs on background dispatchers with the deterministic fallback engines.
            repeat(10) {
                Thread.sleep(300)
                composeRule.mainClock.advanceTimeBy(500)
            }
            shot("03b_ask_answer")
        }
    }

    @Test
    fun memoryInspectorAndEngine() {
        seedMemories()
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithText("Paid € 34,50", substring = true).performClick()
            shot("05_memory_inspector")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithText("OCR").performClick()
            shot("06_local_engine")
            composeRule.onNodeWithText("ARCHIVE INDEX").performScrollTo().performClick()
            composeRule.onNodeWithText("↻ re-index vault").performScrollTo()
            shot("06b_local_engine_bottom")
            composeRule.onNodeWithText("BACKUP & EXPORT").performScrollTo().performClick()
            composeRule.onNodeWithText("↓ export").performScrollTo()
            shot("06c_local_engine_backup")
            composeRule.onNodeWithText("↓ export to folder").performScrollTo()
            shot("06d_local_engine_plain_export")
        }
    }

    @Test
    fun emptyStream() {
        ActivityScenario.launch(MainActivity::class.java).use {
            shot("00_stream_empty")
        }
    }

    @Test
    fun saveToKistFromTextSelection() {
        val intent = Intent(app, ShareReceiverActivity::class.java)
            .setAction(Intent.ACTION_PROCESS_TEXT)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_PROCESS_TEXT, "Bike lock code is 4-7-1-9, spare key is in the blue drawer.")
            .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        ActivityScenario.launch<ShareReceiverActivity>(intent).use {
            // The save runs on a background thread; wait for it instead of guessing a delay.
            repeat(40) {
                if (composeRule.onAllNodesWithText("LOCAL · INDEXED", substring = true).fetchSemanticsNodes().isNotEmpty()) return@repeat
                Thread.sleep(100)
                composeRule.mainClock.advanceTimeBy(250)
            }
            shot("04_save_to_kist_sheet")
        }
    }

    private companion object {
        const val OUT = "build/outputs/roborazzi"
        val SAMPLE_NOTES = listOf(
            "Wifi password at the cabin in Ommen: forest-otter-42",
            "Dentist appointment 2026-12-22 at 09:30, Dr. van Dijk, Stationsstraat 12",
            "Paid € 34,50 for the new bike lights at Halfords",
            "Book tip from Sanne: Piranesi by Susanna Clarke",
            "Passport number ends in 7731, expires 2031-04-18"
        )
    }
}

internal const val PIXEL_8_PRO = "w448dp-h997dp-normal-long-notround-any-xxhdpi-keyshidden-nonav"

/** Same screens with the system in dark mode (Anodized Graphite palette). */
@Config(qualifiers = "+night")
class DarkAppScreenshotTest : AppScreenshotTest() {
    override val theme: String = "dark"
}
