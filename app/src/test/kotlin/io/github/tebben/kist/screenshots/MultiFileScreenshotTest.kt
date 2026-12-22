package io.github.tebben.kist.screenshots

import android.animation.ValueAnimator
import android.content.ComponentName
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.ui.components.ThumbnailCache
import io.github.tebben.kist.ui.index.BarPage
import io.github.tebben.kist.ui.index.FindBarState
import io.github.tebben.kist.ui.index.IndexBar
import io.github.tebben.kist.ui.index.IndexDark
import io.github.tebben.kist.ui.index.IndexLight
import io.github.tebben.kist.ui.index.LocalIndexColors
import io.github.tebben.kist.ui.theme.KistTheme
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

/** A memory with several photos and files (ADR 0030): in the list, on its page, in the viewer, in Edit and in the bar. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_7_PRO, application = ScreenshotKistApplication::class)
open class MultiFileScreenshotTest {

    protected open val theme: String = "light"

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
        Robolectric.setupContentProvider(TestAttachmentProvider::class.java, TestAttachmentProvider.AUTHORITY)
    }

    private fun photo(n: Int): Uri = TestPhotos.photo(app, n)

    private fun pdf(name: String): Uri = TestPhotos.pdf(app, name)

    private fun seed(uris: List<Uri>): MemoryRecord = runBlocking {
        val repo = app.container.repository
        listOf("Wifi password at the cabin in Ommen: forest-otter-42", "Book tip from Lotte: Piranesi by Susanna Clarke")
            .forEach { repo.enrichMemory(repo.captureQuickMemory(rawText = it, scheduleAsyncEnrichment = false)!!.raw.id) }
        val record = repo.captureMemory("Weekend in Gent\nCanal houses, the belfry and far too many waffles.", uris, scheduleAsyncEnrichment = false).record!!
        repo.enrichMemory(record.raw.id)
        record.files.filter { it.isImage }.forEach { ThumbnailCache.load(app.container.mediaFileFor(it.relPath)!!) }
        record
    }

    private fun namesOf(id: Long) = runBlocking { app.container.repository.getRecordsByIds(listOf(id)).single().files.map { it.name?.removeSuffix(".png") } }

    private fun settle() = repeat(6) {
        Thread.sleep(200)
        composeRule.mainClock.advanceTimeBy(500)
    }

    private fun shot(name: String, dialog: Boolean = false) {
        settle()
        composeRule.waitForIdle()
        val root = if (dialog) composeRule.onAllNodes(isRoot()).onLast() else composeRule.onRoot()
        root.captureRoboImage("build/outputs/roborazzi/multi/$theme/$name.png")
    }

    private fun opened(uris: List<Uri>, block: (MemoryRecord) -> Unit) {
        val record = seed(uris)
        ActivityScenario.launch(MainActivity::class.java).use {
            settle()
            block(record)
        }
    }

    @Test
    fun splittingFromTheMenu() = opened((1..3).map(::photo)) { record ->
        openPage()
        composeRule.onNodeWithContentDescription("More").performClick()
        settle()
        composeRule.onNodeWithText("Split into separate memories").performClick()
        settle()
        shot("10_split", dialog = true)
        composeRule.onNodeWithText("Split").performClick()
        settle()
        assertEquals(listOf("IMG_1"), namesOf(record.raw.id))
        // The page stays on the first photo, which kept the words.
        composeRule.onAllNodesWithText("Weekend in Gent").onLast().assertExists()
        composeRule.onNodeWithText("3 PHOTOS").assertDoesNotExist()
        composeRule.onNodeWithText("1/3").assertDoesNotExist()
        val all = runBlocking { app.container.repository.listAllMemories() }
        assertEquals(listOf("IMG_1.png", "IMG_2.png", "IMG_3.png"), all.flatMap { it.files }.mapNotNull { it.name }.sorted())
        assertEquals(5, all.size)
    }

    /** As the local AI would leave them: a description per photo, searchable. */
    private fun describe(record: MemoryRecord, captions: List<String>) {
        val db = app.container.dbHelper.writableDatabase
        captions.forEachIndexed { at, caption ->
            db.execSQL("UPDATE memory_file_readings SET caption = ? WHERE file_id = ?", arrayOf<Any>(caption, record.files[at].id))
        }
        db.execSQL("UPDATE memory_fts SET summary = ? WHERE docid = ?", arrayOf<Any>(captions.joinToString("\n"), record.raw.id))
    }

    @Test
    fun searchShowsAndOpensThePhotoThatMatched() {
        val record = seed((1..5).map(::photo))
        describe(record, listOf("Canal houses with lit windows at dusk.", "The belfry above stepped gables.", "A waffle with cream and strawberries."))
        ActivityScenario.launch(MainActivity::class.java).use {
            settle()
            composeRule.onNodeWithText("Find").performClick()
            settle()
            composeRule.onNode(hasSetTextAction()).performTextInput("strawberries")
            settle()
            shot("11_found")
            composeRule.onNodeWithText("3/5").assertExists()
            composeRule.onNodeWithText("Kist on photo 3", ignoreCase = true).assertExists().performClick()
            settle()
            shot("12_found_page")
            composeRule.onNodeWithContentDescription("Photo 3 of 5").assertIsSelected()
        }
    }

    @Test
    fun aPlainNoteOffersToAddFiles() = opened((1..2).map(::photo)) {
        composeRule.onNodeWithText("Wifi password", substring = true).performClick()
        settle()
        composeRule.onNodeWithContentDescription("Edit").performClick()
        shot("13_edit_note")
        composeRule.onNodeWithText("Add photos or files to this note.").assertExists()
        composeRule.onAllNodesWithText("Add").onLast().performScrollTo().performClick()
        shot("14_edit_note_add", dialog = true)
        listOf("Take a photo", "Choose photos", "Choose files").forEach { composeRule.onNodeWithText(it).assertExists() }
    }

    private fun openPage() {
        composeRule.onNodeWithText("Weekend in Gent").performClick()
        settle()
    }

    @Test
    fun swipingThePageAndTheViewer() = opened((1..5).map(::photo)) {
        shot("01_list")
        openPage()
        shot("02_page")
        composeRule.onNodeWithText("5 PHOTOS").assertExists()
        composeRule.onNodeWithText("1/5").assertExists()
        composeRule.onNodeWithText("1/5").performTouchInput { down(center); moveBy(Offset(-width * 12f, 0f), 120); up() }
        settle()
        composeRule.onNodeWithText("2/5").assertExists()
        composeRule.onNodeWithContentDescription("Photo 4 of 5").performClick()
        settle()
        composeRule.onNodeWithText("4/5").assertExists().performClick()
        settle()
        // The viewer opens on the photo that was tapped, swipes on, and hands its place back to the page.
        composeRule.onNodeWithContentDescription("· 4 of 5", substring = true).performTouchInput { swipeLeft() }
        settle()
        shot("03_viewer", dialog = true)
        composeRule.onNodeWithContentDescription("· 5 of 5", substring = true, useUnmergedTree = true).assertExists()
        composeRule.onAllNodesWithText("5/5").onLast().assertExists()
        Espresso.pressBack()
        settle()
        composeRule.onNodeWithText("5/5").assertExists()
    }

    @Test
    fun aZoomedPhotoMovesInsteadOfSwiping() = opened((1..3).map(::photo)) {
        openPage()
        composeRule.onNodeWithText("1/3").performClick()
        settle()
        val first = composeRule.onNodeWithContentDescription("· 1 of 3", substring = true)
        first.performTouchInput { down(center); up(); advanceEventTime(80); down(center); up() }
        settle()
        first.performTouchInput { swipeLeft() }
        settle()
        composeRule.onAllNodesWithText("1/3").onLast().assertExists()
        first.performTouchInput { down(center); up(); advanceEventTime(80); down(center); up() }
        settle()
        first.performTouchInput { swipeLeft() }
        settle()
        composeRule.onNodeWithContentDescription("· 2 of 3", substring = true).performTouchInput { swipeRight() }
        settle()
        composeRule.onAllNodesWithText("1/3").onLast().assertExists()
    }

    @Test
    fun manyPhotosWithFiles() = opened((1..12).map(::photo) + pdf("Hotel booking Gent.pdf") + pdf("Train tickets.pdf")) {
        openPage()
        shot("04_page_many")
        composeRule.onNodeWithText("12 PHOTOS · 2 FILES").assertExists()
    }

    @Test
    fun removingAndReorderingInEdit() = opened((1..5).map(::photo)) { record ->
        openPage()
        composeRule.onNodeWithContentDescription("Edit").performClick()
        settle()
        composeRule.onNodeWithContentDescription("Photo 1 of 5").performScrollTo()
        shot("05_edit")
        composeRule.onNodeWithContentDescription("Photo 1 of 5").performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            moveBy(Offset(width * 0.5f, 0f), 100)
            moveBy(Offset(width * 0.55f, 0f), 100)
        }
        composeRule.mainClock.advanceTimeBy(100)
        shot("06_edit_dragging")
        composeRule.onNodeWithContentDescription("Photo 2 of 5").performTouchInput { up() }
        settle()
        composeRule.onNodeWithContentDescription("Remove photo 3").performClick()
        settle()
        composeRule.onAllNodesWithText("Save").onLast().performClick()
        settle()
        shot("07_remove", dialog = true)
        assertEquals(5, namesOf(record.raw.id).size)
        composeRule.onNodeWithText("Remove").performClick()
        settle()
        assertEquals(listOf("IMG_2", "IMG_1", "IMG_4", "IMG_5"), namesOf(record.raw.id))
        composeRule.onNodeWithText("4 PHOTOS").assertExists()
        shot("08_page_after")
    }

    @Test
    fun draftInTheBar() {
        val uris = (1..5).map(::photo)
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity {
                it.setContent {
                    val dark = theme == "dark"
                    KistTheme(darkTheme = dark) {
                        CompositionLocalProvider(LocalIndexColors provides if (dark) IndexDark else IndexLight) {
                            var draft by remember { mutableStateOf(uris) }
                            Column(Modifier.fillMaxSize().background(LocalIndexColors.current.bg), verticalArrangement = Arrangement.spacedBy(28.dp)) {
                                Bar(draft) { gone -> draft = draft - gone }
                                Bar(uris.take(1)) {}
                            }
                        }
                    }
                }
            }
            shot("09_draft")
            composeRule.onNodeWithText("5 PHOTOS · ONE MEMORY").assertExists()
            composeRule.onNodeWithContentDescription("Remove 2 of 5").performClick()
            settle()
            composeRule.onNodeWithText("4 PHOTOS · ONE MEMORY").assertExists()
        }
    }

    @Composable
    private fun Bar(uris: List<Uri>, onRemove: (Uri) -> Unit) = IndexBar(
        page = BarPage.SAVE,
        onSelectPage = {},
        status = null,
        draftText = "",
        onDraftTextChange = {},
        draftMedia = uris,
        onRemoveMedia = onRemove,
        onCamera = {},
        onPhotos = {},
        onFile = {},
        onSave = {},
        find = FindBarState("", {}, "", {}, {}, busy = false, onStop = {}),
        focusRequester = remember { FocusRequester() },
        onFocusChange = {}
    )
}

/** Same screens with the system in dark mode. */
@Config(qualifiers = "+night")
class DarkMultiFileScreenshotTest : MultiFileScreenshotTest() {
    override val theme: String = "dark"
}
