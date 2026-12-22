package io.github.tebben.kist.screenshots

import android.animation.ValueAnimator
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.share.ShareReceiverActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Several photos shared into Kist (ADR 0030): one memory at once, and the choice to have them separately. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_7_PRO, application = ScreenshotKistApplication::class)
open class ShareSheetScreenshotTest {

    protected open val theme: String = "light"

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
        Robolectric.setupContentProvider(TestAttachmentProvider::class.java, TestAttachmentProvider.AUTHORITY)
    }

    private fun settle() = repeat(8) {
        Thread.sleep(200)
        // Closing the sheet leaves no Compose content that would run the main thread's queue.
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.mainClock.advanceTimeBy(500)
    }

    private fun shot(name: String) {
        settle()
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/share/$theme/$name.png")
    }

    private fun stored(): List<MemoryRecord> = runBlocking { app.container.repository.listAllMemories() }

    private fun shared(uris: List<Uri>, text: String? = null, block: (ActivityScenario<ShareReceiverActivity>) -> Unit) {
        val intent = Intent(app, ShareReceiverActivity::class.java)
            .setAction(Intent.ACTION_SEND_MULTIPLE)
            .setType("image/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        text?.let { intent.putExtra(Intent.EXTRA_TEXT, it) }
        ActivityScenario.launch<ShareReceiverActivity>(intent).use {
            settle()
            block(it)
        }
    }

    @Test
    fun oneMemoryOrSeparateOnesAndBack() = shared((1..5).map { TestPhotos.photo(app, it) }) { scenario ->
        shot("01_together")
        composeRule.onNodeWithText("One memory").assertIsSelected()
        assertEquals(listOf(5), stored().map { it.files.size })

        composeRule.onNodeWithText("5 separate").performClick()
        shot("02_separate")
        composeRule.onNodeWithText("5 separate").assertIsSelected()
        assertEquals(List(5) { 1 }, stored().map { it.files.size })

        // Turning the screen keeps the choice open.
        scenario.recreate()
        settle()
        composeRule.onNodeWithText("One memory").performClick()
        settle()
        val whole = stored().single()
        assertEquals((1..5).map { "IMG_$it.png" }, whole.files.map { it.name })
        composeRule.onNodeWithText("5 photos · on this phone", ignoreCase = true).assertExists()
    }

    @Test
    fun aNoteReachesEverySeparateMemory() = shared((1..2).map { TestPhotos.photo(app, it) }, text = "Gent") {
        composeRule.onNodeWithText("2 separate").performClick()
        settle()
        composeRule.onNodeWithText("Add a note to all 2").performTextInput("Autumn trip")
        composeRule.onNodeWithText("Done").performClick()
        settle()
        assertEquals(List(2) { "Gent\n\nAutumn trip" }, stored().map { it.raw.text })
    }

    @Test
    fun moreThanAMemoryHoldsIsSavedSeparately() = shared((1..21).map { TestPhotos.photo(app, it) }) {
        composeRule.onNodeWithText("One memory").assertDoesNotExist()
        assertEquals(List(21) { 1 }, stored().map { it.files.size })
    }
}

/** Same sheet with the system in dark mode. */
@Config(qualifiers = "+night")
class DarkShareSheetScreenshotTest : ShareSheetScreenshotTest() {
    override val theme: String = "dark"
}
