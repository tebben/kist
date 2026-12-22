package io.github.tebben.kist.ui.index

import android.animation.ValueAnimator
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.screenshots.PIXEL_7_PRO
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Looking at the Calendar or the Map leaves Find as it was, and the Map says when Find narrows its pins. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_7_PRO, application = ScreenshotKistApplication::class)
class FindFilterKeptTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Before
    fun setUp() {
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
    }

    private fun settle() {
        repeat(6) {
            Thread.sleep(200)
            composeRule.mainClock.advanceTimeBy(500)
        }
        composeRule.waitForIdle()
    }

    private fun tab(name: String) {
        composeRule.onNodeWithContentDescription("$name tab").performClick()
        settle()
    }

    @Test
    fun `a type picked in Find survives Calendar and Map`() {
        val repo = ApplicationProvider.getApplicationContext<KistApplication>().container.repository
        runBlocking { listOf("Tandarts 2026-12-23 09:30", "Boeken lezen").forEach { repo.enrichMemory(repo.captureQuickMemory(it, scheduleAsyncEnrichment = false)!!.raw.id) } }
        ActivityScenario.launch(MainActivity::class.java).use {
            settle()
            tab("Find")
            composeRule.onNodeWithText("Notes").performClick()
            settle()
            tab("Calendar")
            tab("Map")
            composeRule.onNodeWithText("Notes", substring = true).assertExists()
            composeRule.onNodeWithText("SHOW ALL", substring = true).performClick()
            settle()
            composeRule.onNodeWithText("Notes", substring = true).assertDoesNotExist()
            tab("Find")
            composeRule.onNodeWithText("Boeken lezen").assertExists()
            composeRule.onNodeWithText("SHOW EVERYTHING").assertExists()
        }
    }
}
