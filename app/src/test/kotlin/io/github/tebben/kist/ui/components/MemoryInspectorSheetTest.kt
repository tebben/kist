package io.github.tebben.kist.ui.components

import android.app.Application
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import io.github.tebben.kist.ui.theme.KistTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [35],
    qualifiers = "w448dp-h997dp-normal-long-notround-any-xxhdpi-keyshidden-nonav",
    application = ScreenshotKistApplication::class
)
class MemoryInspectorSheetTest {

    @get:Rule(order = 0)
    val hostActivity = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Application>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    private val inbox = Space(id = 1L, code = "INBOX", name = "Inbox", colorHex = 0xFF8A8A8A)

    @Test
    fun `note inspector surfaces Space and single-select Type and folds technical details`() {
        val note = record(
            id = 1021L,
            kind = MemoryKind.FACT,
            rawText = "Dentist appointment 2026-12-22 at 09:30, Dr. van Dijk, Stationsstraat 12",
            summary = "Dentist appointment 2026-12-22 at 09:30, Dr. van Dijk, Stationsstraat 12",
            structuredFacts = "Dentist appointment 2026-12-22 at 09:30, Dr. · 2026-12-22",
            status = EnrichmentStatus.INDEXED
        )

        composeRule.setContent {
            KistTheme {
                MemoryInspectorSheet(
                    record = note,
                    spaces = listOf(inbox),
                    mediaFile = null,
                    onAssignSpace = {},
                    onEditText = {},
                    onDeleteMemory = {},
                    onOpenMedia = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("SPACE").assertIsDisplayed()
        composeRule.onNodeWithText("TYPE").assertIsDisplayed()
        // The type chips sit behind the TYPE row.
        composeRule.onNodeWithText("RECIPE").assertDoesNotExist()
        composeRule.onNodeWithText("TYPE").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("NOTE").assertCountEquals(2)
        composeRule.onAllNodesWithText("NOTE")[1].assertIsDisplayed()
        composeRule.onNodeWithText("RECIPE").assertIsDisplayed()
        composeRule.onNodeWithText("AUTO", substring = false).assertDoesNotExist()
        composeRule.onNodeWithText("RESET").assertDoesNotExist()

        // Duplicate non-AI summary and truncated non-receipt FACTS are suppressed; technical audit stays folded.
        composeRule.onNodeWithText("2026-12-22 at 09:30, Dr. ·", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("SOURCE · IMMUTABLE").assertDoesNotExist()
        composeRule.onNodeWithText("PIPELINE").assertDoesNotExist()

        composeRule.onNodeWithText("DETAILS").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("SOURCE · IMMUTABLE").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("PIPELINE").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("FACTS").assertDoesNotExist()
    }

    @Test
    fun `receipt without user note shows structured facts and AI summary up top`() {
        val receipt = record(
            id = 1023L,
            kind = MemoryKind.IMAGE,
            mediaType = MediaType.RECEIPT,
            rawText = "Captured receipt",
            structuredFacts = "Albert Heijn · € 23,47 · 2026-12-16",
            summary = "Groceries: milk, bread, cheese",
            status = EnrichmentStatus.LLM_INDEXED
        )

        composeRule.setContent {
            KistTheme {
                MemoryInspectorSheet(
                    record = receipt,
                    spaces = listOf(inbox),
                    mediaFile = null,
                    onAssignSpace = {},
                    onEditText = {},
                    onDeleteMemory = {},
                    onOpenMedia = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Albert Heijn · € 23,47 · 2026-12-16").assertIsDisplayed()
        composeRule.onNodeWithText("Groceries: milk, bread, cheese").assertIsDisplayed()
        composeRule.onNodeWithText("Captured receipt").assertDoesNotExist()
    }

    @Test
    fun `photo without user note promotes AI caption instead of placeholder`() {
        val photo = record(
            id = 3L,
            kind = MemoryKind.IMAGE,
            mediaType = MediaType.PHOTO,
            rawText = "Captured image",
            summary = "Sunset over the pier",
            status = EnrichmentStatus.LLM_INDEXED
        )

        composeRule.setContent {
            KistTheme {
                MemoryInspectorSheet(
                    record = photo,
                    spaces = listOf(inbox),
                    mediaFile = null,
                    onAssignSpace = {},
                    onEditText = {},
                    onDeleteMemory = {},
                    onOpenMedia = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Sunset over the pier").assertIsDisplayed()
        composeRule.onNodeWithText("Captured image").assertDoesNotExist()
    }

    @Test
    fun `user-set type shows RESET and copy writes text to clipboard`() {
        val photo = record(
            id = 4L,
            kind = MemoryKind.IMAGE,
            mediaType = MediaType.PHOTO,
            userMediaType = MediaType.PHOTO,
            rawText = "Sunset at the pier",
            status = EnrichmentStatus.INDEXED
        )
        var lastSetType: Pair<MediaType?, Boolean>? = null

        composeRule.setContent {
            KistTheme {
                MemoryInspectorSheet(
                    record = photo,
                    spaces = listOf(inbox),
                    mediaFile = null,
                    onAssignSpace = {},
                    onEditText = {},
                    onDeleteMemory = {},
                    onOpenMedia = {},
                    onDismiss = {},
                    onSetMediaType = { type, keepAsNote -> lastSetType = type to keepAsNote }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("SET BY YOU").assertIsDisplayed()
        // RESET sits on the first line of the open TYPE picker.
        composeRule.onNodeWithText("TYPE").performClick()
        composeRule.onNodeWithText("RESET").performScrollTo().performClick()
        assertEquals(null to false, lastSetType)

        composeRule.onNodeWithText("copy").performClick()
        val clipboard = ApplicationProvider.getApplicationContext<Context>()
            .getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals("Sunset at the pier", clipboard.primaryClip?.getItemAt(0)?.text?.toString())
    }

    @Test
    fun `dedupeSummaryEcho drops repeated AI summary clause while preserving distinct facts`() {
        val echoed =
            "Een close-up toont een onderdeel van een fietswiel met een tandwiel en een band. · " +
                "De foto toont een close-up van een fietswiel met een tandwiel en een band."
        assertEquals(
            "Een close-up toont een onderdeel van een fietswiel met een tandwiel en een band.",
            dedupeSummaryEcho(echoed)
        )
        assertEquals(
            "Albert Heijn · € 23,47 · 2026-12-16",
            dedupeSummaryEcho("Albert Heijn · € 23,47 · 2026-12-16")
        )
    }

    private fun record(
        id: Long,
        kind: MemoryKind,
        rawText: String,
        mediaType: MediaType? = null,
        userMediaType: MediaType? = null,
        summary: String? = null,
        structuredFacts: String? = null,
        status: EnrichmentStatus = EnrichmentStatus.INDEXED
    ) = MemoryRecord(
        raw = RawMemory(
            id = id,
            code = "MEM·%03d".format(id),
            kind = kind,
            rawText = rawText,
            mediaRelPath = null,
            capturedAtIso = "2026-12-16T10:30:00",
            capturedDate = "2026-12-16",
            capturedTime = "10:30",
            exifLocation = null,
            userMediaType = userMediaType
        ),
        derived = DerivedEnrichment(
            memoryId = id,
            spaceId = inbox.id,
            ocrText = null,
            summary = summary,
            structuredFacts = structuredFacts,
            tags = emptyList(),
            pipelineVersion = 3,
            modelId = "test",
            status = status,
            mediaType = mediaType
        ),
        space = inbox
    )
}
