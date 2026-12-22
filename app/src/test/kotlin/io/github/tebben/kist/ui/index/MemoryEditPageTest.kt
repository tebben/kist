package io.github.tebben.kist.ui.index

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.screenshots.PIXEL_7_PRO
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import io.github.tebben.kist.ui.MemoryChanges
import io.github.tebben.kist.ui.theme.KistTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Save sends what the user changed, and nothing the AI wrote while the page was open. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = PIXEL_7_PRO, application = ScreenshotKistApplication::class)
class MemoryEditPageTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()
    private var shown by mutableStateOf<MemoryRecord?>(null)
    private val saved = mutableListOf<MemoryChanges>()
    private var closed = false
    private var back: () -> Unit = {}

    private fun edit(block: () -> Unit) {
        shown = runBlocking { app.container.repository.captureQuickMemory("Pasta\nbij Sanne", scheduleAsyncEnrichment = false)!! }
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                back = activity.onBackPressedDispatcher::onBackPressed
                activity.setContent {
                    KistTheme { MemoryEditPage(shown!!, emptyList(), MemoryEdits({ saved += it }, emptyList()), resolveMediaFile = { null }, onClose = { closed = true }) }
                }
            }
            block()
        }
    }

    @Test
    fun `an AI result that lands meanwhile is not undone`() = edit {
        composeRule.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("Pasta met Sanne")
        composeRule.runOnIdle { shown = shown!!.let { it.copy(derived = it.derived.copy(mediaType = MediaType.RECIPE)) } }
        composeRule.onNodeWithText("Save").performClick()
        composeRule.waitForIdle()
        assertEquals("Pasta met Sanne\nbij Sanne", saved.single().text)
        assertNull(saved.single().type)
    }

    @Test
    fun `leaving with changes asks first`() = edit {
        composeRule.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("Iets anders")
        composeRule.runOnIdle { back() }
        composeRule.onNodeWithText("Keep editing").assertExists()
        assertTrue(!closed)
        composeRule.onNodeWithText("Discard").performClick()
        composeRule.runOnIdle { assertTrue(closed && saved.isEmpty()) }
    }
}
