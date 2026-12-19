package io.github.tebben.kist.screenshots

import android.animation.ValueAnimator
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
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

/**
 * Renders the Stream and Vault with the same 48 demo memories `just seed-demo` puts on the phone
 * (procedural photos, receipts, tickets, PDFs, spaces, places), so slot changes can be judged on
 * realistic content instead of the short concept fixtures.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_8_PRO, application = ScreenshotKistApplication::class)
open class DemoDataScreenshotTest {

    protected open val theme: String = "light"

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Before
    fun instantPlatformAnimations() {
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
    }

    private fun shot(name: String) {
        // Thumbnails decode on a real IO pool; give them wall time, then let Compose settle.
        repeat(4) {
            Thread.sleep(400)
            composeRule.mainClock.advanceTimeBy(500)
            composeRule.waitForIdle()
        }
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/demo/$theme/$name.png")
    }

    private fun scrollDown() {
        composeRule.onRoot().performTouchInput { swipeUp(startY = bottom * 0.85f, endY = top + bottom * 0.25f) }
    }

    @Test
    fun streamAndVaultWithDemoData() {
        DebugDemoSeeder.seed(ApplicationProvider.getApplicationContext<KistApplication>())
        ActivityScenario.launch(MainActivity::class.java).use {
            shot("01_stream")
            repeat(3) { i ->
                scrollDown()
                shot("0${i + 2}_stream_scrolled")
            }
            composeRule.onNodeWithContentDescription("Vault").performClick()
            shot("05_vault")
        }
    }
}

@Config(qualifiers = "+night")
class DarkDemoDataScreenshotTest : DemoDataScreenshotTest() {
    override val theme: String = "dark"
}
