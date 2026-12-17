package io.github.tebben.kist.screenshots

import android.net.Uri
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
import io.github.tebben.kist.core.engine.EventDateExtractor
import io.github.tebben.kist.core.model.MediaType
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * E-ticket PDF, dark mode: the Stream slot shows the event date under the save stamp, and the Inspector's
 * details fold lists the dates read off the ticket and opens the whole text layer on tap (it used to stop at 8 lines without saying so). Robolectric has no PDF text layer,
 * so the seeded memory gets the ticket's text written into its derived row.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_8_PRO, application = ScreenshotKistApplication::class)
class TicketScreenshotTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    private fun seed() = runBlocking {
        Robolectric.setupContentProvider(TestAttachmentProvider::class.java, TestAttachmentProvider.AUTHORITY)
        val repo = app.container.repository
        val pdf = File(app.cacheDir, "duinpop-live-order.pdf").apply { writeText(MINIMAL_PDF) }
        val note = "Duinpop live concert bij de Zuiderpark in Rijswijk met onder anderen Völker en Chef Special"
        val record = repo.captureQuickMemory(
            rawText = note,
            mediaUri = Uri.parse("content://${TestAttachmentProvider.AUTHORITY}/${pdf.name}"),
            scheduleAsyncEnrichment = false
        )!!
        repo.enrichMemory(record.raw.id)
        repo.setUserMediaType(record.raw.id, MediaType.TICKET)
        val dates = EventDateExtractor.extract("$note\n$TICKET_TEXT").map { it.token }
        app.container.dbHelper.writableDatabase.execSQL(
            "UPDATE derived_enrichments SET ocr_text = ?, event_dates = ? WHERE memory_id = ?",
            arrayOf<Any>(TICKET_TEXT, JSONArray(dates).toString(), record.raw.id)
        )
    }

    private fun shot(name: String) {
        composeRule.mainClock.advanceTimeBy(1_500)
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/ticket/$name.png")
    }

    @Test
    @Config(qualifiers = "+night")
    fun ticketDetails() {
        seed()
        ActivityScenario.launch(MainActivity::class.java).use {
            shot("dark_00_stream_ticket_event")
            composeRule.onNodeWithText("Duinpop live concert", substring = true).performClick()
            composeRule.onNodeWithText("DETAILS · SOURCE & INDEX").performScrollTo().performClick()
            composeRule.onNodeWithText("LINES", substring = true).performScrollTo()
            shot("dark_01_inspector_ticket_details")
            composeRule.onNodeWithText("LINES", substring = true).performClick()
            composeRule.onNodeWithText("Parkweg 12", substring = true).performScrollTo()
            shot("dark_02_inspector_ticket_full_text")
        }
    }

    private companion object {
        const val MINIMAL_PDF = "%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n" +
            "2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj\n" +
            "3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]>>endobj\n" +
            "trailer<</Root 1 0 R>>\n%%EOF\n"

        /** Text layer of a real e-ticket, with the buyer, order id and ticket codes replaced. */
        val TICKET_TEXT = """
            Duinpop live
            ORDERINFORMATIE:
            Prijs: € 49,95
            Order ID: 10000001
            Klantnaam: Eva Jansen
            Organisator: Zuiderpark Groep BV
            Datum:
            Vr 18 sep 2026
            vr
            Tijd:
            Aanvang: 16:30
            Zuiderpark
            Parkweg 12 - 2541 AB Den Haag
            Ticketsoort:
            Entree vrijdag 18-09-2026 |
            Regular
            00000000000000000001
            Voor meer informatie en algemene voorwaarden ga naar www.tickethuis.nl
        """.trimIndent()
    }
}
