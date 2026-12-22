package io.github.tebben.kist.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.data.KistDatabaseHelper
import io.github.tebben.kist.core.data.KistRepository
import io.github.tebben.kist.core.engine.EmbeddingEngine
import io.github.tebben.kist.core.engine.TaggedVector
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Saving the edit page changes the text and the Space at once. Re-indexing the new text is slow (it embeds), so a
 * Space change that lands while it runs must not be overwritten by the rows that pass computed from the old record.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class ConcurrentEditTest {

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    /** Holds [embedDocument] once armed, so a write can be slipped in while a re-index is mid-way. */
    private class GatedEmbedding(private val inner: EmbeddingEngine) : EmbeddingEngine by inner {
        @Volatile var gate: CompletableDeferred<Unit>? = null
        val entered = CompletableDeferred<Unit>()

        override suspend fun embedDocument(text: String): FloatArray {
            gate?.let { entered.complete(Unit); it.await() }
            return inner.embedDocument(text)
        }

        override suspend fun embedDocumentTagged(text: String) = TaggedVector(embedDocument(text), inner.modelId)
    }

    private fun gatedRepo(): Pair<KistRepository, GatedEmbedding> {
        val c = app.container
        val embedding = GatedEmbedding(c.embeddingEngine)
        return KistRepository(app, c.dbHelper, c.mediaManager, embedding, c.ocrEngine, ioDispatcher = Dispatchers.IO) to embedding
    }

    @Test
    fun `a Space picked while the edited text re-indexes is kept`() = runBlocking {
        val (repo, embedding) = gatedRepo()

        val id = repo.captureQuickMemory(rawText = "boodschappen", scheduleAsyncEnrichment = false)!!.raw.id
        val before = repo.getRecordsByIds(listOf(id)).single()
        val target = repo.createSpace("Boodschappen", "Lijstjes voor de winkel", 0xFF3A7D44)
        assertTrue(target.id != before.space.id)

        val gate = CompletableDeferred<Unit>()
        embedding.gate = gate
        val edit = async(Dispatchers.IO) { repo.editMemoryText(id, "boodschappen voor zaterdag") }
        withTimeout(5_000) { embedding.entered.await() }

        val assign = async(Dispatchers.IO) { repo.assignMemorySpace(id, target.id, lockByUser = true) }
        delay(200)
        gate.complete(Unit)
        withTimeout(5_000) { edit.await(); assign.await() }

        val after = repo.getRecordsByIds(listOf(id)).single()
        assertEquals(target.id, after.space.id)
        assertTrue(after.derived.isSpaceUserLocked)
        assertEquals("boodschappen voor zaterdag", after.raw.text)
    }

    @Test
    fun `edits and deletes do not wait for a running pass, and the pass leaves no trace of a deleted memory`() = runBlocking {
        val (repo, embedding) = gatedRepo()
        val edited = repo.captureQuickMemory(rawText = "tandarts dinsdag", scheduleAsyncEnrichment = false)!!.raw.id
        val deleted = repo.captureQuickMemory(rawText = "oude parkeerbon", scheduleAsyncEnrichment = false)!!.raw.id

        val gate = CompletableDeferred<Unit>()
        embedding.gate = gate
        val pass = async(Dispatchers.IO) { repo.enrichMemory(deleted) }
        withTimeout(5_000) { embedding.entered.await() }

        // The pass holds the model; the user's writes still land straight away.
        withTimeout(2_000) {
            assertEquals("tandarts woensdag", repo.editMemoryText(edited, "tandarts woensdag", reindex = false)!!.raw.text)
            assertTrue(repo.deleteMemory(deleted))
        }
        assertTrue(repo.listRecentMemories(50).none { it.raw.id == deleted })

        gate.complete(Unit)
        assertFalse(withTimeout(5_000) { pass.await() })
        app.container.dbHelper.readableDatabase
            .rawQuery("SELECT COUNT(*) FROM ${KistDatabaseHelper.FTS_TABLE} WHERE docid = ?", arrayOf(deleted.toString()))
            .use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        app.container.dbHelper.readableDatabase
            .rawQuery("SELECT COUNT(*) FROM derived_enrichments WHERE memory_id = ?", arrayOf(deleted.toString()))
            .use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
    }
}
