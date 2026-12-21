package io.github.tebben.kist.screenshots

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
import io.github.tebben.kist.ui.index.IxFlair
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


@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_7_PRO, application = ScreenshotKistApplication::class)
class FlairScreenshotTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()
    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
        DebugDemoSeeder.seed(app)
    }

    private fun shot(name: String) {
        composeRule.mainClock.advanceTimeBy(1_500)
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/flair/$name.png")
    }

    private fun settle() = repeat(6) { Thread.sleep(250); composeRule.mainClock.advanceTimeBy(500) }

    @Test @Config(qualifiers = "+night") fun darkOff() = run("off")
    @Test @Config(qualifiers = "+night") fun darkOn() = run("on")

    private fun run(tag: String) {
        IxFlair.on = tag == "on"
        ActivityScenario.launch(MainActivity::class.java).use {
            settle()
            shot("${tag}_01_list")
            composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("NOV"))
            settle()
            shot("${tag}_02_month")
            repeat(25) { composeRule.onNode(hasScrollToNodeAction()).performTouchInput { swipeUp() }; settle() }
            shot("${tag}_03_end")
            composeRule.onNodeWithText("Calendar").performClick()
            settle()
            shot("${tag}_04_calendar")
        }
        IxFlair.on = false
    }
}
