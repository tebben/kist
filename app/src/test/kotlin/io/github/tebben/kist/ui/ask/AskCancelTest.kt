package io.github.tebben.kist.ui.ask

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.engine.HybridRecallPipeline
import io.github.tebben.kist.core.engine.LlmEngine
import io.github.tebben.kist.core.engine.LocalHeuristicEmbeddingEngine
import io.github.tebben.kist.core.engine.MemorySearchSource
import io.github.tebben.kist.core.model.DefaultSpaces
import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.RankedHit
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import io.github.tebben.kist.ui.theme.KistTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class AskCancelTest {

    @get:Rule(order = 0)
    val hostActivity = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Application>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @get:Rule(order = 2)
    val tmp = TemporaryFolder()

    @Test
    fun `cancel clears querying state, cancels job, and restores question when composer is blank`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val record = MemoryRecord(
            raw = RawMemory(1L, "MEM·001", MemoryKind.FACT, "Wifi code secret", null, "2026-12-18T10:00:00", "2026-12-18", "10:00", null),
            derived = DerivedEnrichment(
                memoryId = 1L,
                spaceId = DefaultSpaces.Inbox.id,
                ocrText = null,
                summary = null,
                structuredFacts = null,
                tags = emptyList(),
                pipelineVersion = 5,
                modelId = "test",
                status = EnrichmentStatus.INDEXED
            ),
            space = DefaultSpaces.Inbox
        )
        val searchSource = object : MemorySearchSource {
            override suspend fun searchFtsIds(query: String, spaceId: Long?, limit: Int) = listOf(1L)
            override suspend fun scoreAllVectors(queryVector: FloatArray, spaceId: Long?, limit: Int) = listOf(RankedHit(1L, 0.9))
            override suspend fun getRecordsByIds(ids: List<Long>) = listOf(record)
        }
        val suspendingLlm = object : LlmEngine {
            override val modelId = "gemma-test"
            override val isReady = true
            override suspend fun generate(prompt: String, maxTokens: Int): String {
                started.complete(Unit)
                try {
                    awaitCancellation()
                } catch (e: CancellationException) {
                    cancelled.complete(Unit)
                    throw e
                }
            }
            override suspend fun describeImage(imagePath: String, prompt: String) = ""
            override suspend fun unload() = Unit
        }
        val app = ApplicationProvider.getApplicationContext<KistApplication>()
        val jobScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val state = AskState(
                store = AskSessionStore(File(tmp.root, "ask_session.json")),
                repository = app.container.repository,
                recallPipeline = HybridRecallPipeline(searchSource, LocalHeuristicEmbeddingEngine(), suspendingLlm),
                scope = jobScope,
                onSaved = {}
            )

            state.submit("What is the wifi code?")
            withTimeout(2_000) { started.await() }
            assertTrue(state.isQuerying)
            assertNotNull(state.pendingAsk)
            assertEquals("", state.queryText)

            state.cancel()
            withTimeout(2_000) { cancelled.await() }
            assertFalse(state.isQuerying)
            assertNull(state.pendingAsk)
            assertEquals("What is the wifi code?", state.queryText)
            assertTrue(state.answers.isEmpty())

            // When user already started typing a replacement query, cancel keeps their draft.
            val started2 = CompletableDeferred<Unit>()
            val cancellingLlm = object : LlmEngine {
                override val modelId = "gemma-test"
                override val isReady = true
                override suspend fun generate(prompt: String, maxTokens: Int): String {
                    started2.complete(Unit)
                    awaitCancellation()
                }
                override suspend fun describeImage(imagePath: String, prompt: String) = ""
                override suspend fun unload() = Unit
            }
            val state2 = AskState(
                store = AskSessionStore(File(tmp.root, "ask_session_2.json")),
                repository = app.container.repository,
                recallPipeline = HybridRecallPipeline(searchSource, LocalHeuristicEmbeddingEngine(), cancellingLlm),
                scope = jobScope,
                onSaved = {}
            )
            state2.submit("First question")
            withTimeout(2_000) { started2.await() }
            state2.queryText = "Edited follow-up"
            state2.cancel()
            assertEquals("Edited follow-up", state2.queryText)
            assertFalse(state2.isQuerying)
            assertNull(state2.pendingAsk)
        } finally {
            jobScope.cancel()
        }
    }

    @Test
    fun `AskScreen swaps send key to enabled Stop answering key while querying`() {
        var cancelledCount = 0
        composeRule.setContent {
            KistTheme(darkTheme = true) {
                AskScreen(
                    answers = emptyList(),
                    spaces = listOf(DefaultSpaces.Inbox),
                    selectedScopeSpace = null,
                    queryText = "",
                    isQuerying = true,
                    pendingAsk = PendingAsk.start("Where is my bike?"),
                    onQueryTextChange = {},
                    onSelectScope = {},
                    onSubmitQuery = {},
                    onCancelQuery = { cancelledCount++ },
                    onClickCitation = {},
                    resolveMediaFile = { null }
                )
            }
        }

        composeRule.onNodeWithContentDescription("Stop answering")
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        assertEquals(1, cancelledCount)
        composeRule.onNodeWithContentDescription("Send question").assertDoesNotExist()
    }

    @Test
    fun `AskScreen shows Send question key when idle`() {
        composeRule.setContent {
            KistTheme(darkTheme = true) {
                AskScreen(
                    answers = emptyList(),
                    spaces = listOf(DefaultSpaces.Inbox),
                    selectedScopeSpace = null,
                    queryText = "When is the dentist?",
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

        composeRule.onNodeWithContentDescription("Send question")
            .assertIsDisplayed()
            .assertIsEnabled()
        composeRule.onNodeWithContentDescription("Stop answering").assertDoesNotExist()
    }
}
