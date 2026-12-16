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
