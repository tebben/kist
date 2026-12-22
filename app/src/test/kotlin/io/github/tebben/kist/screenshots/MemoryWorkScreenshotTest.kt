package io.github.tebben.kist.screenshots

import android.animation.ValueAnimator
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.engine.AskProgress
import io.github.tebben.kist.core.model.EnrichmentStage
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.ui.ask.AskStep
import io.github.tebben.kist.ui.ask.PendingAsk
import io.github.tebben.kist.ui.index.AnswerThread
import io.github.tebben.kist.ui.index.DayHeading
import io.github.tebben.kist.ui.index.BarPage
import io.github.tebben.kist.ui.index.EntryRow
import io.github.tebben.kist.ui.index.IndexDark
import io.github.tebben.kist.ui.index.IndexLight
import io.github.tebben.kist.ui.index.LocalIndexColors
import io.github.tebben.kist.ui.index.LocalMemoryWork
import io.github.tebben.kist.ui.index.MemoryEdits
import io.github.tebben.kist.ui.index.MemoryPage
import io.github.tebben.kist.ui.theme.KistTheme
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Memories Kist is still working on: rows being read or summarised, and the memory page while that runs. PNGs land in `index/<theme>/`. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_7_PRO, application = ScreenshotKistApplication::class)
open class MemoryWorkScreenshotTest {

    protected open val theme: String = "light"

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
        Robolectric.setupContentProvider(TestAttachmentProvider::class.java, TestAttachmentProvider.AUTHORITY)
    }

    private class Seeded(val readingPhoto: MemoryRecord, val summarisingNote: MemoryRecord, val rows: List<MemoryRecord>)

    private fun seed(): Seeded = runBlocking {
        val repo = app.container.repository
        val done = listOf("Wifi password at the cabin in Ommen: forest-otter-42", "Book tip from Lotte: Piranesi by Susanna Clarke")
            .map { text -> repo.captureQuickMemory(rawText = text, scheduleAsyncEnrichment = false)!!.also { repo.enrichMemory(it.raw.id) } }
        val summarising = repo.captureQuickMemory(rawText = "Ideas for Marieke's birthday: pottery class, the new Kinfolk book", scheduleAsyncEnrichment = false)!!
        repo.enrichMemory(summarising.raw.id)
        val photo = File(app.cacheDir, "IMG_WORK.png").also(::writeGradientPng)
        val reading = repo.captureQuickMemory(rawText = "", mediaUri = Uri.parse("content://${TestAttachmentProvider.AUTHORITY}/${photo.name}"), scheduleAsyncEnrichment = false)!!
        val captioned = File(app.cacheDir, "IMG_WORK_2.png").also(::writeGradientPng)
        val withNote = repo.captureQuickMemory(rawText = "Parking spot P3, row F", mediaUri = Uri.parse("content://${TestAttachmentProvider.AUTHORITY}/${captioned.name}"), scheduleAsyncEnrichment = false)!!
        val ids = listOf(reading.raw.id, withNote.raw.id, summarising.raw.id) + done.map { it.raw.id }
        val records = repo.getRecordsByIds(ids).associateBy { it.raw.id }
        Seeded(records.getValue(reading.raw.id), records.getValue(summarising.raw.id), ids.map(records::getValue))
    }

    private fun writeGradientPng(file: File) {
        val bmp = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 640f, 480f, 0xFF3D6B8C.toInt(), 0xFFD9A25F.toInt(), Shader.TileMode.CLAMP) })
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
    }

    private fun render(name: String, work: Map<Long, EnrichmentStage>, content: @Composable () -> Unit) {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity {
                it.setContent {
                    val dark = theme == "dark"
                    KistTheme(darkTheme = dark) {
                        CompositionLocalProvider(LocalIndexColors provides if (dark) IndexDark else IndexLight, LocalMemoryWork provides work) {
                            Column(Modifier.fillMaxSize().background(LocalIndexColors.current.bg)) { content() }
                        }
                    }
                }
            }
            // The working rule is a running animation; stop at a frame where its orange length is in view.
            // The working word steps on the frame clock; the still catches it with one letter set in reverse.
            composeRule.mainClock.autoAdvance = false
            composeRule.mainClock.advanceTimeBy(1_500)
            composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/index/$theme/$name.png")
            composeRule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun workingRows() {
        val seeded = seed()
        // The photo with a note is being read, the note is being summarised; the photo without one waits its turn.
        render("15_working_rows", mapOf(seeded.rows[1].raw.id to EnrichmentStage.INDEX, seeded.summarisingNote.raw.id to EnrichmentStage.AI)) {
            DayHeading("Today", "Mon 21 Dec")
            seeded.rows.forEachIndexed { index, record ->
                EntryRow(record, app.container.mediaFileFor(record.raw.mediaRelPath), onClick = {}, divider = index > 0)
            }
        }
    }

    @Test
    fun workingMemoryPages() {
        val seeded = seed()
        render("16_memory_reading", emptyMap()) { page(seeded.readingPhoto) }
        render("16b_memory_summarising", mapOf(seeded.summarisingNote.raw.id to EnrichmentStage.AI)) { page(seeded.summarisingNote) }
    }

    /** A question being answered: whole seconds for the running step, tenths for the finished one. */
    @Test
    fun questionBeingAnswered() {
        // With animations on, so the orange rule brings up its own surface.
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 1f)
        val now = KistClock.millis()
        val pending = PendingAsk(
            "When is the dentist?",
            listOf(
                AskStep(AskProgress.Retrieving, now - 4_800, now - 4_400),
                AskStep(AskProgress.Generating("gemma-4-e2b-litertlm"), now - 4_400)
            )
        )
        render("18_ask_thinking", emptyMap()) { AnswerThread(emptyList(), pending, onOpenSource = {}, onSave = {}) }
        render("18b_ask_writing", emptyMap()) {
            AnswerThread(emptyList(), pending.copy(partialAnswer = "The dentist is on Tuesday at"), onOpenSource = {}, onSave = {})
        }
    }

    /** Line breaks and empty lines typed in the composer show on the memory page as they were typed. */
    @Test
    fun memoryPageKeepsLineBreaks() {
        val text = "Weekend in Ommen\n\nTrain at 10:14\nBring the board games\n\nGroceries\n- coffee\n- bread\n\n\nCall Lotte about the key"
        val saved = runBlocking { app.container.repository.captureQuickMemory(rawText = text, scheduleAsyncEnrichment = false)!! }
        assertEquals(text, saved.raw.text)
        render("17_memory_line_breaks", emptyMap()) { page(saved) }
    }

    @Composable
    private fun page(record: MemoryRecord) = MemoryPage(
        record = record,
        spaces = emptyList(),
        resolveMediaFile = app.container::mediaFileFor,
        remind = null,
        onBack = {},
        page = BarPage.SAVE,
        onSelectPage = {},
        onOpenMedia = {},
        edits = MemoryEdits({}, emptyList()),
        onSetRemind = {},
        onAddToCalendar = {},
        onShowOnMap = {},
        onReindex = {},
        onDelete = {},
        onSplit = {},
        reindexing = false,
        mapBase = null,
        knownPlaces = emptyList()
    )
}

/** Same screens with the system in dark mode. */
@Config(qualifiers = "+night")
class DarkMemoryWorkScreenshotTest : MemoryWorkScreenshotTest() {
    override val theme: String = "dark"
}
