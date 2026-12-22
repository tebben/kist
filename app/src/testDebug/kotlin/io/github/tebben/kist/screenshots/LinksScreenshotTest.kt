package io.github.tebben.kist.screenshots

import android.animation.ValueAnimator
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.debug.DebugDemoSeeder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Linking memories by hand (ADR 0028) on the debug demo vault: pick, see them linked, follow a link and come back,
 * unlink. PNGs land in `links/<theme>/`.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_7_PRO, application = ScreenshotKistApplication::class)
open class LinksScreenshotTest {
    protected open val theme: String = "light"

    @get:Rule
    val composeRule = createEmptyComposeRule()
    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()
    private val repo get() = app.container.repository

    @Before
    fun setUp() {
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
    }

    private fun shot(name: String) {
        composeRule.mainClock.advanceTimeBy(1_500)
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/links/$theme/$name.png")
    }

    private fun settle() = repeat(6) {
        Thread.sleep(250)
        composeRule.mainClock.advanceTimeBy(500)
    }

    /** Reads run on another thread, so how long they take depends on the machine. */
    private fun waitForText(text: String) = composeRule.waitUntil(10_000) {
        composeRule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    /** The end of the memory page. */
    private fun toEnd() = repeat(3) {
        composeRule.onRoot().performTouchInput { swipeUp(startY = height * 0.75f, endY = height * 0.1f) }
        settle()
    }

    @Test
    fun linkFollowAndUnlink() {
        DebugDemoSeeder.seed(app)
        val all = runBlocking { repo.listAllMemories() }
        val order = all.first { it.raw.text.startsWith("AEG dishwasher") }
        val warranty = all.first { it.raw.text.startsWith("AEG SX74HY21CE") }
        ActivityScenario.launch(MainActivity::class.java).use {
            settle()
            composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("AEG dishwasher replacement order"))
            composeRule.onNodeWithText("AEG dishwasher replacement order").performClick()
            settle()
            toEnd()
            composeRule.onNodeWithText("Link a memory").performClick()
            settle()
            shot("01_picker_newest")
            composeRule.onAllNodes(hasSetTextAction()).onLast().performTextInput("AEG warranty")
            settle()
            waitForText("extended 5-year")
            composeRule.onAllNodesWithText("extended 5-year", substring = true).onLast().performClick()
            composeRule.onAllNodes(isSelected()).onFirst().assertExists()
            shot("02_picker_ticked")
            composeRule.onNodeWithText("Link 1").performClick()
            waitForText("LINKED · 1")
            toEnd()
            shot("03_linked")
            assertEquals(listOf(warranty.raw.id), runBlocking { repo.linkedMemories(order.raw.id) }.map { it.raw.id })

            composeRule.onAllNodesWithText("extended 5-year", substring = true).onLast().performClick()
            settle()
            waitForText("LINKED · 1")
            toEnd()
            shot("04_other_side")
            Espresso.pressBack()
            settle()
            composeRule.onNodeWithText("Link a memory").assertExists()
            composeRule.onAllNodesWithText(order.raw.code, substring = true).onLast().assertExists()

            toEnd()
            composeRule.onNodeWithText("EDIT").performClick()
            shot("05_unlink")
            composeRule.onNodeWithContentDescription("Unlink ${warranty.raw.code}").performClick()
            settle()
            composeRule.onNodeWithText("LINKED · 1").assertDoesNotExist()
            assertEquals(emptyList<Long>(), runBlocking { repo.linkedMemories(order.raw.id) }.map { it.raw.id })
        }
    }

    @Test
    fun suggestAndDismiss() {
        DebugDemoSeeder.seed(app)
        val all = runBlocking { repo.listAllMemories() }
        val order = all.first { it.raw.text.startsWith("AEG dishwasher") }
        ActivityScenario.launch(MainActivity::class.java).use {
            settle()
            composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("AEG dishwasher replacement order"))
            composeRule.onNodeWithText("AEG dishwasher replacement order").performClick()
            settle()
            waitForText("SAME CODE · SX74HY21CE")
            toEnd()
            shot("06_suggested")
            composeRule.onNodeWithContentDescription("does not belong with this", substring = true).performClick()
            settle()
            composeRule.onNodeWithText("SAME CODE · SX74HY21CE").assertDoesNotExist()
            assertEquals(0, runBlocking { repo.suggestLinks(order.raw.id) }.size)
            assertEquals(0, runBlocking { repo.linkedMemories(order.raw.id) }.size)
        }
    }
}

/** Same steps with the system in dark mode. */
@Config(qualifiers = "+night")
class DarkLinksScreenshotTest : LinksScreenshotTest() {
    override val theme: String = "dark"
}
