package io.github.tebben.kist.screenshots

import io.github.tebben.kist.core.model.KistClock
import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.tebben.kist.core.engine.AskProgress
import io.github.tebben.kist.core.engine.ModelCatalog
import io.github.tebben.kist.core.model.AskResult
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.SourceCitation
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.ui.ask.AnsweredAsk
import io.github.tebben.kist.ui.ask.AskScreen
import io.github.tebben.kist.ui.ask.AskStep
import io.github.tebben.kist.ui.ask.PendingAsk
import io.github.tebben.kist.ui.theme.KistTheme
import java.time.LocalDateTime
import java.time.ZoneId
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.EnrichmentStatus
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the Ask conversation with fixed data: two finished answers plus a question that is still
 * loading Gemma into RAM, so the inline step timeline is visible. Output: `ask/{light,dark}_chat.png`.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [35],
    qualifiers = "w448dp-h997dp-normal-long-notround-any-xxhdpi-keyshidden-nonav",
    application = ScreenshotKistApplication::class
)
class AskChatScreenshotTest {

    // ui-test-manifest is debug-only, so register the host activity for the release unit-test variant too.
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
    fun darkChat() = render(dark = true)

    @Test
    fun lightChat() = render(dark = false)

    @Test
    fun darkEmpty() {
        composeRule.setContent {
            KistTheme(darkTheme = true) {
                AskScreen(
                    answers = emptyList(),
                    spaces = listOf(INBOX),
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
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/ask/dark_empty.png")
    }

    /** Model already loaded, now writing: all three steps visible, the last one running. */
    @Test
    fun darkGenerating() {
        val now = KistClock.millis()
        render(
            dark = true,
            name = "dark_generating",
            steps = listOf(
                AskStep(AskProgress.Retrieving, now - 9_400, now - 9_000),
                AskStep(AskProgress.LoadingModel(ModelCatalog.GEMMA_4_E2B_ID), now - 9_000, now - 3_000),
                AskStep(AskProgress.Generating(ModelCatalog.GEMMA_4_E2B_ID), now - 3_000)
            )
        )
    }

    /** Multi-turn: a follow-up read against the dentist answer, which was saved as a memory. */
    @Test
    fun darkFollowUp() {
        composeRule.setContent {
            KistTheme(darkTheme = true) {
                AskScreen(
                    answers = FOLLOW_UP,
                    spaces = listOf(INBOX),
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
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/ask/dark_follow_up.png")
    }

    /** One source (drawer closed) and one answer with five sources (drawer open, Stream-style slots). */
    @Test
    fun darkSources() {
        composeRule.setContent {
            KistTheme(darkTheme = true) {
                AskScreen(
                    answers = SOURCES_DEMO,
                    spaces = listOf(INBOX),
                    selectedScopeSpace = null,
                    queryText = "",
                    isQuerying = false,
                    pendingAsk = null,
                    onQueryTextChange = {},
                    onSelectScope = {},
                    onSubmitQuery = {},
                    onClickCitation = {},
                    resolveMediaFile = { null },
                    loadSourceRecords = { ids -> ids.mapNotNull { id -> RECORDS.firstOrNull { it.raw.id == id } } }
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.onNodeWithText("MEM·011", substring = true).performClick()
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/ask/dark_sources.png")
    }

    private fun render(dark: Boolean, name: String? = null, steps: List<AskStep>? = null) {
        val now = KistClock.millis()
        val pending = PendingAsk(
            question = "What did I pay for the bike lights?",
            steps = steps ?: listOf(
                AskStep(AskProgress.Retrieving, now - 6_400, now - 6_000),
                AskStep(AskProgress.LoadingModel(ModelCatalog.GEMMA_4_E2B_ID), now - 6_000)
            )
        )
        composeRule.setContent {
            KistTheme(darkTheme = dark) {
                AskScreen(
                    answers = ANSWERS,
                    spaces = listOf(INBOX),
                    selectedScopeSpace = null,
                    queryText = "",
                    isQuerying = true,
                    pendingAsk = pending,
                    onQueryTextChange = {},
                    onSelectScope = {},
                    onSubmitQuery = {},
                    onClickCitation = {},
                    resolveMediaFile = { null }
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/ask/${name ?: if (dark) "dark_chat" else "light_chat"}.png")
    }

    private companion object {
        val T0: Long = LocalDateTime.of(2026, 12, 16, 18, 21).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val T1: Long = T0 + 3 * 60_000L
        val INBOX = Space(id = 1, code = "INBOX", name = "Inbox", colorHex = 0xFF8A8A8A)

        fun cite(id: Long, title: String, date: String) = SourceCitation(
            memoryId = id,
            memoryCode = "MEM·%03d".format(id),
            title = title,
            capturedDate = date,
            space = INBOX,
            kind = MemoryKind.FACT,
            mediaRelPath = null
        )

        val FOLLOW_UP by lazy {
            listOf(
                ANSWERS[0].copy(savedAs = "MEM·031"),
                AnsweredAsk(
                    AskResult(
                        question = "And how do I get there?",
                        answer = "Dr. van Dijk is at Stationsstraat 12, next to the station [MEM·002].",
                        citations = listOf(cite(2, "Dentist appointment 2026-12-22 at 09:30, Dr. van Dijk", "2026-12-16")),
                        usedDateMath = false,
                        usedModelId = ModelCatalog.GEMMA_4_E2B_ID
                    ),
                    steps = listOf(
                        AskStep(AskProgress.Retrieving, T1, T1 + 310),
                        AskStep(AskProgress.Generating(ModelCatalog.GEMMA_4_E2B_ID), T1 + 310, T1 + 2_900)
                    )
                )
            )
        }

        fun record(id: Long, text: String, date: String, time: String) = MemoryRecord(
            raw = RawMemory(
                id = id, code = "MEM·%03d".format(id), kind = MemoryKind.FACT, rawText = text, mediaRelPath = null,
                capturedAtIso = "${date}T$time:00", capturedDate = date, capturedTime = time, exifLocation = null
            ),
            derived = DerivedEnrichment(
                memoryId = id, spaceId = INBOX.id, ocrText = null, summary = null, structuredFacts = null,
                tags = emptyList(), pipelineVersion = 3, modelId = "test", status = EnrichmentStatus.INDEXED
            ),
            space = INBOX
        )

        val RECORDS by lazy {
            listOf(
                record(2, "Dentist appointment 2026-12-22 at 09:30, Dr. van Dijk, Stationsstraat 12", "2026-12-16", "09:12"),
                record(11, "Groceries Albert Heijn € 42,18", "2026-12-02", "18:40"),
                record(12, "Groceries Albert Heijn € 37,90", "2026-12-07", "11:05"),
                record(13, "Groceries Jumbo € 18,25", "2026-12-09", "19:22"),
                record(14, "Groceries Albert Heijn € 51,04", "2026-12-12", "10:31"),
                record(15, "Groceries Lidl € 23,60", "2026-12-14", "17:48")
            )
        }

        val SOURCES_DEMO by lazy {
            listOf(
                ANSWERS[0],
                AnsweredAsk(
                    AskResult(
                        question = "How much did I spend on groceries this month?",
                        answer = "You spent € 172,97 on groceries in December across five receipts " +
                            "[MEM·011] [MEM·012] [MEM·013] [MEM·014] [MEM·015].",
                        citations = (11L..15L).map { id ->
                            val r = RECORDS.first { it.raw.id == id }
                            cite(id, r.raw.rawText, r.raw.capturedDate)
                        },
                        usedDateMath = false,
                        usedModelId = ModelCatalog.GEMMA_4_E2B_ID
                    ),
                    steps = listOf(
                        AskStep(AskProgress.Retrieving, T1, T1 + 520),
                        AskStep(AskProgress.Generating(ModelCatalog.GEMMA_4_E2B_ID), T1 + 520, T1 + 3_300)
                    )
                )
            )
        }

        val ANSWERS = listOf(
            AnsweredAsk(
                AskResult(
                    question = "When is the dentist?",
                    answer = "Dentist appointment 2026-12-22 at 09:30, Dr. van Dijk, Stationsstraat 12 [MEM·002]",
                    citations = listOf(cite(2, "Dentist appointment 2026-12-22 at 09:30, Dr. van Dijk", "2026-12-16")),
                    usedDateMath = false,
                    usedModelId = "extractive-local-stub"
                ),
                steps = listOf(
                    AskStep(AskProgress.Retrieving, T0, T0 + 420),
                    AskStep(AskProgress.Generating("extractive-local-stub"), T0 + 420, T0 + 480)
                )
            ),
            AnsweredAsk(
                AskResult(
                    question = "What's the wifi password at the cabin?",
                    answer = "The cabin wifi in Ommen uses forest-otter-42 [MEM·001].",
                    citations = listOf(cite(1, "Wifi password at the cabin in Ommen: forest-otter-42", "2026-12-14")),
                    usedDateMath = false,
                    usedModelId = ModelCatalog.GEMMA_4_E2B_ID
                ),
                steps = listOf(
                    AskStep(AskProgress.Retrieving, T1, T1 + 380),
                    AskStep(AskProgress.Generating(ModelCatalog.GEMMA_4_E2B_ID), T1 + 380, T1 + 4_100)
                )
            )
        )
    }
}
