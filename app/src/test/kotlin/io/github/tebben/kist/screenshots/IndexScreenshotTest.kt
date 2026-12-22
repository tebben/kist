package io.github.tebben.kist.screenshots

import android.animation.ValueAnimator
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Before
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import io.github.tebben.kist.lock.AppLockState
import io.github.tebben.kist.lock.LockTimeout
import io.github.tebben.kist.ui.index.IndexLockScreen
import org.robolectric.Shadows.shadowOf
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.data.BackupFolderUnreachable
import io.github.tebben.kist.core.data.FolderBackupManager
import io.github.tebben.kist.core.data.FolderBackupStatus
import io.github.tebben.kist.core.data.FolderVersion
import io.github.tebben.kist.core.engine.backup.BackupManifest
import io.github.tebben.kist.core.model.DefaultSpaces
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.core.model.SpaceColorPalette
import io.github.tebben.kist.core.model.VaultFilter
import io.github.tebben.kist.ui.engine.BackupUiState
import io.github.tebben.kist.ui.index.AutomaticBackup
import io.github.tebben.kist.ui.index.BackupMessageContent
import io.github.tebben.kist.ui.index.PageHeader
import io.github.tebben.kist.ui.index.PickVersionContent
import io.github.tebben.kist.ui.index.SetBody
import io.github.tebben.kist.ui.index.BackupWorkingContent
import io.github.tebben.kist.ui.index.BarPage
import io.github.tebben.kist.ui.index.ConfirmRestoreContent
import io.github.tebben.kist.ui.index.ExportPassphraseContent
import io.github.tebben.kist.ui.index.FindBarState
import io.github.tebben.kist.ui.index.FindHome
import io.github.tebben.kist.ui.index.IndexBar
import io.github.tebben.kist.ui.index.IndexCounts
import io.github.tebben.kist.ui.index.IndexDark
import io.github.tebben.kist.ui.index.IndexLight
import io.github.tebben.kist.ui.index.IxRule
import io.github.tebben.kist.ui.index.KnownPlaceDraft
import io.github.tebben.kist.ui.index.KnownPlaceEditorContent
import io.github.tebben.kist.ui.index.LocalIndexColors
import io.github.tebben.kist.ui.index.RestorePassphraseContent
import io.github.tebben.kist.ui.map.MapBase
import io.github.tebben.kist.ui.theme.KistTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Index interface: the list, Find, an answer, a memory page, browsing a type, the Calendar, Settings, the known-place editor and the backup sheets. PNGs land in `index/<theme>/`. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_7_PRO, application = ScreenshotKistApplication::class)
open class IndexScreenshotTest {

    protected open val theme: String = "light"

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
    }

    private fun seedMemories() = runBlocking {
        val repo = app.container.repository
        SAMPLE_NOTES.forEach { text ->
            val record = repo.captureQuickMemory(rawText = text, scheduleAsyncEnrichment = false)
            if (record != null) repo.enrichMemory(record.raw.id)
        }
    }

    private fun shot(name: String) {
        composeRule.mainClock.advanceTimeBy(1_500)
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/index/$theme/$name.png")
    }

    private fun settle() = repeat(10) {
        Thread.sleep(300)
        composeRule.mainClock.advanceTimeBy(500)
    }

    @Test
    fun listAndFind() {
        seedMemories()
        ActivityScenario.launch(MainActivity::class.java).use {
            shot("01_list")
            composeRule.onNodeWithContentDescription("Map tab").performTouchInput { down(center) }
            shot("01a_held_page")
            composeRule.onNodeWithContentDescription("Map tab").performTouchInput { cancel() }
            composeRule.onNode(hasSetTextAction()).performTextInput("Call the plumber about the kitchen tap")
            shot("01b_writing")
            composeRule.onAllNodesWithText("Save").onLast().performClick()
            settle()
            shot("01c_location_prompt")
            composeRule.onNodeWithText("Not now").performClick()
            shot("01d_saved")
            composeRule.onNodeWithContentDescription("Find tab").performClick()
            shot("02_find")
            composeRule.onNode(hasSetTextAction()).performTextInput("bike")
            settle()
            shot("03_results")
            composeRule.onNode(hasSetTextAction()).performTextInput(" lights: what did I pay?")
            composeRule.onNode(hasSetTextAction()).performImeAction()
            settle()
            shot("04_answer")
        }
    }

    @Test
    fun memoryAndBrowsePages() {
        seedMemories()
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithText("bike lights at Halfords", substring = true).performClick()
            settle()
            shot("05_memory")
            composeRule.onNodeWithContentDescription("Edit").performClick()
            settle()
            shot("05b_edit")
            Espresso.pressBack()
            settle()
            Espresso.pressBack()
            settle()
            composeRule.onAllNodesWithText("Dentist appointment", substring = true).onLast().performClick()
            settle()
            shot("05c_event")
            Espresso.pressBack()
            settle()
            composeRule.onNodeWithContentDescription("Find tab").performClick()
            settle()
            composeRule.onNodeWithContentDescription("Calendar tab").performClick()
            settle()
            shot("07_calendar")
            composeRule.onNodeWithContentDescription("Map tab").performClick()
            settle()
            shot("07b_map")
            Espresso.pressBack()
            settle()
            composeRule.onNodeWithText("Notes").performClick()
            settle()
            shot("06_browse")
            // Back clears the narrowing; Settings is the last line of the Find page.
            Espresso.pressBack()
            settle()
            composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Settings"))
            composeRule.onNodeWithText("Settings").performClick()
            settle()
            shot("08_settings")
        }
    }

    @Test
    fun lockScreen() {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity {
                it.setContent {
                    IndexLockScreen(
                        state = AppLockState(enabled = true, timeout = LockTimeout.ONE_MINUTE, deviceSecure = true, locked = true, authenticating = false, message = null),
                        darkTheme = theme == "dark",
                        onUnlock = {},
                        onLeave = {}
                    )
                }
            }
            shot("09_lock")
        }
    }

    /** Renders [content] on its own, in the Index colours of this test's theme. */
    private fun renderIndex(name: String, content: @Composable () -> Unit) {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity {
                it.setContent {
                    val dark = theme == "dark"
                    KistTheme(darkTheme = dark) {
                        CompositionLocalProvider(LocalIndexColors provides if (dark) IndexDark else IndexLight) { content() }
                    }
                }
            }
            shot(name)
        }
    }

    /** A sheet body as the app shows it: at the bottom of the page, under the sheet's heavy rule. */
    private fun renderSheet(name: String, content: @Composable () -> Unit) = renderIndex(name) {
        val c = LocalIndexColors.current
        Box(Modifier.fillMaxSize().background(c.bg.copy(alpha = 0.4f)), contentAlignment = Alignment.BottomCenter) {
            Column(Modifier.fillMaxWidth().background(c.bg)) {
                IxRule(thick = c.ruleThick + 1.dp)
                Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 18.dp)) { content() }
            }
        }
    }

    @Test
    fun knownPlaceEditor() = renderIndex("10_place_editor") {
        KnownPlaceEditorContent(
            draft = KnownPlaceDraft(id = 2L, name = "Work", latitude = 52.1583, longitude = 4.4931, radiusMeters = 150),
            otherPlaces = listOf(KnownPlace(1L, "Home", 52.0799, 4.3113, 100)),
            locatedPoints = listOf(52.1584 to 4.4933, 52.1580 to 4.4925, 52.0799 to 4.3113),
            base = MapBase(useTiles = false, online = false),
            onSave = { _, _, _, _ -> },
            onDelete = {},
            onDismiss = {},
            onRequestMyLocation = {}
        )
    }

    @Test
    fun backupPassphrase() = renderSheet("11_backup_passphrase") {
        ExportPassphraseContent(onConfirm = {}, onDismiss = {})
    }

    @Test
    fun restorePassphrase() = renderSheet("11b_restore_passphrase") {
        RestorePassphraseContent(error = "That passphrase does not open this backup.", onConfirm = {}, onDismiss = {})
    }

    @Test
    fun restoreConfirmation() = renderSheet("12_restore_confirm") {
        ConfirmRestoreContent(
            manifest = BackupManifest(
                createdAtIso = "2026-12-14T21:40:00",
                sourceAppId = "io.github.tebben.kist",
                sourceAppVersion = "0.1.0",
                databaseVersion = 1,
                memoryCount = 1284,
                mediaCount = 412,
                mediaBytes = 734_003_200L
            ),
            currentMemoryCount = 50,
            missingMediaCount = 3,
            currentAppId = "io.github.tebben.kist",
            onConfirm = {},
            onDismiss = {}
        )
    }

    @Test
    fun backupProgress() = renderSheet("13_backup_progress") {
        BackupWorkingContent(BackupUiState.Working(title = "Making the backup", step = "Photos and files · 262 of 412", fraction = 0.64f))
    }

    @Test
    fun backupDone() = renderSheet("14_backup_done") {
        BackupMessageContent("Backup saved", "1 284 memories and 412 files are in kist-backup-2026-12-16.kistbackup.", isError = false, onDismiss = {})
    }

    @Test
    fun automaticBackupOff() = renderIndex("17_auto_backup_off") { AutomaticBackupPage(status = null) }

    @Test
    fun automaticBackupOn() = renderIndex("17b_auto_backup_on") { AutomaticBackupPage(automaticBackup) }

    @Test
    fun automaticBackupFailed() = renderIndex("17c_auto_backup_failed") {
        AutomaticBackupPage(automaticBackup.copy(problem = FolderBackupManager.problemText(BackupFolderUnreachable())))
    }

    private val automaticBackup = FolderBackupStatus(
        folderUri = "content://folder",
        folderName = "Documents/Kist",
        lastVersionIso = "2026-12-15T03:15:00",
        lastCheckedIso = "2026-12-16T03:15:00",
        memoryCount = 1284,
        fileCount = 412
    )

    @Composable
    private fun AutomaticBackupPage(status: FolderBackupStatus?) {
        Column(Modifier.fillMaxSize().background(LocalIndexColors.current.bg)) {
            PageHeader("", "Backup and export", {})
            IxRule()
            SetBody(Modifier.padding(top = 14.dp)) { AutomaticBackup(status, busy = false, {}, {}, {}, {}) }
        }
    }

    @Test
    fun pickBackupVersion() = renderSheet("18_pick_version") {
        val days = listOf("2026-12-16T03:15:00", "2026-12-15T03:15:00", "2026-12-14T04:02:00", "2026-12-06T03:15:00")
        PickVersionContent(
            versions = days.mapIndexed { index, at ->
                FolderVersion(at, BackupManifest(1, at, "io.github.tebben.kist", "0.1.0", 17, 1284 - index * 6, 412 - index * 2, 734_003_200L - index * 4_000_000L))
            },
            onPick = {},
            onDismiss = {}
        )
    }

    /** Find with a used vault: eight Spaces and every type stand on the page with the bar, without scrolling. */
    @Test
    fun findWithManySpaces() = renderIndex("02b_find_spaces") {
        val c = LocalIndexColors.current
        val names = listOf("Work", "House", "Family", "Travel", "Garden", "Health", "Weekend projects and repairs")
        val spaces = listOf(DefaultSpaces.Inbox) + names.mapIndexed { index, name ->
            Space(id = index + 2L, code = name.uppercase(), name = name, colorHex = SpaceColorPalette.options[index])
        }
        val counts = IndexCounts(
            bySpace = spaces.associate { it.id to (1_284 / (it.id * it.id)).toInt() },
            byType = VaultFilter.entries.associateWith { 640 / (it.ordinal + 1) },
            upcoming = 0,
            located = 0
        )
        Column(Modifier.fillMaxSize().background(c.bg)) {
            FindHome(
                memoryCount = 1_284,
                recent = listOf(),
                onAsk = {},
                onSearch = {},
                onClearRecent = {},
                onBrowse = {},
                spaces = spaces,
                counts = counts,
                onSettings = {},
                onBrowseSpace = {},
                onNewSpace = {},
                onEditSpace = {},
                modifier = Modifier.weight(1f)
            )
            Bar(Modifier.fillMaxWidth(), page = BarPage.FIND)
        }
    }

    /** The bar's states under each other, on a phone of ordinary width: 411 dp, and once on a narrow one. */
    @Test
    fun barStates() = renderIndex("15_bar") {
        val c = LocalIndexColors.current
        Column(Modifier.fillMaxSize().background(c.bg), verticalArrangement = Arrangement.spacedBy(28.dp)) {
            val ordinary = Modifier.width(411.dp)
            Bar(ordinary)
            Bar(ordinary, status = "Reading 12 items")
            Bar(ordinary, draft = "Call the plumber about the kitchen tap, and ask what a new one costs")
            Bar(ordinary, page = BarPage.FIND)
            Bar(ordinary, page = BarPage.FIND, query = "bike", hits = 12)
            Bar(ordinary, page = BarPage.FIND, newQuestion = true)
            Bar(ordinary, page = BarPage.CALENDAR)
            Bar(Modifier.width(340.dp), page = BarPage.FIND, query = "bike", hits = 1)
        }
    }

    @Composable
    private fun Bar(
        modifier: Modifier,
        page: BarPage = BarPage.SAVE,
        status: String? = null,
        draft: String = "",
        query: String = "",
        hits: Int? = null,
        newQuestion: Boolean = false
    ) = IndexBar(
        page = page,
        onSelectPage = {},
        status = status,
        draftText = draft,
        onDraftTextChange = {},
        draftMedia = emptyList<android.net.Uri>(),
        onRemoveMedia = {},
        onCamera = {},
        onPhotos = {},
        onFile = {},
        onSave = {},
        find = FindBarState(query, {}, if (newQuestion) "Ask a follow-up…" else "Search or ask…", {}, {}, busy = false, onStop = {}, hits = hits),
        focusRequester = remember { FocusRequester() },
        onFocusChange = {},
        modifier = modifier,
        onNewQuestion = if (newQuestion) ({}) else null
    )

    @Test
    fun emptyList() {
        ActivityScenario.launch(MainActivity::class.java).use {
            shot("00_empty")
        }
    }

    private companion object {
        val SAMPLE_NOTES = listOf(
            "Wifi password at the cabin in Ommen: forest-otter-42",
            "Dentist appointment 2026-12-22 at 09:30, Dr. Kuipers, Parkweg 8",
            "Paid € 34,50 for the new bike lights at Halfords",
            "Book tip from Lotte: Piranesi by Susanna Clarke",
            "Passport number ends in 7731, expires 2031-04-18",
            "Weekend packing\n- Rain shell\n- Charger and cable\n- Passport",
            "Walked the dunes near Wassenaar with Daan this morning and we saw a fox crossing the path just before the beach entrance"
        )
    }
}

/** Same screens with the system in dark mode. */
@Config(qualifiers = "+night")
class DarkIndexScreenshotTest : IndexScreenshotTest() {
    override val theme: String = "dark"
}
