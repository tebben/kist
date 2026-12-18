package io.github.tebben.kist.screenshots

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Recipe type in dark mode: COOK slot code in Stream, Inspector type picker on a note, Vault RECIPES filter. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_8_PRO, application = ScreenshotKistApplication::class)
class RecipeScreenshotTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    private fun seed() = runBlocking {
        val repo = app.container.repository
        listOf(
            "Boodschappen\n500 g gehakt\n1 l melk\n1 kg aardappelen\nbrood",
            "Fluffy pancakes\nServes 4\nIngredients\n200 g plain flour\n1 tsp baking powder\n300 ml milk\n1 egg\n" +
                "Method\nWhisk the flour and baking powder, stir in the milk and egg. Fry 2 minutes each side.",
            "Romige pasta met zalm | Allerhande\nhttps://www.ah.nl/allerhande/recept/R-R1194316/romige-pasta-met-zalm",
            "Lasagne van oma\nIngrediënten (4 personen)\n- 500 g rundergehakt\n- 2 tenen knoflook\n" +
                "- 400 g tomatenblokjes\nBereiding\nVerwarm de oven voor op 180 °C. Bak het gehakt rul en bak 40 minuten."
        ).forEach { text ->
            val record = repo.captureQuickMemory(rawText = text, scheduleAsyncEnrichment = false)!!
            repo.enrichMemory(record.raw.id)
        }
    }

    private fun shot(name: String) {
        composeRule.mainClock.advanceTimeBy(1_500)
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/recipe/$name.png")
    }

    @Test
    @Config(qualifiers = "+night")
    fun recipes() {
        seed()
        ActivityScenario.launch(MainActivity::class.java).use {
            shot("dark_01_stream_recipes")
            composeRule.onNodeWithText("Lasagne van oma", substring = true).performClick()
            composeRule.onNodeWithText("TYPE").performScrollTo().performClick()
            shot("dark_02_inspector_recipe_note")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithContentDescription("Vault").performClick()
            composeRule.onNodeWithText("ALL TYPES").performClick()
            composeRule.onNodeWithText("RECIPES").performScrollTo().performClick()
            repeat(6) {
                Thread.sleep(250)
                composeRule.mainClock.advanceTimeBy(500)
            }
            shot("dark_03_vault_recipes_filter")
        }
    }
}
