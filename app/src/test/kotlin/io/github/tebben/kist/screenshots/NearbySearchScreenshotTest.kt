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

/** Vault search "near Den Haag": hits lifted by distance show it after their place on the header row. */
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
            "Offerte tegelzetter Den Haag, badkamer en toilet" to null,
            "Tegels uitgezocht bij de showroom, antraciet 60x60" to MemoryLocation(52.0833, 4.3889, 8.0),
            "Koffie bij de Lot aan de Plaats met Sanne" to MemoryLocation(52.0786, 4.3000, 8.0),
            "Wandeling Zuiderpark, mooie herfstkleuren" to MemoryLocation(52.0930, 4.3270, 8.0),
            "Ramen at Takumi, get the spicy miso" to MemoryLocation(52.3731, 4.8922, 14.0)
        ).forEach { (text, location) ->
            val record = repo.captureQuickMemory(rawText = text, scheduleAsyncEnrichment = false)!!
            repo.enrichMemory(record.raw.id)
            if (location != null) repo.attachDeviceLocation(record.raw.id, location)
        }
        repo.storeGeocodedLabel(2, "Leidschendam, NL")
    }

    @Test
    @Config(qualifiers = "+night")
    fun nearDenHaag() {
        seed()
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithContentDescription("Vault").performClick()
            composeRule.onNode(hasSetTextAction()).performTextInput("near Den Haag")
            repeat(8) {
                Thread.sleep(250)
                composeRule.mainClock.advanceTimeBy(500)
            }
            composeRule.waitForIdle()
            composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/nearby/dark_vault_near_den_haag.png")
        }
    }
}
