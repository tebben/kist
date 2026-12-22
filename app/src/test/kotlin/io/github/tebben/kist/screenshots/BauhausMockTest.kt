package io.github.tebben.kist.screenshots

import android.animation.ValueAnimator
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.debug.DebugDemoSeeder
import io.github.tebben.kist.ui.index.Mock
import io.github.tebben.kist.ui.index.MockScheme
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_7_PRO, application = ScreenshotKistApplication::class)
open class BauhausMockTest {
    protected open val theme = "light"
    @get:Rule val rule = createEmptyComposeRule()

    @Before fun setUp() {
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
        DebugDemoSeeder.seed(ApplicationProvider.getApplicationContext<KistApplication>())
    }
    @After fun reset() { Mock.scheme = MockScheme.CURRENT }

    private fun settle() = repeat(6) { Thread.sleep(200); rule.mainClock.advanceTimeBy(500) }

    private fun run(scheme: MockScheme, soon: Boolean = false, finish: Boolean = false) {
        Mock.finish = finish
        Mock.pdfPage = if (finish) javaClass.getResourceAsStream("/mock/ticket_page.png")!!.use { android.graphics.BitmapFactory.decodeStream(it).asImageBitmap() } else null
        Mock.scheme = scheme
        fun shot(name: String) {
            settle()
            rule.onRoot().captureRoboImage("build/outputs/roborazzi/bauhaus/${theme}_${name}_${scheme.name.lowercase()}${if (finish) "_finish" else ""}.png")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            settle()
            shot(if (soon) "1_stream_soon" else "1_stream")
            if (soon) return
            rule.onAllNodesWithText("Concert Lucas Meijer", substring = true, useUnmergedTree = true).onLast().performClick()
            shot("5_event")
            Espresso.pressBack(); settle()
            rule.onAllNodesWithText("Weekly groceries", substring = true, useUnmergedTree = true).onFirst().performClick()
            settle(); settle(); shot("6_receipt")
            Espresso.pressBack(); settle()
            rule.onAllNodesWithText("Fresh double espresso", substring = true, useUnmergedTree = true).onFirst().performClick()
            settle(); shot("7_photo")
            if (finish) return
            Espresso.pressBack(); settle()
            val list = rule.onAllNodes(hasScrollToNodeAction()).onFirst()
            list.performScrollToNode(hasText("NOV"))
            list.performTouchInput { swipeUp(startY = height * 0.8f, endY = height * (if (scheme == MockScheme.TYPE) 0.62f else 0.42f), durationMillis = 1200) }
            shot("2_months")
            rule.onNodeWithContentDescription("Find tab").performClick()
            shot("3_find")
            rule.onNode(hasSetTextAction()).performTextInput("When is the Lucas Meijer concert?")
            rule.onNode(hasSetTextAction()).performImeAction()
            settle()
            shot("4_ask")
        }
    }

    @Test fun current() = run(MockScheme.CURRENT)
    @Test fun blocks() = run(MockScheme.BLOCKS)
    @Test fun ink() = run(MockScheme.INK)
    @Test fun spaces() = run(MockScheme.SPACES)
    @Test fun spines() = run(MockScheme.SPINES)
    @Test fun mixA() = run(MockScheme.MIX_A)
    @Test fun mixB() = run(MockScheme.MIX_B)
    @Test fun finish() = run(MockScheme.MIX_A, finish = true)
    @Test fun soon() {
        // The concert is tomorrow instead of the day after.
        ApplicationProvider.getApplicationContext<KistApplication>().container.dbHelper.writableDatabase
            .execSQL("UPDATE derived_enrichments SET event_dates = REPLACE(event_dates, '2026-12-18', '2026-12-17')")
        run(MockScheme.MIX_A, soon = true)
    }
    @Test fun type() = run(MockScheme.TYPE)
}

@Config(qualifiers = "+night")
class DarkBauhausMockTest : BauhausMockTest() { override val theme = "dark" }
