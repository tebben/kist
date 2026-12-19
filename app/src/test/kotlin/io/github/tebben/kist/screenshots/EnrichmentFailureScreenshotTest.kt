package io.github.tebben.kist.screenshots

import android.content.ContentValues
import androidx.compose.ui.test.junit4.createEmptyComposeRule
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
import io.github.tebben.kist.core.model.EnrichmentStage
import io.github.tebben.kist.core.model.EnrichmentStatus
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A memory whose read failed: READ FAILED on its Stream slot, the why and RE-INDEX at the top of the inspector, retry in Local Engine. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_8_PRO, application = ScreenshotKistApplication::class)
class EnrichmentFailureScreenshotTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    private fun seed() = runBlocking {
        val repo = app.container.repository
        repo.captureQuickMemory(rawText = "Koffie met Marieke bij De Kas", scheduleAsyncEnrichment = false)!!
            .also { repo.enrichMemory(it.raw.id) }
        val broken = repo.captureQuickMemory(rawText = "Garantiebewijs wasmachine", scheduleAsyncEnrichment = false)!!
        // Written by hand: the real engines in tests do not fail on demand.
        val db = app.container.dbHelper.writableDatabase
        db.update(
            "derived_enrichments",
            ContentValues().apply { put("status", EnrichmentStatus.FAILED.name) },
            "memory_id = ?",
            arrayOf(broken.raw.id.toString())
        )
        db.insert("enrichment_failures", null, ContentValues().apply {
            put("memory_id", broken.raw.id)
            put("stage", EnrichmentStage.INDEX.name)
            put("reason", "IOException: cannot decode image")
            put("failed_at_iso", "2026-12-16T10:12:00")
        })
    }

    private fun settle() {
        repeat(6) {
            Thread.sleep(200)
            composeRule.mainClock.advanceTimeBy(500)
        }
        composeRule.waitForIdle()
    }

    private fun capture(name: String) =
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/enrichment-failure/$name.png")

    private fun render(prefix: String) {
        seed()
        ActivityScenario.launch(MainActivity::class.java).use {
            settle()
            capture("${prefix}_1_stream")
            composeRule.onNodeWithText("Garantiebewijs", substring = true).performClick()
            settle()
            composeRule.onNodeWithText("DETAILS").performScrollTo().performClick()
            settle()
            composeRule.onNodeWithText("↻ RE-INDEX").performScrollTo()
            settle()
            capture("${prefix}_2_inspector_details")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithText("OCR").performClick()
            settle()
            composeRule.onNodeWithText("ARCHIVE INDEX").performScrollTo().performClick()
            settle()
            composeRule.onNodeWithText("↻ retry failed").performScrollTo()
            settle()
            capture("${prefix}_3_local_engine")
        }
    }

    @Test
    @Config(qualifiers = "+night")
    fun dark() = render("dark")

    @Test
    fun light() = render("light")
}
