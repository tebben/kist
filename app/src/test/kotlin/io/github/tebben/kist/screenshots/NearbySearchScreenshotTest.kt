package io.github.tebben.kist.screenshots

import android.animation.ValueAnimator
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.core.model.MemoryLocation
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Vault search "near Den Bosch": hits lifted by distance show it after their place on the header row. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_8_PRO, application = ScreenshotKistApplication::class)
class NearbySearchScreenshotTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    @Before
    fun instantPlatformAnimations() {
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
    }

    private fun seed() = runBlocking {
        val repo = app.container.repository
        listOf(
            "Offerte tegelzetter Den Bosch, badkamer en toilet" to null,
            "Tegels uitgezocht bij de showroom, antraciet 60x60" to MemoryLocation(51.7167, 5.3650, 8.0),
            "Koffie bij de Jan de Groot met Sanne" to MemoryLocation(51.6890, 5.3036, 8.0),
            "Wandeling IJzeren Man, mooie herfstkleuren" to MemoryLocation(51.6520, 5.2900, 8.0),
            "Ramen at Takumi, get the spicy miso" to MemoryLocation(52.3731, 4.8922, 14.0)
        ).forEach { (text, location) ->
            val record = repo.captureQuickMemory(rawText = text, scheduleAsyncEnrichment = false)!!
            repo.enrichMemory(record.raw.id)
            if (location != null) repo.attachDeviceLocation(record.raw.id, location)
        }
        repo.storeGeocodedLabel(2, "Rosmalen, NL")
    }

    @Test
    @Config(qualifiers = "+night")
    fun nearDenBosch() {
        seed()
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithContentDescription("Vault").performClick()
            composeRule.onNode(hasSetTextAction()).performTextInput("near Den Bosch")
            repeat(8) {
                Thread.sleep(250)
                composeRule.mainClock.advanceTimeBy(500)
            }
            composeRule.waitForIdle()
            composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/nearby/dark_vault_near_den_bosch.png")
        }
    }
}
