package io.github.tebben.kist.screenshots

import android.animation.ValueAnimator
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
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
import io.github.tebben.kist.debug.DebugDemoSeeder
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Vault DATES view (events overview) on the demo memories: the view key, the agenda and the empty Stream tap. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_8_PRO, application = ScreenshotKistApplication::class)
open class DatesViewScreenshotTest {

    protected open val theme: String = "light"

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Before
    fun instantPlatformAnimations() {
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
    }

    private fun shot(name: String) {
        repeat(4) {
            Thread.sleep(400)
            composeRule.mainClock.advanceTimeBy(500)
            composeRule.waitForIdle()
        }
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/dates/$theme/$name.png")
    }

    @Test
    fun datesView() {
        DebugDemoSeeder.seed(ApplicationProvider.getApplicationContext<KistApplication>())
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithContentDescription("Vault").performClick()
            composeRule.onNodeWithContentDescription("View: list").performClick()
            shot("01_view_key_open")
            composeRule.onNodeWithText("DATES").performClick()
            shot("02_dates")
            composeRule.onNodeWithText("Dentist check-up", substring = true).performClick()
            // NOT AN EVENT and UNDO sit on the first line of the open EVENT picker.
            composeRule.onNodeWithText("EVENT").performScrollTo().performClick()
            composeRule.onNodeWithText("NOT AN EVENT").performScrollTo()
            shot("03_inspector_event")
            composeRule.onNodeWithText("NOT AN EVENT").performClick()
            shot("04_inspector_not_an_event")
            composeRule.onNodeWithText("EVENT").performClick()
            composeRule.onNodeWithText("UNDO").performClick()
            composeRule.onNodeWithText("EVENT").performClick()
            composeRule.onNodeWithText("TIME").performScrollTo()
            shot("05_event_date_picker")
        }
    }
}

@Config(qualifiers = "+night")
class DarkDatesViewScreenshotTest : DatesViewScreenshotTest() {
    override val theme: String = "dark"
}
