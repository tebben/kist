package io.github.tebben.kist.screenshots

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.core.engine.AskProgress
import io.github.tebben.kist.core.engine.ModelCatalog
import io.github.tebben.kist.core.model.AskResult
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.SourceCitation
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.ui.ask.AnsweredAsk
import io.github.tebben.kist.ui.ask.AskScreen
import io.github.tebben.kist.ui.ask.AskStep
import io.github.tebben.kist.ui.theme.KistTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Memory text formatting in dark mode: markdown notes and a plain note with a link, phone number and date in
 * Stream, then each opened in the Inspector. Output: `formatting/dark_*.png`.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_8_PRO, application = ScreenshotKistApplication::class)
class FormattingScreenshotTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    private fun seed() = runBlocking {
        val repo = app.container.repository
        listOf(PLAIN_NOTE, RECIPE_NOTE, LIST_NOTE).forEach { text ->
            val record = repo.captureQuickMemory(rawText = text, scheduleAsyncEnrichment = false)!!
            repo.enrichMemory(record.raw.id)
        }
    }

    private fun shot(name: String) {
        composeRule.mainClock.advanceTimeBy(1_500)
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/formatting/$name.png")
    }

    @Test
    @Config(qualifiers = "+night")
    fun formatting() {
        seed()
        ActivityScenario.launch(MainActivity::class.java).use {
            shot("dark_01_stream")
            composeRule.onNodeWithText("Lasagne van oma", substring = true).performClick()
            shot("dark_02_inspector_recipe")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithText("Boodschappen", substring = true).performClick()
            shot("dark_03_inspector_list")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithText("belt terug over", substring = true).performClick()
            shot("dark_04_inspector_links")
        }
    }

    companion object {
        const val LIST_NOTE = "## Boodschappen\n- [x] melk\n- [ ] 500 g gehakt\n- [ ] **brood** (volkoren)\n- [ ] eieren"

        const val RECIPE_NOTE = "# Lasagne van oma\n_4 personen · 1 uur_\n\n## Ingrediënten\n- 500 g rundergehakt\n" +
            "- 2 tenen knoflook\n- 400 g tomatenblokjes\n\n## Bereiding\n1. Verwarm de oven voor op **180 °C**.\n" +
            "2. Bak het gehakt rul.\n3. Laag om laag in de schaal, 40 minuten bakken.\n\n" +
            "> Tip van oma: een dag van tevoren maken."

        const val PLAIN_NOTE = "Garage Jansen belt terug over de APK\nAfspraak 2027-01-09 om 10:00\n" +
            "Tel 06-12345678\nhttps://www.garagejansen.nl/apk"
    }
}

/** An Ask answer that lists items, as the model may now write it. Output: `formatting/dark_05_ask_list.png`. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_8_PRO, application = ScreenshotKistApplication::class)
class FormattingAskScreenshotTest {

    @get:Rule(order = 0)
    val hostActivity = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Application>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun darkAskList() {
        val inbox = Space(id = 1, code = "INBOX", name = "Inbox", colorHex = 0xFF8A8A8A)
        val answer = AnsweredAsk(
            AskResult(
                question = "Wat heb ik nodig voor de lasagne van oma?",
                answer = "Voor de lasagne van oma [MEM·002] heb je nodig:\n- 500 g rundergehakt\n- 2 tenen knoflook\n" +
                    "- 400 g tomatenblokjes\n\nBak hem **40 minuten** op 180 °C.",
                citations = listOf(
                    SourceCitation(
                        memoryId = 2, memoryCode = "MEM·002", title = "Lasagne van oma", capturedDate = "2026-12-16",
                        space = inbox, kind = MemoryKind.FACT, mediaRelPath = null
                    )
                ),
                usedDateMath = false,
                usedModelId = ModelCatalog.GEMMA_4_E2B_ID
            ),
            steps = listOf(
                AskStep(AskProgress.Retrieving, 0, 420),
                AskStep(AskProgress.Generating(ModelCatalog.GEMMA_4_E2B_ID), 420, 3_100)
            )
        )
        composeRule.setContent {
            KistTheme(darkTheme = true) {
                AskScreen(
                    answers = listOf(answer),
                    spaces = listOf(inbox),
                    selectedScopeSpace = null,
                    queryText = "",
                    isQuerying = false,
                    pendingAsk = null,
                    onQueryTextChange = {},
                    onSelectScope = {},
                    onSubmitQuery = {},
                    onClickCitation = {},
                    resolveMediaFile = { null }
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/formatting/dark_05_ask_list.png")
    }
}
