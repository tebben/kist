package io.github.tebben.kist.screenshots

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
import io.github.tebben.kist.core.model.LocationSource
import io.github.tebben.kist.core.model.MemoryLocation
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Places (ADR 0013) in dark mode: Stream meta line, Inspector place rows, Vault @HOME chip, Local Engine card. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_7_PRO, application = ScreenshotKistApplication::class)
class PlacesScreenshotTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    private fun seed() = runBlocking {
        val repo = app.container.repository
        val home = MemoryLocation(51.0545, 3.7213, 9.0, LocationSource.DEVICE)
        repo.addKnownPlace("Home", home.latitude, home.longitude, 150)
        listOf(
            "Boiler service: Vaillant, call 09 123 45 67" to home,
            "Ramen at Takumi, get the spicy miso" to MemoryLocation(52.3731, 4.8922, 14.0),
            "Parked on level 3, row F, near the lift" to MemoryLocation(51.2172, 4.4210, 6.0)
        ).forEach { (text, location) ->
            val record = repo.captureQuickMemory(rawText = text, scheduleAsyncEnrichment = false)!!
            repo.enrichMemory(record.raw.id)
            repo.attachDeviceLocation(record.raw.id, location)
        }
        repo.storeGeocodedLabel(3, "Meir, Antwerpen, BE")
        repeat(6) { i ->
            val r = repo.captureQuickMemory(rawText = "Grocery list $i", scheduleAsyncEnrichment = false)!!
            repo.attachDeviceLocation(r.raw.id, MemoryLocation(51.0400 + i * 0.0001, 3.7300, 10.0))
        }
        app.container.locationSettings.setRecordCaptureLocation(true)
        app.container.locationSettings.setGeocoderEnabled(true)
    }

    private fun shot(name: String) {
        composeRule.mainClock.advanceTimeBy(1_500)
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/places/$name.png")
    }

    @Test
    @Config(qualifiers = "+night")
    fun places() {
        seed()
        ActivityScenario.launch(MainActivity::class.java).use {
            shot("dark_01_stream_places")
            composeRule.onNodeWithText("Parked on level 3", substring = true).performClick()
            shot("dark_02_inspector_place")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithContentDescription("Vault").performClick()
            composeRule.onNodeWithText("ALL TYPES").performClick()
            composeRule.onNodeWithText("@HOME").performScrollTo().performClick()
            // The filtered list loads on background dispatchers.
            repeat(6) {
                Thread.sleep(250)
                composeRule.mainClock.advanceTimeBy(500)
            }
            shot("dark_03_vault_home_filter")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithText("OCR").performClick()
            composeRule.onNodeWithText("PLACES").performScrollTo().performClick()
            composeRule.onNodeWithText("RECORD LOCATION").performScrollTo()
            shot("dark_04_engine_places_top")
            composeRule.onNodeWithText("+ ADD PLACE ON MAP").performScrollTo()
            shot("dark_05_engine_places_bottom")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithContentDescription("Vault").performClick()
            composeRule.onNodeWithContentDescription("View: list").performClick()
            composeRule.onNodeWithText("MAP").performClick()
            repeat(6) {
                Thread.sleep(250)
                composeRule.mainClock.advanceTimeBy(500)
            }
            shot("dark_06_vault_map")
        }
    }
}
