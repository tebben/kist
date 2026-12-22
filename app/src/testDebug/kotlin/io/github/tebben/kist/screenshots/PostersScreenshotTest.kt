package io.github.tebben.kist.screenshots

import android.animation.ValueAnimator
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.core.model.SpaceColorPalette
import io.github.tebben.kist.core.engine.EventResolver
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.debug.DebugDemoSeeder
import io.github.tebben.kist.ui.components.ThumbnailCache
import io.github.tebben.kist.ui.index.BandHeading
import io.github.tebben.kist.ui.index.IndexDark
import io.github.tebben.kist.ui.index.IndexLight
import io.github.tebben.kist.ui.index.Ix
import io.github.tebben.kist.ui.index.LocalIndexColors
import io.github.tebben.kist.ui.index.MonthHeading
import io.github.tebben.kist.ui.index.spaceTone
import io.github.tebben.kist.ui.theme.KistTheme
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Poster blocks (ADR 0029) on the debug demo vault. PNGs land in `posters/<theme>/`. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_7_PRO, application = ScreenshotKistApplication::class)
open class PostersScreenshotTest {
    protected open val theme: String = "light"

    @get:Rule
    val composeRule = createEmptyComposeRule()
    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
    }

    private fun settle() = repeat(6) {
        Thread.sleep(250)
        composeRule.mainClock.advanceTimeBy(500)
    }

    private fun shot(name: String) {
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/posters/$theme/$name.png")
    }

    private fun list() = composeRule.onAllNodes(hasScrollToNodeAction()).onFirst()

    @Test
    fun streamMonthsFindAndAsk() {
        DebugDemoSeeder.seed(app)
        ActivityScenario.launch(MainActivity::class.java).use {
            settle()
            shot("01_save")
            list().performScrollToNode(hasText("NOV"))
            list().performTouchInput { swipeUp(startY = height * 0.8f, endY = height * 0.42f, durationMillis = 1_200) }
            settle()
            shot("02_month")
            composeRule.onNodeWithContentDescription("Find tab").performClick()
            settle()
            shot("03_find")
            composeRule.onNodeWithText("Finance").performClick()
            // The narrowed list is read on another thread.
            composeRule.waitUntil(10_000) { composeRule.onAllNodesWithText("Order M3", substring = true).fetchSemanticsNodes().isEmpty() }
            shot("04_space")
            composeRule.onAllNodesWithText("Receipts").onFirst().performClick()
            settle()
            shot("04b_space_receipts")
            Espresso.pressBack()
            settle()
            composeRule.onNode(hasSetTextAction()).performTextInput("When is the Lucas Meijer concert?")
            composeRule.onNode(hasSetTextAction()).performImeAction()
            settle()
            shot("05_ask")
        }
    }

    /** With no event ahead the Next strip stays, in grey, and still opens Calendar. */
    @Test
    fun saveWithoutUpcomingEvents() {
        DebugDemoSeeder.seed(app)
        runBlocking {
            val repository = app.container.repository
            val today = KistClock.today()
            repository.listAllMemories()
                .filter { EventResolver.resolve(it, today)?.isUpcoming(today) == true }
                .forEach { repository.deleteMemory(it.raw.id) }
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            settle()
            shot("01b_save_nothing_planned")
            composeRule.onNodeWithText("Nothing planned").performClick()
            settle()
            composeRule.onNodeWithText("Nothing planned").assertDoesNotExist()
        }
    }

    @Test
    fun memoryPages() {
        DebugDemoSeeder.seed(app)
        val ticket = runBlocking { app.container.repository.listAllMemories() }.first { it.raw.text.contains("Lucas Meijer") && it.raw.mediaRelPath != null }
        ThumbnailCache.put(ThumbnailCache.pdfPageKey(app.container.mediaFileFor(ticket.raw.mediaRelPath)!!), ticketPage())
        ActivityScenario.launch(MainActivity::class.java).use {
            settle()
            composeRule.onAllNodesWithText("Concert Lucas Meijer", substring = true, useUnmergedTree = true).onLast().performClick()
            settle()
            shot("06_ticket")
            Espresso.pressBack()
            settle()
            composeRule.onAllNodesWithText("Weekly groceries", substring = true, useUnmergedTree = true).onFirst().performClick()
            settle()
            shot("07_receipt")
            Espresso.pressBack()
            settle()
            composeRule.onAllNodesWithText("Fresh double espresso", substring = true, useUnmergedTree = true).onFirst().performClick()
            settle()
            shot("08_photo")
            // The bar's pages work from a memory: the page it came from closes it, another one opens.
            composeRule.onAllNodesWithContentDescription("Save tab").onLast().performClick()
            settle()
            composeRule.onNodeWithContentDescription("Edit").assertDoesNotExist()
            composeRule.onAllNodesWithText("Fresh double espresso", substring = true, useUnmergedTree = true).onFirst().performClick()
            settle()
            composeRule.onAllNodesWithContentDescription("Find tab").onLast().performClick()
            settle()
            composeRule.onNodeWithContentDescription("Edit").assertDoesNotExist()
            composeRule.onNodeWithContentDescription("Find tab").assertIsSelected()
        }
    }

    @Test
    fun nextTurnsOrangeTheDayBefore() {
        DebugDemoSeeder.seed(app)
        app.container.dbHelper.writableDatabase
            .execSQL("UPDATE derived_enrichments SET event_dates = REPLACE(event_dates, '2026-12-18', '2026-12-17')")
        ActivityScenario.launch(MainActivity::class.java).use {
            settle()
            composeRule.onNodeWithText("Tomorrow", substring = true).assertExists()
            shot("09_next_tomorrow")
        }
    }

    /** Every palette colour, long and short words up the band, and the widest month. */
    @Test
    fun blocks() {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity {
                it.setContent {
                    val dark = theme == "dark"
                    KistTheme(darkTheme = dark) {
                        CompositionLocalProvider(LocalIndexColors provides if (dark) IndexDark else IndexLight) {
                            Column(Modifier.fillMaxSize().background(LocalIndexColors.current.bg), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                val words = listOf("Trips", "Food", "Home", "Weekend projects and repairs", "Work", "Inbox", "Administration", "Garden", "Health")
                                words.forEachIndexed { index, word ->
                                    BandHeading(word, spaceTone(SpaceColorPalette.options[index])) { Text("One line", style = Ix.title, color = LocalIndexColors.current.ink) }
                                }
                                MonthHeading("Mar", "2026", 14, IntArray(31) { day -> if (day % 3 == 0) 1 else 0 })
                            }
                        }
                    }
                }
            }
            shot("10_blocks")
        }
    }

    /** A made-up ticket page. */
    private fun ticketPage() = Bitmap.createBitmap(1440, 1152, Bitmap.Config.ARGB_8888).also { page ->
        val canvas = Canvas(page)
        canvas.drawColor(0xFFFFFFFF.toInt())
        val ink = Paint().apply { color = 0xFF111111.toInt() }
        for (line in 0 until 8) canvas.drawRect(100f, 120f + line * 90f, if (line % 2 == 0) 720f else 560f, 160f + line * 90f, ink)
        for (x in 0 until 25) for (y in 0 until 25) if ((x * 7 + y * 13 + x * y) % 3 != 0) canvas.drawRect(840f + x * 20, 120f + y * 20, 860f + x * 20, 140f + y * 20, ink)
    }.asImageBitmap()
}

@Config(qualifiers = "+night")
class DarkPostersScreenshotTest : PostersScreenshotTest() {
    override val theme = "dark"
}
