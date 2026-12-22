package io.github.tebben.kist.data

import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.data.KistRepository
import io.github.tebben.kist.core.engine.EmbeddingEngine
import io.github.tebben.kist.core.engine.LocalHeuristicEmbeddingEngine
import io.github.tebben.kist.core.engine.OcrEngine
import io.github.tebben.kist.core.engine.OcrFailedException
import io.github.tebben.kist.core.engine.StubOcrEngine
import io.github.tebben.kist.core.engine.TaggedVector
import io.github.tebben.kist.core.model.EnrichmentStage
import io.github.tebben.kist.core.model.LocationSource
import io.github.tebben.kist.core.model.MemoryLocation
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import io.github.tebben.kist.screenshots.TestAttachmentProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import java.io.File

/** What a failing model, or a file that can't be copied, must never do to what is already stored. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class ReadFailureTest {

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    private class SwitchableOcr : OcrEngine {
        var broken = false
        override val modelId = "paddle-test"
        override val isReady = true
        override suspend fun recognizeText(imagePath: String): String =
            if (broken) throw OcrFailedException("tensor error") else "BIBLIOTHEEK DEN HAAG"
        override suspend fun unload() = Unit
    }

    private fun repository(embedding: EmbeddingEngine = LocalHeuristicEmbeddingEngine(), ocr: OcrEngine = StubOcrEngine()) =
        KistRepository(app, app.container.dbHelper, app.container.mediaManager, embedding, ocr, ioDispatcher = Dispatchers.IO)

    private fun image(name: String): Uri {
        File(app.cacheDir, name).outputStream().use { Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        return uri(name)
    }

    private fun uri(name: String) = Uri.parse("content://${TestAttachmentProvider.AUTHORITY}/$name")

    @Before
    fun setUp() {
        Robolectric.setupContentProvider(TestAttachmentProvider::class.java, TestAttachmentProvider.AUTHORITY)
    }

    @Test
    fun `a failed read keeps the text of the last good one`() = runBlocking {
        val ocr = SwitchableOcr()
        val repo = repository(ocr = ocr)
        val id = repo.captureQuickMemory("", mediaUri = image("pas.png"), scheduleAsyncEnrichment = false)!!.raw.id
        repo.enrichMemory(id)
        assertEquals("BIBLIOTHEEK DEN HAAG", repo.getRecordsByIds(listOf(id)).single().derived.ocrText)

        ocr.broken = true
        repo.reindexMemory(id)
        val after = repo.getRecordsByIds(listOf(id)).single()
        assertEquals("BIBLIOTHEEK DEN HAAG", after.derived.ocrText)
        assertEquals(EnrichmentStage.INDEX, after.derived.failure?.stage)
    }

    @Test
    fun `an attachment that can't be copied is not saved as if it was`() = runBlocking {
        val repo = repository()
        assertNull(repo.captureQuickMemory("Bon van de fiets", mediaUri = uri("missing.png"), scheduleAsyncEnrichment = false))
        assertEquals(0, repo.getVaultStats().memoryCount)
    }

    @Test
    fun `adding a location does not hold up other writes`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Unit>()
        var armed = false
        val inner = LocalHeuristicEmbeddingEngine()
        val slow = object : EmbeddingEngine by inner {
            override suspend fun embedDocumentTagged(text: String): TaggedVector {
                if (armed) { entered.complete(Unit); gate.await() }
                return inner.embedDocumentTagged(text)
            }
        }
        val repo = repository(embedding = slow)
        val (located, other) = listOf("Koffie bij Sanne", "Oude notitie").map { text ->
            repo.captureQuickMemory(text, scheduleAsyncEnrichment = false)!!.raw.id.also { repo.enrichMemory(it) }
        }
        armed = true
        val attach = async(Dispatchers.IO) { repo.attachDeviceLocation(located, MemoryLocation(52.0705, 4.3007, 10.0, LocationSource.DEVICE)) }
        withTimeout(5_000) { entered.await() }
        withTimeout(2_000) { repo.deleteMemory(other) }
        gate.complete(Unit)
        withTimeout(5_000) { attach.await() }
        assertTrue(repo.getRecordsByIds(listOf(other)).isEmpty())
    }
}
