package io.github.tebben.kist.ui.stream

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertIsDisplayed
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.screenshots.PIXEL_8_PRO
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import io.github.tebben.kist.ui.theme.KistTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A memory the user just saved is scrolled into view: the top when newest, its slot when it sorts lower. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_8_PRO, application = ScreenshotKistApplication::class)
class StreamJumpToSavedTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    private fun seed(count: Int): List<Long> = runBlocking {
        val repo = app.container.repository
        (1..count).map { n ->
            val record = repo.captureQuickMemory(rawText = "Older note number $n", scheduleAsyncEnrichment = false)!!
            repo.enrichMemory(record.raw.id)
            record.raw.id
        }
    }

    private fun settle(rounds: Int = 8) = repeat(rounds) {
        Thread.sleep(150)
        composeRule.mainClock.advanceTimeBy(200)
        composeRule.waitForIdle()
    }

    @Test
    @Config(qualifiers = "+night")
    fun `saving from the composer scrolls a scrolled-down stream back to the top`() {
        seed(30)
        ActivityScenario.launch(MainActivity::class.java).use {
            settle()
            composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(25)
            settle(2)

            composeRule.onNode(hasSetTextAction()).performTextInput("Fietsslot code 4711")
            composeRule.onNodeWithContentDescription("Save memory").performClick()
            // Catch the slot while it is still lit, then let the flash fade.
            repeat(3) {
                Thread.sleep(150)
                composeRule.mainClock.advanceTimeBy(100)
            }
            composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/stream-jump/dark_01_saved_note_top.png")
            settle()
            composeRule.onNodeWithText("Fietsslot code 4711", substring = true).assertIsDisplayed()
        }
    }

    @Test
    @Config(qualifiers = "+night")
    fun `an older memory far down the stream is scrolled to its slot`() {
        val ids = seed(120)
        val oldId = ids[5]
        app.container.dbHelper.writableDatabase.execSQL(
            "UPDATE raw_memories SET raw_text = 'Old photo from the 2019 holiday', captured_date = '2019-06-01' WHERE id = $oldId"
        )
        val memories = runBlocking { app.container.repository.listRecentMemories(200) }
        check(memories.last().raw.id == oldId)

        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity {
                it.setContent {
                    KistTheme {
                        StreamScreen(
                            memories = memories,
                            draftText = "",
                            draftMediaUri = null,
                            enginePillLabel = "LOCAL · FALLBACK",
                            isEngineDownloading = false,
                            hasActiveEngine = false,
                            onDraftTextChange = {},
                            onDraftMediaChange = {},
                            onSubmitCapture = {},
                            onSelectMemory = {},
                            onOpenMedia = {},
                            onOpenEngine = {},
                            resolveMediaFile = { null },
                            jumpToMemoryId = oldId
                        )
                    }
                }
            }
            composeRule.mainClock.advanceTimeBy(300)
            composeRule.waitForIdle()
            composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/stream-jump/dark_02_old_memory_slot.png")
            composeRule.onNodeWithText("Old photo from the 2019 holiday", substring = true).assertIsDisplayed()
        }
    }
}
