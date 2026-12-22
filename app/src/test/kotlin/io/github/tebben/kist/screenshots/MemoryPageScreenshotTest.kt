package io.github.tebben.kist.screenshots

import android.animation.ValueAnimator
import android.net.Uri
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.LocationSource
import io.github.tebben.kist.core.model.MemoryLocation
import io.github.tebben.kist.ui.components.ThumbnailCache
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A memory's page under its heading: the date beside the note, labelled rows, all text under the title. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_7_PRO, application = ScreenshotKistApplication::class)
open class MemoryPageScreenshotTest {
    protected open val theme: String = "light"

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
        Robolectric.setupContentProvider(TestAttachmentProvider::class.java, TestAttachmentProvider.AUTHORITY)
    }

    private fun settle() = repeat(6) {
        Thread.sleep(200)
        composeRule.mainClock.advanceTimeBy(500)
    }

    private fun shot(name: String) {
        settle()
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/memory/$theme/$name.png")
    }

    /** Saves [text], with what the local AI would leave when [summary] is given, and opens its page. */
    private fun opened(
        text: String,
        uris: List<Uri> = emptyList(),
        summary: String? = null,
        location: MemoryLocation? = null,
        daysBack: Long = 0,
        block: () -> Unit
    ) {
        runBlocking {
            val repo = app.container.repository
            val record = repo.captureMemory(text, uris, scheduleAsyncEnrichment = false, deviceLocation = location).record!!
            repo.enrichMemory(record.raw.id)
            if (daysBack > 0) repo.setUserDate(record.raw.id, KistClock.today().minusDays(daysBack))
            if (summary != null) {
                app.container.dbHelper.writableDatabase.execSQL(
                    "UPDATE derived_enrichments SET summary = ?, ocr_text = ?, tags_json = ? WHERE memory_id = ?",
                    arrayOf<Any>(summary, "GAZELLE\nFRAME NO GZ 4417 208", "[\"#fiets\",\"#klussen\"]", record.raw.id)
                )
            }
            record.files.filter { it.isImage }.forEach { ThumbnailCache.load(app.container.mediaFileFor(it.relPath)!!) }
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            settle()
            composeRule.onNodeWithText(text.lineSequence().first()).performClick()
            settle()
            block()
        }
    }

    private fun photoWithNote(block: () -> Unit) = opened(
        "Fiets opknappen\nAchterwiel richten, nieuwe ketting en het zadel vastzetten. Banden waren nog goed.",
        listOf(TestPhotos.photo(app, 1)),
        summary = "A blue city bike leaning against a brick wall, with the chain off.",
        location = MemoryLocation(52.07, 4.31, 12.0, LocationSource.DEVICE),
        block = block
    )

    @Test
    fun theDateStandsBesideTheNote() = photoWithNote {
        shot("01_photo_note")
        composeRule.onNodeWithText("SAVED").assertDoesNotExist()
        composeRule.onNodeWithText("Text in the photo").performClick()
        shot("02_read_text")
        composeRule.onNodeWithText("FRAME NO GZ 4417 208", substring = true).assertExists()
        composeRule.onNodeWithText("Text in the photo").performClick()
        settle()
        composeRule.onNodeWithText("FRAME NO GZ 4417 208", substring = true).assertDoesNotExist()
        // The date is a button of its own, as its row was.
        composeRule.onNode(hasContentDescription("Saved 16 Dec 2026", substring = true)).performClick()
        settle()
        composeRule.onNodeWithText("Saved on", ignoreCase = true).assertExists()
    }

    @Test
    fun largeType() {
        RuntimeEnvironment.setFontScale(1.5f)
        photoWithNote { shot("03_large_type") }
    }

    @Test
    fun aMovedLongNote() = opened(
        "Weekend in Gent\n\nTrain from Den Haag HS, change in Antwerp.\n\n- Belfry before eleven, it is quiet then\n- Waffles near the Graslei\n- Book the boat ahead\n\n" +
            "The hotel keeps the bags after checkout. Lotte has the key of the bike shed and wants it back after.",
        daysBack = 45
    ) {
        shot("04_long_note")
        composeRule.onNode(hasContentDescription("(moved)", substring = true)).assertExists()
    }

    @Test
    fun aTitleAloneSaysItsDateInARow() = opened("Huis van Lotte", listOf(TestPhotos.photo(app, 2))) {
        shot("05_title_only")
        composeRule.onNodeWithText("SAVED").assertExists()
        composeRule.onNodeWithText("16 Dec 2026 · 10:30").assertExists()
    }
}

/** Same steps with the system in dark mode. */
@Config(qualifiers = "+night")
class DarkMemoryPageScreenshotTest : MemoryPageScreenshotTest() {
    override val theme: String = "dark"
}
