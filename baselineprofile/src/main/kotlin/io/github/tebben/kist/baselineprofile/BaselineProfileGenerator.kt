package io.github.tebben.kist.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Records the code Kist runs on cold start and on the main journeys (save notes, scroll the list, open Find, the
 * Calendar and the Map) so ART compiles it ahead of time. Runs against the profiling build (`io.github.tebben.kist.benchmark`):
 * its own empty vault and App lock off, never the daily "Kist".
 *
 * Run with the phone connected: `just baseline-profile`.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() {
        val packageName = InstrumentationRegistry.getArguments().getString("targetAppId")
            ?: error("targetAppId not passed by the baselineprofile plugin")

        rule.collect(packageName = packageName, includeInStartupProfile = true) {
            pressHome()
            startActivityAndWait()
            device.waitForLabel(SAVE_TAB)

            // A few notes so the list, its rows and the Find page have something to draw.
            repeat(NOTES.size) { i -> device.saveNote(NOTES[i]) }
            device.findObject(By.scrollable(true))?.let { list ->
                list.fling(Direction.DOWN)
                list.fling(Direction.UP)
            }

            device.open(FIND_TAB)
            device.findObject(By.scrollable(true))?.fling(Direction.DOWN)
            device.open("Calendar")
            device.pressBack()
            device.open("Map")
            device.pressBack()
            device.open(SAVE_TAB)
        }
    }

    private fun UiDevice.waitForLabel(label: String): Boolean =
        wait(Until.hasObject(By.desc(label)), TIMEOUT_MS) ||
            wait(Until.hasObject(By.text(label)), 500L)

    /** Taps a word on the bar: the two modes by their description, Calendar and Map by their text. */
    private fun UiDevice.open(label: String) {
        if (!waitForLabel(label)) {
            // If the soft keyboard is up from writing, dismiss it so the whole bar is back.
            pressBack()
            waitForLabel(label)
        }
        (findObject(By.desc(label)) ?: findObject(By.text(label)))?.click()
        waitForIdle()
    }

    private fun UiDevice.saveNote(text: String) {
        val field = wait(Until.findObject(By.clazz("android.widget.EditText")), TIMEOUT_MS) ?: return
        field.text = text
        // With text on the line the orange Save key appears; the mode word of the same name sits before it.
        wait(Until.hasObject(By.text("Save")), TIMEOUT_MS)
        findObjects(By.text("Save")).lastOrNull()?.click()
        waitForIdle()
        // The first save asks once whether to keep where it was written.
        findObject(By.text("Not now"))?.click()
        waitForIdle()
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
        const val SAVE_TAB = "Save tab"
        const val FIND_TAB = "Find tab"
        val NOTES = listOf(
            "Tandarts dinsdag 10:30",
            "Wifi code oma: zonnebloem42",
            "Paspoort verloopt 2027-03-01",
            "Lasagne recept: 2 uur in de oven",
            "Fiets naar de garage, band lek"
        )
    }
}
