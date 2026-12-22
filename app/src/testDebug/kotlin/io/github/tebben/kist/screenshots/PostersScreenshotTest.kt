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
import androidx.compose.ui.graphics.Color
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
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.core.model.SpaceColorPalette
import io.github.tebben.kist.debug.DebugDemoSeeder
import io.github.tebben.kist.ui.components.ThumbnailCache
import io.github.tebben.kist.ui.index.BandHeading
import io.github.tebben.kist.ui.index.IndexDark
import io.github.tebben.kist.ui.index.IndexLight
import io.github.tebben.kist.ui.index.Ix
import io.github.tebben.kist.ui.index.LocalIndexColors
import io.github.tebben.kist.ui.index.MonthHeading
import io.github.tebben.kist.ui.index.block
import io.github.tebben.kist.ui.index.spaceTone
import io.github.tebben.kist.ui.theme.KistTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
    private companion object {
        /** Height of the made-up status bar in pixels, about a Pixel 7 Pro's. */
        const val STATUS_BAR = 145
    }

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

    /** The heading block runs up behind the status bar, and the clock changes ink with it, also when it scrolls away. */
    @Test
    fun headingRunsBehindTheStatusBar() {
        DebugDemoSeeder.seed(app)
        // A longer receipt, so its page can scroll the heading away.
        app.container.dbHelper.writableDatabase
            .execSQL("UPDATE derived_enrichments SET ocr_text = ocr_text || ? WHERE ocr_text LIKE 'ALBERT HEIJN%'", arrayOf("\nBANANEN\nKOFFIE\nBROOD\nKAAS\nEIEREN\nTOMATEN"))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val dark = theme == "dark"
            fun step(name: String, onBlock: Boolean) {
                shot(name)
                scenario.onActivity {
                    val darkIcons = WindowCompat.getInsetsController(it.window, it.window.decorView).isAppearanceLightStatusBars
                    // Dark icons belong on the grey block in dark, and on the page in light.
                    assertEquals("dark icons on $name", dark == onBlock, darkIcons)
                }
                val colors = if (dark) IndexDark else IndexLight
                scenario.onActivity {
                    val screen = it.window.decorView
                    val top = Bitmap.createBitmap(screen.width, STATUS_BAR, Bitmap.Config.ARGB_8888)
                    screen.draw(Canvas(top))
                    for (x in listOf(2, top.width / 2, top.width - 2)) for (y in listOf(2, STATUS_BAR - 2)) {
                        assertEquals("behind the status bar on $name", if (onBlock) colors.block else colors.bg, Color(top.getPixel(x, y)))
                    }
                }
            }
            settle()
            scenario.onActivity {
                val insets = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0)).build()
                // Robolectric has no status bar and says so again on every layout; this keeps ours.
                ViewCompat.setOnApplyWindowInsetsListener(it.window.decorView) { view, _ -> ViewCompat.onApplyWindowInsets(view, insets) }
                it.window.decorView.requestApplyInsets()
            }
            settle()
            step("20_save", onBlock = false)
            composeRule.onAllNodesWithText("Weekly groceries", substring = true, useUnmergedTree = true).onFirst().performClick()
            settle()
            step("21_memory", onBlock = true)
            composeRule.onAllNodesWithText("Weekly groceries", substring = true, useUnmergedTree = true).onLast().performTouchInput { swipeUp(startY = 0f, endY = -160f, durationMillis = 1_200) }
            settle()
            step("22_memory_moving", onBlock = true)
            // The text it read opens under the photo.
            composeRule.onNodeWithText("Text in the photo").performClick()
            settle()
            composeRule.onNodeWithText("Text in the photo").performTouchInput { swipeUp(startY = 0f, endY = -1_600f, durationMillis = 1_200) }
            settle()
            step("23_memory_scrolled", onBlock = false)
            Espresso.pressBack()
            settle()
            step("24_save_again", onBlock = false)
            composeRule.onNodeWithContentDescription("Find tab").performClick()
            settle()
            step("25_find", onBlock = true)
            composeRule.onNodeWithText("Travel").performClick()
            settle()
            step("26_space", onBlock = true)
            list().performTouchInput { swipeUp(durationMillis = 1_200) }
            settle()
            step("26b_space_scrolled", onBlock = false)
            Espresso.pressBack()
            settle()
            composeRule.onNodeWithContentDescription("Calendar tab").performClick()
            settle()
            step("27_calendar", onBlock = false)
            composeRule.onNodeWithContentDescription("Find tab").performClick()
            settle()
            repeat(2) { round ->
                composeRule.onNode(hasSetTextAction()).performTextInput(if (round == 0) "When is the Lucas Meijer concert?" else "What did I pay for groceries?")
                composeRule.onNode(hasSetTextAction()).performImeAction()
                settle()
                step("28_ask_$round", onBlock = true)
            }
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
