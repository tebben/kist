package io.github.tebben.kist.ui.components

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [35],
    qualifiers = "w484dp-h1049dp-normal-long-notround-any-xxhdpi-keyshidden-nonav",
    application = ScreenshotKistApplication::class
)
class PhotoCardHeightTest {

    @get:Rule(order = 0)
    val tmp = TemporaryFolder()

    @get:Rule(order = 1)
    val hostActivity = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Application>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }

    @get:Rule(order = 2)
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        ThumbnailCache.clear()
    }

    @Test
    fun `tall portrait photo card matches fact card height before and after thumbnail load`() {
        val tallFile = File(tmp.root, "tall_portrait.jpg")
        val bmp = Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(30, 90, 160)) }
        tallFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bmp.recycle()

        val placeholderFile = File(tmp.root, "KIST_20261216_103000_very_long_filename_that_must_not_wrap.jpg")
        val space = Space(id = 1L, code = "INBOX", name = "Inbox", colorHex = 0xFF8A8A8A)
        val text = "Sunset from the pier at Scheveningen"

        fun memory(id: Long, kind: MemoryKind, mediaType: MediaType?, relPath: String?) = MemoryRecord(
            raw = RawMemory(
                id = id,
                code = "MEM·%03d".format(id),
                kind = kind,
                rawText = text,
                mediaRelPath = relPath,
                capturedAtIso = "2026-12-16T10:30:00",
                capturedDate = "2026-12-16",
                capturedTime = "10:30",
                exifLocation = null
            ),
            derived = DerivedEnrichment(
                memoryId = id,
                spaceId = space.id,
                ocrText = null,
                summary = null,
                structuredFacts = null,
                tags = emptyList(),
                pipelineVersion = 3,
                modelId = "test",
                status = EnrichmentStatus.INDEXED,
                mediaType = mediaType
            ),
            space = space
        )

        composeRule.setContent {
            KistTheme {
                Column {
                    MemoryCardView(
                        record = memory(1L, MemoryKind.FACT, null, null),
                        mediaFile = null,
                        showTags = false,
                        onClick = {},
                        modifier = Modifier.testTag("fact")
                    )
                    MemoryCardView(
                        record = memory(2L, MemoryKind.IMAGE, MediaType.PHOTO, "media/${placeholderFile.name}"),
                        mediaFile = placeholderFile,
                        showTags = false,
                        onClick = {},
                        modifier = Modifier.testTag("photo_placeholder")
                    )
                    MemoryCardView(
                        record = memory(3L, MemoryKind.IMAGE, MediaType.PHOTO, "media/${tallFile.name}"),
                        mediaFile = tallFile,
                        showTags = false,
                        onClick = {},
                        modifier = Modifier.testTag("photo_loaded")
                    )
                }
            }
        }

        val cacheKey = ThumbnailCache.keyFor(tallFile, ThumbnailCache.THUMB_MAX_SIDE_PX)
        val deadline = System.currentTimeMillis() + 5_000L
        while (ThumbnailCache.get(cacheKey) == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(50)
            composeRule.waitForIdle()
        }
        composeRule.waitForIdle()

        val loadedBitmap = ThumbnailCache.get(cacheKey)
        assertNotNull("Expected tall thumbnail to finish loading into RAM cache", loadedBitmap)
        assertEquals(512, loadedBitmap!!.height)

        val factHeight = composeRule.onNodeWithTag("fact").getUnclippedBoundsInRoot().height
        val placeholderHeight = composeRule.onNodeWithTag("photo_placeholder").getUnclippedBoundsInRoot().height
        val loadedHeight = composeRule.onNodeWithTag("photo_loaded").getUnclippedBoundsInRoot().height

        assertTrue(
            "Placeholder card height ($placeholderHeight) should match fact card height ($factHeight)",
            abs(placeholderHeight.value - factHeight.value) <= 1f
        )
        assertTrue(
            "Placeholder card height ($placeholderHeight) should stay compact (< 110.dp)",
            placeholderHeight < 110.dp
        )
        assertTrue(
            "Loaded photo card height ($loadedHeight) should match fact card height ($factHeight)",
            abs(loadedHeight.value - factHeight.value) <= 1f
        )
        assertTrue(
            "Loaded photo card height ($loadedHeight) should stay compact (< 110.dp)",
            loadedHeight < 110.dp
        )

        composeRule.onNodeWithText("KIST_20261216", substring = true).assertDoesNotExist()
    }
}
