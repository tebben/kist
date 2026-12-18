package io.github.tebben.kist.ui

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.engine.AskProgress
import io.github.tebben.kist.core.model.AskResult
import io.github.tebben.kist.core.model.DefaultSpaces
import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.screenshots.PIXEL_8_PRO
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import io.github.tebben.kist.ui.ask.AnsweredAsk
import io.github.tebben.kist.ui.ask.AskScreen
import io.github.tebben.kist.ui.ask.AskStep
import io.github.tebben.kist.ui.stream.StreamScreen
import io.github.tebben.kist.ui.theme.KistTheme
import io.github.tebben.kist.ui.vault.VaultScreen
import io.github.tebben.kist.widget.QuickCaptureMode
import io.github.tebben.kist.widget.QuickCaptureRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_8_PRO, application = ScreenshotKistApplication::class)
class KeyboardDismissTest {

    // ui-test-manifest is debug-only, so register the host activity for release unit-test runs too.
    @get:Rule(order = 0)
    val hostActivity = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Application>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    private class SpySoftwareKeyboardController : SoftwareKeyboardController {
        var showCount: Int = 0
        var hideCount: Int = 0

        override fun show() {
            showCount++
        }

        override fun hide() {
            hideCount++
        }
    }

    private fun verticalLazyList(): SemanticsMatcher =
        SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)

    private fun sampleMemories(count: Int): List<MemoryRecord> = (1..count).map { idx ->
        val id = idx.toLong()
        MemoryRecord(
            raw = RawMemory(
                id = id,
                code = "MEM·%03d".format(id),
                kind = MemoryKind.FACT,
                rawText = "Sample memory number $idx with enough text to wrap across lines in the feed",
                mediaRelPath = null,
                capturedAtIso = "2026-12-16T10:%02d:00".format(idx % 60),
                capturedDate = "2026-12-16",
                capturedTime = "10:%02d".format(idx % 60),
                exifLocation = null
            ),
            derived = DerivedEnrichment(
                memoryId = id,
                spaceId = DefaultSpaces.Inbox.id,
                ocrText = null,
                summary = null,
                structuredFacts = null,
                tags = emptyList(),
                pipelineVersion = 3,
                modelId = "test",
                status = EnrichmentStatus.INDEXED
            ),
            space = DefaultSpaces.Inbox
        )
    }

    private fun sampleAnswers(count: Int): List<AnsweredAsk> = (1..count).map { idx ->
        val t = 1_700_000_000_000L + idx * 60_000L
        AnsweredAsk(
            result = AskResult(
                question = "Question number $idx about the local archive?",
                answer = "Answer number $idx referencing local memory content with several lines of grounded context.",
                citations = emptyList(),
                usedDateMath = false,
                usedModelId = "extractive-local-stub"
            ),
            steps = listOf(
                AskStep(AskProgress.Retrieving, t, t + 200),
                AskStep(AskProgress.Generating("extractive-local-stub"), t + 200, t + 400)
            )
        )
    }

    // -----------------------------------------------------------------------------------------
    // Stream
    // -----------------------------------------------------------------------------------------

    @Test
    fun stream_saveButtonClick_submitsAndDismissesKeyboard() {
        val keyboard = SpySoftwareKeyboardController()
        var submittedText: String? = null
        composeRule.setContent {
            var draft by remember { mutableStateOf("") }
            KistTheme {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    StreamScreen(
                        memories = emptyList(),
                        draftText = draft,
                        draftMediaUri = null,
                        enginePillLabel = "FALLBACK",
                        isEngineDownloading = false,
                        hasActiveEngine = false,
                        onDraftTextChange = { draft = it },
                        onDraftMediaChange = {},
                        onSubmitCapture = {
                            submittedText = draft
                            draft = ""
                        },
                        onSelectMemory = {},
                        onOpenMedia = {},
                        onOpenEngine = {},
                        resolveMediaFile = { null }
                    )
                }
            }
        }

        composeRule.onNode(hasSetTextAction()).performTextInput("Cabin wifi is otter-42")
        composeRule.onNode(hasSetTextAction()).assertIsFocused()

        composeRule.onNodeWithContentDescription("Save memory").performClick()
        composeRule.waitForIdle()

        assertEquals("Cabin wifi is otter-42", submittedText)
        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()
        assertEquals(1, keyboard.hideCount)
    }

    @Test
    fun stream_imeSend_submitsAndDismissesKeyboard() {
        val keyboard = SpySoftwareKeyboardController()
        var submittedText: String? = null
        composeRule.setContent {
            var draft by remember { mutableStateOf("") }
            KistTheme {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    StreamScreen(
                        memories = emptyList(),
                        draftText = draft,
                        draftMediaUri = null,
                        enginePillLabel = "FALLBACK",
                        isEngineDownloading = false,
                        hasActiveEngine = false,
                        onDraftTextChange = { draft = it },
                        onDraftMediaChange = {},
                        onSubmitCapture = {
                            submittedText = draft
                            draft = ""
                        },
                        onSelectMemory = {},
                        onOpenMedia = {},
                        onOpenEngine = {},
                        resolveMediaFile = { null }
                    )
                }
            }
        }

        composeRule.onNode(hasSetTextAction()).performTextInput("Dentist Tuesday at 09:30")
        composeRule.onNode(hasSetTextAction()).assertIsFocused()
        composeRule.onNode(hasSetTextAction()).performImeAction()
        composeRule.waitForIdle()

        assertEquals("Dentist Tuesday at 09:30", submittedText)
        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()
        assertEquals(1, keyboard.hideCount)
    }

    @Test
    fun stream_imeSendWhenEmpty_keepsFocusAndDoesNotSubmit() {
        val keyboard = SpySoftwareKeyboardController()
        var submitCount = 0
        composeRule.setContent {
            var draft by remember { mutableStateOf("") }
            KistTheme {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    StreamScreen(
                        memories = emptyList(),
                        draftText = draft,
                        draftMediaUri = null,
                        enginePillLabel = "FALLBACK",
                        isEngineDownloading = false,
                        hasActiveEngine = false,
                        onDraftTextChange = { draft = it },
                        onDraftMediaChange = {},
                        onSubmitCapture = { submitCount++ },
                        onSelectMemory = {},
                        onOpenMedia = {},
                        onOpenEngine = {},
                        resolveMediaFile = { null }
                    )
                }
            }
        }

        composeRule.onNode(hasSetTextAction()).performClick()
        composeRule.onNode(hasSetTextAction()).assertIsFocused()
        composeRule.onNode(hasSetTextAction()).performImeAction()
        composeRule.waitForIdle()

        assertEquals(0, submitCount)
        composeRule.onNode(hasSetTextAction()).assertIsFocused()
        assertEquals(0, keyboard.hideCount)
    }

    @Test
    fun stream_verticalUserScroll_dismissesKeyboardOnce() {
        val keyboard = SpySoftwareKeyboardController()
        val memories = sampleMemories(15)
        composeRule.setContent {
            var draft by remember { mutableStateOf("") }
            KistTheme {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    StreamScreen(
                        memories = memories,
                        draftText = draft,
                        draftMediaUri = null,
                        enginePillLabel = "FALLBACK",
                        isEngineDownloading = false,
                        hasActiveEngine = false,
                        onDraftTextChange = { draft = it },
                        onDraftMediaChange = {},
                        onSubmitCapture = {},
                        onSelectMemory = {},
                        onOpenMedia = {},
                        onOpenEngine = {},
                        resolveMediaFile = { null }
                    )
                }
            }
        }

        composeRule.onNode(hasSetTextAction()).performClick()
        composeRule.onNode(hasSetTextAction()).assertIsFocused()

        composeRule.onNode(verticalLazyList()).performTouchInput { swipeUp() }
        composeRule.waitForIdle()

        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()
        assertEquals(1, keyboard.hideCount)
    }

    @Test
    fun stream_quickCaptureNote_focusesComposerAndShowsKeyboard() {
        val keyboard = SpySoftwareKeyboardController()
        var request by mutableStateOf<QuickCaptureRequest?>(QuickCaptureRequest(QuickCaptureMode.NOTE))
        composeRule.setContent {
            var draft by remember { mutableStateOf("") }
            KistTheme {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    StreamScreen(
                        memories = emptyList(),
                        draftText = draft,
                        draftMediaUri = null,
                        enginePillLabel = "FALLBACK",
                        isEngineDownloading = false,
                        hasActiveEngine = false,
                        onDraftTextChange = { draft = it },
                        onDraftMediaChange = {},
                        onSubmitCapture = {},
                        onSelectMemory = {},
                        onOpenMedia = {},
                        onOpenEngine = {},
                        resolveMediaFile = { null },
                        quickCapture = request,
                        onConsumeQuickCapture = { request = null }
                    )
                }
            }
        }

        composeRule.waitForIdle()

        assertNull(request)
        composeRule.onNode(hasSetTextAction()).assertIsFocused()
        assertTrue(keyboard.showCount >= 1)
        assertEquals(0, keyboard.hideCount)
    }

    // -----------------------------------------------------------------------------------------
    // Vault
    // -----------------------------------------------------------------------------------------

    @Test
    fun vault_imeSearch_clearsFocusAndHidesKeyboard() {
        val keyboard = SpySoftwareKeyboardController()
        composeRule.setContent {
            var query by remember { mutableStateOf("") }
            KistTheme {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    VaultScreen(
                        memories = sampleMemories(5),
                        spaces = listOf(DefaultSpaces.Inbox),
                        searchQuery = query,
                        selectedSpaceId = null,
                        enginePillLabel = "FALLBACK",
                        isEngineDownloading = false,
                        hasActiveEngine = false,
                        onSearchQueryChange = { query = it },
                        onSelectSpace = {},
                        selectedFilter = null,
                        onSelectFilter = {},
                        onCreateSpace = { _, _, _ -> },
                        onUpdateSpace = { _, _, _, _ -> },
                        onDeleteSpace = {},
                        onSelectMemory = {},
                        onOpenMedia = {},
                        onOpenEngine = {},
                        resolveMediaFile = { null }
                    )
                }
            }
        }

        composeRule.onNode(hasSetTextAction()).performTextInput("dentist")
        composeRule.onNode(hasSetTextAction()).assertIsFocused()
        composeRule.onNode(hasSetTextAction()).performImeAction()
        composeRule.waitForIdle()

        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()
        assertEquals(1, keyboard.hideCount)
    }

    @Test
    fun vault_verticalUserScroll_dismissesKeyboardOnce() {
        val keyboard = SpySoftwareKeyboardController()
        val memories = sampleMemories(15)
        composeRule.setContent {
            var query by remember { mutableStateOf("") }
            KistTheme {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    VaultScreen(
                        memories = memories,
                        spaces = listOf(DefaultSpaces.Inbox),
                        searchQuery = query,
                        selectedSpaceId = null,
                        enginePillLabel = "FALLBACK",
                        isEngineDownloading = false,
                        hasActiveEngine = false,
                        onSearchQueryChange = { query = it },
                        onSelectSpace = {},
                        selectedFilter = null,
                        onSelectFilter = {},
                        onCreateSpace = { _, _, _ -> },
                        onUpdateSpace = { _, _, _, _ -> },
                        onDeleteSpace = {},
                        onSelectMemory = {},
                        onOpenMedia = {},
                        onOpenEngine = {},
                        resolveMediaFile = { null }
                    )
                }
            }
        }

        composeRule.onNode(hasSetTextAction()).performClick()
        composeRule.onNode(hasSetTextAction()).assertIsFocused()

        composeRule.onNode(verticalLazyList()).performTouchInput { swipeUp() }
        composeRule.waitForIdle()

        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()
        assertEquals(1, keyboard.hideCount)
    }

    @Test
    fun vault_liveTypingAndProgrammaticScroll_keepsFocusAndKeyboardOpen() {
        val keyboard = SpySoftwareKeyboardController()
        val memories = sampleMemories(30)
        lateinit var listState: LazyListState
        composeRule.setContent {
            var query by remember { mutableStateOf("") }
            listState = rememberLazyListState(initialFirstVisibleItemIndex = 12)
            LaunchedEffect(query) {
                if (query.isNotEmpty()) {
                    listState.requestScrollToItem(0)
                }
            }
            KistTheme {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    VaultScreen(
                        memories = memories,
                        spaces = listOf(DefaultSpaces.Inbox),
                        searchQuery = query,
                        selectedSpaceId = null,
                        enginePillLabel = "FALLBACK",
                        isEngineDownloading = false,
                        hasActiveEngine = false,
                        onSearchQueryChange = { query = it },
                        onSelectSpace = {},
                        selectedFilter = null,
                        onSelectFilter = {},
                        onCreateSpace = { _, _, _ -> },
                        onUpdateSpace = { _, _, _, _ -> },
                        onDeleteSpace = {},
                        onSelectMemory = {},
                        onOpenMedia = {},
                        onOpenEngine = {},
                        resolveMediaFile = { null },
                        listState = listState
                    )
                }
            }
        }

        val initialIndex = composeRule.runOnIdle { listState.firstVisibleItemIndex }
        assertTrue("Expected initial index >= 5, was $initialIndex", initialIndex >= 5)

        composeRule.onNode(hasSetTextAction()).performTextInput("sample")
        val afterSearchIndex = composeRule.runOnIdle { listState.firstVisibleItemIndex }

        assertEquals(0, afterSearchIndex)
        composeRule.onNode(hasSetTextAction()).assertIsFocused()
        assertEquals(0, keyboard.hideCount)
    }

    @Test
    fun vault_clearButton_clearsQueryWithoutDismissingKeyboard() {
        val keyboard = SpySoftwareKeyboardController()
        var currentQuery = ""
        composeRule.setContent {
            var query by remember { mutableStateOf("") }
            currentQuery = query
            KistTheme {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    VaultScreen(
                        memories = sampleMemories(5),
                        spaces = listOf(DefaultSpaces.Inbox),
                        searchQuery = query,
                        selectedSpaceId = null,
                        enginePillLabel = "FALLBACK",
                        isEngineDownloading = false,
                        hasActiveEngine = false,
                        onSearchQueryChange = {
                            query = it
                            currentQuery = it
                        },
                        onSelectSpace = {},
                        selectedFilter = null,
                        onSelectFilter = {},
                        onCreateSpace = { _, _, _ -> },
                        onUpdateSpace = { _, _, _, _ -> },
                        onDeleteSpace = {},
                        onSelectMemory = {},
                        onOpenMedia = {},
                        onOpenEngine = {},
                        resolveMediaFile = { null }
                    )
                }
            }
        }

        composeRule.onNode(hasSetTextAction()).performTextInput("bike")
        composeRule.waitForIdle()
        composeRule.onNode(hasSetTextAction()).assertIsFocused()
        assertEquals("bike", currentQuery)

        composeRule.onNodeWithContentDescription("Clear search").performClick()
        composeRule.waitForIdle()

        assertEquals("", currentQuery)
        composeRule.onNode(hasSetTextAction()).assertIsFocused()
        assertEquals(0, keyboard.hideCount)
    }

    // -----------------------------------------------------------------------------------------
    // Ask
    // -----------------------------------------------------------------------------------------

    @Test
    fun ask_sendButtonClick_submitsAndDismissesKeyboard() {
        val keyboard = SpySoftwareKeyboardController()
        var submittedQuestion: String? = null
        composeRule.setContent {
            var query by remember { mutableStateOf("") }
            KistTheme {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    AskScreen(
                        answers = emptyList(),
                        spaces = listOf(DefaultSpaces.Inbox),
                        selectedScopeSpace = null,
                        queryText = query,
                        isQuerying = false,
                        pendingAsk = null,
                        onQueryTextChange = { query = it },
                        onSelectScope = {},
                        onSubmitQuery = {
                            submittedQuestion = it
                            query = ""
                        },
                        onClickCitation = {},
                        resolveMediaFile = { null }
                    )
                }
            }
        }

        composeRule.onNode(hasSetTextAction()).performTextInput("When is my dentist?")
        composeRule.onNode(hasSetTextAction()).assertIsFocused()

        composeRule.onNodeWithContentDescription("Send question").performClick()
        composeRule.waitForIdle()

        assertEquals("When is my dentist?", submittedQuestion)
        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()
        assertEquals(1, keyboard.hideCount)
    }

    @Test
    fun ask_imeSend_submitsAndDismissesKeyboard() {
        val keyboard = SpySoftwareKeyboardController()
        var submittedQuestion: String? = null
        composeRule.setContent {
            var query by remember { mutableStateOf("") }
            KistTheme {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    AskScreen(
                        answers = emptyList(),
                        spaces = listOf(DefaultSpaces.Inbox),
                        selectedScopeSpace = null,
                        queryText = query,
                        isQuerying = false,
                        pendingAsk = null,
                        onQueryTextChange = { query = it },
                        onSelectScope = {},
                        onSubmitQuery = {
                            submittedQuestion = it
                            query = ""
                        },
                        onClickCitation = {},
                        resolveMediaFile = { null }
                    )
                }
            }
        }

        composeRule.onNode(hasSetTextAction()).performTextInput("What is the wifi password?")
        composeRule.onNode(hasSetTextAction()).assertIsFocused()
        composeRule.onNode(hasSetTextAction()).performImeAction()
        composeRule.waitForIdle()

        assertEquals("What is the wifi password?", submittedQuestion)
        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()
        assertEquals(1, keyboard.hideCount)
    }

    @Test
    fun ask_imeSendWhenBlankOrQuerying_keepsFocusAndDoesNotSubmit() {
        val keyboard = SpySoftwareKeyboardController()
        var submitCount = 0
        var isQuerying by mutableStateOf(false)
        composeRule.setContent {
            var query by remember { mutableStateOf("") }
            KistTheme {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    AskScreen(
                        answers = emptyList(),
                        spaces = listOf(DefaultSpaces.Inbox),
                        selectedScopeSpace = null,
                        queryText = query,
                        isQuerying = isQuerying,
                        pendingAsk = null,
                        onQueryTextChange = { query = it },
                        onSelectScope = {},
                        onSubmitQuery = { submitCount++ },
                        onClickCitation = {},
                        resolveMediaFile = { null }
                    )
                }
            }
        }

        // Blank query
        composeRule.onNode(hasSetTextAction()).performClick()
        composeRule.onNode(hasSetTextAction()).assertIsFocused()
        composeRule.onNode(hasSetTextAction()).performImeAction()
        composeRule.waitForIdle()
        assertEquals(0, submitCount)
        composeRule.onNode(hasSetTextAction()).assertIsFocused()
        assertEquals(0, keyboard.hideCount)

        // Non-blank while isQuerying == true
        composeRule.onNode(hasSetTextAction()).performTextInput("Follow-up")
        isQuerying = true
        composeRule.waitForIdle()
        composeRule.onNode(hasSetTextAction()).performImeAction()
        composeRule.waitForIdle()
        assertEquals(0, submitCount)
        composeRule.onNode(hasSetTextAction()).assertIsFocused()
        assertEquals(0, keyboard.hideCount)
    }

    @Test
    fun ask_verticalUserScroll_dismissesKeyboardOnce() {
        val keyboard = SpySoftwareKeyboardController()
        val answers = sampleAnswers(6)
        composeRule.setContent {
            var query by remember { mutableStateOf("") }
            KistTheme {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    AskScreen(
                        answers = answers,
                        spaces = listOf(DefaultSpaces.Inbox),
                        selectedScopeSpace = null,
                        queryText = query,
                        isQuerying = false,
                        pendingAsk = null,
                        onQueryTextChange = { query = it },
                        onSelectScope = {},
                        onSubmitQuery = {},
                        onClickCitation = {},
                        resolveMediaFile = { null }
                    )
                }
            }
        }

        // Wait for the transcript auto-scroll to settle at the newest item.
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.waitForIdle()

        composeRule.onNode(hasSetTextAction()).performClick()
        composeRule.onNode(hasSetTextAction()).assertIsFocused()

        // Transcript starts at the bottom, so drag down to scroll up through older exchanges.
        composeRule.onNode(verticalLazyList()).performTouchInput { swipeDown() }
        composeRule.waitForIdle()

        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()
        assertEquals(1, keyboard.hideCount)
    }

    @Test
    fun ask_programmaticAnimateScroll_keepsFocusAndKeyboardOpen() {
        val keyboard = SpySoftwareKeyboardController()
        var answers by mutableStateOf(sampleAnswers(5))
        composeRule.setContent {
            var query by remember { mutableStateOf("") }
            KistTheme {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    AskScreen(
                        answers = answers,
                        spaces = listOf(DefaultSpaces.Inbox),
                        selectedScopeSpace = null,
                        queryText = query,
                        isQuerying = false,
                        pendingAsk = null,
                        onQueryTextChange = { query = it },
                        onSelectScope = {},
                        onSubmitQuery = {},
                        onClickCitation = {},
                        resolveMediaFile = { null }
                    )
                }
            }
        }

        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.waitForIdle()

        composeRule.onNode(hasSetTextAction()).performClick()
        composeRule.onNode(hasSetTextAction()).assertIsFocused()

        answers = sampleAnswers(6)
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.waitForIdle()

        composeRule.onNode(hasSetTextAction()).assertIsFocused()
        assertEquals(0, keyboard.hideCount)
    }

    // -----------------------------------------------------------------------------------------
    // Keybed Tab Switching & Quick Capture in KistApp
    // -----------------------------------------------------------------------------------------

    @Test
    fun kistApp_keybedTabSwitch_dismissesOnlyWhenChangingTabsAndPreservesLiveSearch() {
        runBlocking {
            val repo = app.container.repository
            listOf(
                "Cabin wifi password is forest-otter-42",
                "Dentist appointment 2026-12-22 at 09:30",
                "Paid € 34,50 for bike lights"
            ).forEach { text ->
                repo.captureQuickMemory(rawText = text, scheduleAsyncEnrichment = false)?.let {
                    repo.enrichMemory(it.raw.id)
                }
            }
        }
        val keyboard = SpySoftwareKeyboardController()
        composeRule.setContent {
            KistTheme {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    KistApp(container = app.container)
                }
            }
        }

        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()

        // Focus Stream composer; tapping outside it (e.g. on the active Stream tab) clears focus once.
        composeRule.onNode(hasSetTextAction()).performClick()
        composeRule.onNode(hasSetTextAction()).assertIsFocused()
        composeRule.onNodeWithContentDescription("Stream").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()
        assertEquals(1, keyboard.hideCount)

        // Tapping outside again while already unfocused does not spam keyboard hide().
        composeRule.onNodeWithContentDescription("Stream").performClick()
        composeRule.waitForIdle()
        assertEquals(1, keyboard.hideCount)

        // Focus Stream composer again, then switch to Vault: dismisses once without double-hiding.
        composeRule.onNode(hasSetTextAction()).performClick()
        composeRule.onNode(hasSetTextAction()).assertIsFocused()
        composeRule.onNodeWithContentDescription("Vault").performClick()
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        assertEquals(2, keyboard.hideCount)
        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()

        // Live typing in Vault across the 180 ms debounce keeps focus & keyboard open.
        composeRule.onNode(hasSetTextAction()).performTextInput("cabin")
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        composeRule.onNode(hasSetTextAction()).assertIsFocused()
        assertEquals(2, keyboard.hideCount)

        // Switching to Ask dismisses Vault's search focus & keyboard once.
        composeRule.onNodeWithContentDescription("Ask").performClick()
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        assertEquals(3, keyboard.hideCount)
        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()
    }

    @Test
    fun kistApp_quickCaptureNoteFromVault_switchesToStreamAndFocusesComposer() {
        val keyboard = SpySoftwareKeyboardController()
        var quickCapture by mutableStateOf<QuickCaptureRequest?>(null)
        composeRule.setContent {
            KistTheme {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    KistApp(
                        container = app.container,
                        quickCapture = quickCapture,
                        onConsumeQuickCapture = { quickCapture = null }
                    )
                }
            }
        }

        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Vault").performClick()
        composeRule.mainClock.advanceTimeBy(300)
        composeRule.waitForIdle()
        val hidesBeforeQuickCapture = keyboard.hideCount

        quickCapture = QuickCaptureRequest(QuickCaptureMode.NOTE)
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()

        assertNull(quickCapture)
        composeRule.onNode(hasSetTextAction()).assertIsFocused()
        assertTrue(keyboard.showCount >= 1)
        assertEquals(hidesBeforeQuickCapture, keyboard.hideCount)
    }
}
