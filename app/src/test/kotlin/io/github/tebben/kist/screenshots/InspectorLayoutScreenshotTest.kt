package io.github.tebben.kist.screenshots

import android.animation.ValueAnimator
import android.content.ContentValues
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.core.model.EnrichmentStage
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.debug.DebugDemoSeeder
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The memory inspector on five demo memories (receipt, photo, event ticket, note with an event, failed read), on a screen tall enough
 * to show the whole sheet at once, so its full length and row order can be judged in one picture.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = TALL_PHONE, application = ScreenshotKistApplication::class)
open class InspectorLayoutScreenshotTest {

    protected open val theme: String = "light"

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    @Before
    fun instantPlatformAnimations() {
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
    }

    private fun seed() {
        DebugDemoSeeder.seed(app)
        // The espresso photo's read failed: no summary, a FAILED status and the reason, as the worker writes it.
        val db = app.container.dbHelper.writableDatabase
        val id = db.rawQuery("SELECT id FROM raw_memories WHERE raw_text = 'Captured photo' ORDER BY captured_at_iso DESC LIMIT 1", null)
            .use { c -> c.moveToFirst(); c.getLong(0) }
        db.update(
            "derived_enrichments",
            ContentValues().apply {
                put("status", EnrichmentStatus.FAILED.name)
                putNull("summary")
            },
            "memory_id = ?",
            arrayOf(id.toString())
        )
        db.insert("enrichment_failures", null, ContentValues().apply {
            put("memory_id", id)
            put("stage", EnrichmentStage.INDEX.name)
            put("reason", "IOException: cannot decode image")
            put("failed_at_iso", "2026-12-16T10:12:00")
        })
    }

    private fun settle() {
        repeat(5) {
            Thread.sleep(300)
            composeRule.mainClock.advanceTimeBy(500)
            composeRule.waitForIdle()
        }
    }

    private fun open(text: String, name: String, first: Boolean = false, tap: String? = null) {
        ActivityScenario.launch(MainActivity::class.java).use {
            settle()
            composeRule.onAllNodesWithText(text, substring = true).let { if (first) it.onFirst() else it.onLast() }.performClick()
            settle()
            if (tap != null) {
                composeRule.onNodeWithText(tap).performClick()
                settle()
            }
            composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/inspector-layout/${theme}_$name.png")
        }
    }

    @Test
    fun inspectorOnDemoMemories() {
        seed()
        open("Weekly groceries", "1_receipt")
        open("Marleen is op haar werk", "2_photo")
        open("Concert Michael Prins", "3_event")
        open("Dentist check-up", "4_note_event")
        open("09:30", "5_failed", first = true)
        open("Dentist check-up", "6_event_open", tap = "EVENT")
    }
}

@Config(qualifiers = "+night")
class DarkInspectorLayoutScreenshotTest : InspectorLayoutScreenshotTest() {
    override val theme: String = "dark"
}

/** Pixel 8 Pro width with twice the height, so a long inspector shows in full. */
internal const val TALL_PHONE = "w448dp-h1900dp-normal-long-notround-any-xxhdpi-keyshidden-nonav"
