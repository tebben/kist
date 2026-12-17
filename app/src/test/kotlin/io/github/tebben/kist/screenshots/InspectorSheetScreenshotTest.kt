package io.github.tebben.kist.screenshots

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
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
import io.github.tebben.kist.ui.components.InspectorSheetStyle
import io.github.tebben.kist.ui.components.inspectorSheetStyle
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_8_PRO, application = ScreenshotKistApplication::class)
class InspectorSheetScreenshotTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    private fun seed() = runBlocking {
        val repo = app.container.repository
        val record = repo.captureQuickMemory(
            rawText = "Lasagne van oma\nIngrediënten (4 personen)\n- 500 g rundergehakt\n- 2 tenen knoflook\n" +
                "- 400 g tomatenblokjes\nBereiding\nVerwarm de oven voor op 180 °C. Bak het gehakt rul en bak 40 minuten.",
            scheduleAsyncEnrichment = false
        )!!
        repo.enrichMemory(record.raw.id)
    }

    private fun shot(name: String) {
        repeat(8) {
            Thread.sleep(250)
            composeRule.mainClock.advanceTimeBy(500)
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/inspector-sheet/$name.png")
    }

    private fun render(prefix: String) {
        seed()
        InspectorSheetStyle.entries.forEach { style ->
            inspectorSheetStyle = style
            val tag = style.name.lowercase()
            ActivityScenario.launch(MainActivity::class.java).use {
                composeRule.onNodeWithText("Lasagne van oma", substring = true).performClick()
                shot("${prefix}_$tag")
            }
        }
        inspectorSheetStyle = InspectorSheetStyle.CURRENT
    }

    @Test
    @Config(qualifiers = "+night")
    fun dark() = render("dark")

    @Test
    fun light() = render("light")
}
