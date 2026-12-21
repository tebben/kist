package io.github.tebben.kist.screenshots

import io.github.tebben.kist.ui.index.IxChip
import io.github.tebben.kist.ui.index.IxKeyStyle
import io.github.tebben.kist.ui.index.IxKey
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.background
import androidx.compose.ui.test.down
import android.animation.ValueAnimator
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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
import io.github.tebben.kist.core.engine.backup.BackupManifest
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.debug.DebugDemoSeeder
import io.github.tebben.kist.lock.AppLockState
import io.github.tebben.kist.lock.LockTimeout
import io.github.tebben.kist.ui.engine.BackupUiState
import io.github.tebben.kist.ui.index.BackupMessageContent
import io.github.tebben.kist.ui.index.BackupWorkingContent
import io.github.tebben.kist.ui.index.ConfirmRestoreContent
import io.github.tebben.kist.ui.index.ExportPassphraseContent
import io.github.tebben.kist.ui.index.IndexDark
import io.github.tebben.kist.ui.index.IndexLight
import io.github.tebben.kist.ui.index.IndexLockScreen
import io.github.tebben.kist.ui.index.IxRule
import io.github.tebben.kist.ui.index.KnownPlaceDraft
import io.github.tebben.kist.ui.index.KnownPlaceEditorContent
import io.github.tebben.kist.ui.index.LocalIndexColors
import io.github.tebben.kist.ui.index.RestorePassphraseContent
import io.github.tebben.kist.ui.map.MapBase
import io.github.tebben.kist.ui.theme.KistTheme
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode


/**
 * The small marks of the Index list and calendar, on the debug demo vault: the day strip under a month heading, the
 * end of the list, the NOW rule in the calendar, and a held key. PNGs land in `index-marks/<theme>/`.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_7_PRO, application = ScreenshotKistApplication::class)
open class IndexMarksScreenshotTest {
    protected open val theme: String = "light"

    @get:Rule
    val composeRule = createEmptyComposeRule()
    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
    }

    private fun shot(name: String) {
        composeRule.mainClock.advanceTimeBy(1_500)
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/index-marks/$theme/$name.png")
    }

    private fun settle() = repeat(6) {
        Thread.sleep(250)
        composeRule.mainClock.advanceTimeBy(500)
    }

    @Test
    fun listAndCalendar() {
        DebugDemoSeeder.seed(app)
        ActivityScenario.launch(MainActivity::class.java).use {
            settle()
            composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("NOV"))
            settle()
            shot("01_month_day_strip")
            repeat(25) {
                composeRule.onNode(hasScrollToNodeAction()).performTouchInput { swipeUp() }
                settle()
            }
            shot("02_list_end")
            composeRule.onNodeWithContentDescription("Calendar tab").performClick()
            settle()
            shot("03_calendar_now")
        }
    }

    @Test
    fun heldKey() {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity {
                it.setContent {
                    val dark = theme == "dark"
                    KistTheme(darkTheme = dark) {
                        CompositionLocalProvider(LocalIndexColors provides if (dark) IndexDark else IndexLight) {
                            Row(Modifier.background(if (dark) IndexDark.bg else IndexLight.bg).padding(16.dp)) {
                                IxKey("Edit", {}, Modifier.padding(end = 8.dp))
                                IxKey("Held", {}, Modifier.padding(end = 8.dp))
                                IxKey("Save", {}, style = IxKeyStyle.PRIMARY)
                            }
                        }
                    }
                }
            }
            composeRule.onNodeWithText("Held").performTouchInput { down(center) }
            shot("04_held_key")
        }
    }
}

/** Same marks with the system in dark mode. */
@Config(qualifiers = "+night")
class DarkIndexMarksScreenshotTest : IndexMarksScreenshotTest() {
    override val theme: String = "dark"
}
