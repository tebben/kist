package io.github.tebben.kist.screenshots

import io.github.tebben.kist.core.model.KistClock
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.core.model.MediaType
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * K.01 concept: a realistic archive (facts, a photo, a screenshot, a receipt) so Stream, Vault and the
 * memory inspector show every slot type. Dark mode only. Output: `build/outputs/roborazzi/concept/`.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_8_PRO, application = ScreenshotKistApplication::class)
class ConceptScreenshotTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    private fun shot(name: String) {
        composeRule.mainClock.advanceTimeBy(1_500)
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/concept/$name.png")
    }

    private fun seed() = runBlocking {
        Robolectric.setupContentProvider(TestAttachmentProvider::class.java, TestAttachmentProvider.AUTHORITY)
        val repo = app.container.repository
        suspend fun note(text: String) {
            repo.captureQuickMemory(rawText = text, scheduleAsyncEnrichment = false)?.let { repo.enrichMemory(it.raw.id) }
        }
        suspend fun image(name: String, text: String, type: MediaType, bitmap: Bitmap) {
            val file = File(app.cacheDir, name)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val uri = Uri.parse("content://${TestAttachmentProvider.AUTHORITY}/$name")
            val record = repo.captureQuickMemory(rawText = text, mediaUri = uri, scheduleAsyncEnrichment = false)
                ?: return
            repo.enrichMemory(record.raw.id)
            repo.setUserMediaType(record.raw.id, type)
        }
        note("Wifi password at the cabin in Ommen: forest-otter-42")
        note("Passport number ends in 7731, expires 2031-04-18")
        image("IMG_20261214_1702.png", "Sunset from the pier at Scheveningen", MediaType.PHOTO, photoBitmap())
        note(
            "Book tip from Sanne: Piranesi by Susanna Clarke. She says read it without looking anything up first, " +
                "the house and the statues only make sense slowly. Also mentioned Jonathan Strange & Mr Norrell " +
                "as the longer follow-up, and that the audiobook narrated by Chiwetel Ejiofor is excellent."
        )
        image("Screenshot_20261215_0911.png", "Boarding pass KL 1234 to Lisbon, gate D7", MediaType.TICKET, screenshotBitmap())
        // Jump the id sequence so the newest slots show 4-digit numbers (MEM·1021 and up).
        app.container.dbHelper.writableDatabase.execSQL(
            "UPDATE sqlite_sequence SET seq = 1020 WHERE name = 'raw_memories'"
        )
        note("Dentist appointment 2026-12-22 at 09:30, Dr. van Dijk, Stationsstraat 12")
        val pdf = File(app.cacheDir, "Huurcontract_Utrecht_2026.pdf")
        pdf.writeText(MINIMAL_PDF)
        repo.captureQuickMemory(
            rawText = "Rental contract for the Utrecht flat, notice period 2 months",
            mediaUri = Uri.parse("content://${TestAttachmentProvider.AUTHORITY}/${pdf.name}"),
            scheduleAsyncEnrichment = false
        )?.let { repo.enrichMemory(it.raw.id) }
        image("IMG_20261216_1830.png", "Albert Heijn groceries € 23,47", MediaType.RECEIPT, receiptBitmap())
        backdate()
    }

    @Test
    @Config(qualifiers = "+night")
    fun streamVaultAndInspector() {
        seed()
        ActivityScenario.launch(MainActivity::class.java).use {
            shot("01_stream")
            composeRule.onNodeWithText("Albert Heijn", substring = true).performClick()
            shot("05_inspector_receipt")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithText("Sunset", substring = true).performClick()
            shot("06_inspector_photo")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithText("Stationsstraat", substring = true).performClick()
            shot("07_inspector_fact")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithText("Piranesi", substring = true).performClick()
            shot("11_inspector_long_note")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithText("Rental contract", substring = true).performClick()
            shot("08_inspector_pdf")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithText("OCR").performClick()
            composeRule.onNodeWithText("DISPLAY").performClick()
            composeRule.onNodeWithText("panel").performClick()
            shot("09_engine_header_switch")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            shot("10_stream_panel_header")
            composeRule.onNodeWithContentDescription("Vault").performClick()
            shot("02_vault")
            composeRule.onNode(hasSetTextAction()).performTextInput("boarding")
            repeat(4) {
                Thread.sleep(200)
                composeRule.mainClock.advanceTimeBy(400)
            }
            shot("03_vault_search")
            composeRule.onNodeWithText("MIX").performClick()
            repeat(4) {
                Thread.sleep(200)
                composeRule.mainClock.advanceTimeBy(400)
            }
            shot("04_vault_search_fts")
        }
    }

    /** Spread capture dates over the past months so the slots show relative and absolute dates. */
    private fun backdate() {
        val db = app.container.dbHelper.writableDatabase
        val today = KistClock.today()
        val ages = mapOf(1L to 140L, 2L to 64L, 3L to 19L, 4L to 9L, 5L to 3L, 1021L to 1L)
        ages.forEach { (id, days) ->
            val d = today.minusDays(days).toString()
            db.execSQL("UPDATE raw_memories SET captured_date = ?, captured_time = ? WHERE id = ?", arrayOf<Any>(d, "%02d:%02d".format(8 + id % 10, (id * 7) % 60), id))
        }
    }

    private companion object {
        /** Smallest well-formed one-page PDF, enough for the file intake path. */
        const val MINIMAL_PDF = "%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n" +
            "2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj\n" +
            "3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]>>endobj\n" +
            "trailer<</Root 1 0 R>>\n%%EOF\n"
    }

    private fun photoBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sky = Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, 300f, Color.rgb(40, 52, 96), Color.rgb(255, 130, 70), Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, 640f, 300f, sky)
        c.drawCircle(320f, 290f, 60f, Paint().apply { color = Color.rgb(255, 196, 90) })
        val sea = Paint().apply {
            shader = LinearGradient(0f, 300f, 0f, 480f, Color.rgb(36, 54, 86), Color.rgb(10, 16, 28), Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 300f, 640f, 480f, sea)
        val pier = Paint().apply { color = Color.rgb(12, 12, 14) }
        c.drawRect(0f, 340f, 420f, 356f, pier)
        for (x in 20..400 step 50) c.drawRect(x.toFloat(), 356f, x + 8f, 420f, pier)
        return bmp
    }

    private fun screenshotBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(0, 161, 222))
        val white = Paint().apply { color = Color.WHITE; isAntiAlias = true }
        c.drawRoundRect(24f, 120f, 336f, 560f, 18f, 18f, white)
        val ink = Paint().apply { color = Color.rgb(20, 20, 30); textSize = 30f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true }
        c.drawText("AMS → LIS", 48f, 180f, ink)
        ink.textSize = 20f
        c.drawText("KL 1234 · GATE D7", 48f, 220f, ink)
        val bars = Paint().apply { color = Color.BLACK }
        for (i in 0 until 40) c.drawRect(60f + i * 6, 420f, 63f + i * 6 + (i % 3), 520f, bars)
        return bmp
    }

    private fun receiptBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(360, 560, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(60, 60, 64))
        c.drawRect(40f, 20f, 320f, 540f, Paint().apply { color = Color.rgb(246, 244, 238) })
        val ink = Paint().apply { color = Color.rgb(30, 30, 30); textSize = 18f; typeface = Typeface.MONOSPACE; isAntiAlias = true }
        listOf("ALBERT HEIJN", "", "MELK          1,29", "BROOD         2,49", "KAAS          6,95", "APPELS        3,19",
            "KOFFIE        9,55", "", "TOTAAL       23,47", "PIN       2026-12-16")
            .forEachIndexed { i, line -> c.drawText(line, 60f, 70f + i * 30f, ink) }
        return bmp
    }
}
