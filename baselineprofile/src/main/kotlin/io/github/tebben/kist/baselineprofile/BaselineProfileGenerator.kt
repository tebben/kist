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
 * Records the code Kist runs on cold start and on the main journeys (save notes, scroll Stream, open Vault and
 * Ask) so ART compiles it ahead of time. Runs against the profiling build (`io.github.tebben.kist.benchmark`):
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
            device.waitForTab("Stream")

            // A few notes so the Stream list, its cards and the Vault have something to draw.
            repeat(NOTES.size) { i -> device.saveNote(NOTES[i]) }
            device.findObject(By.scrollable(true))?.let { list ->
                list.fling(Direction.DOWN)
                list.fling(Direction.UP)
            }

            device.openTab("Vault")
            device.findObject(By.scrollable(true))?.fling(Direction.DOWN)
            device.openTab("Ask")
            device.openTab("Stream")
        }
    }

    private fun UiDevice.waitForTab(label: String): Boolean =
        wait(Until.hasObject(By.desc(label)), TIMEOUT_MS) ||
            wait(Until.hasObject(By.text(label)), 500L)

    private fun UiDevice.openTab(label: String) {
        if (!waitForTab(label)) {
            // If the soft keyboard is up from composing, dismiss it so the bottom keybed reappears.
            pressBack()
            waitForTab(label)
        }
        (findObject(By.desc(label)) ?: findObject(By.text(label)))?.click()
        waitForIdle()
    }

    private fun UiDevice.saveNote(text: String) {
        val field = wait(Until.findObject(By.clazz("android.widget.EditText")), TIMEOUT_MS) ?: return
        field.text = text
        val save = wait(Until.findObject(By.desc("Save memory")), TIMEOUT_MS)
            ?: findObject(By.text("save"))
        save?.click()
        waitForIdle()
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
        val NOTES = listOf(
            "Tandarts dinsdag 10:30",
            "Wifi code oma: zonnebloem42",
            "Paspoort verloopt 2027-03-01",
            "Lasagne recept: 2 uur in de oven",
            "Fiets naar de garage, band lek"
        )
    }
}
