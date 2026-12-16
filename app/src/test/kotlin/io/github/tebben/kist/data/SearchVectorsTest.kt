package io.github.tebben.kist.data

import android.content.ContentValues
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.data.VectorCodec
import io.github.tebben.kist.core.model.VectorKind
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * ADR 0015: vectors are stored per embedding model and kind, so a second model's vectors never overwrite the
 * first's, and **update search vectors** fills only what the active model is missing.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class SearchVectorsTest {

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()
    private val repo get() = app.container.repository
    private val activeModel get() = app.container.embeddingEngine.modelId

    private fun capture(text: String): Long = runBlocking {
        val id = repo.captureQuickMemory(rawText = text, scheduleAsyncEnrichment = false)!!.raw.id
        repo.enrichMemory(id)
        id
    }

    private fun putVector(memoryId: Long, modelId: String, kind: VectorKind, vector: FloatArray) {
        app.container.dbHelper.writableDatabase.insertOrThrow("memory_vectors", null, ContentValues().apply {
            put("memory_id", memoryId)
            put("model_id", modelId)
            put("kind", kind.name)
            put("dimensions", vector.size)
            put("vector_blob", VectorCodec.toBytes(vector))
        })
    }

    @Test
    fun `another model's vectors stay beside the active model's and are scored apart`() = runBlocking {
        val bike = capture("rode fiets bij de bakker")
        val other = capture("tandarts dinsdag")
        putVector(bike, "other-model", VectorKind.TEXT, floatArrayOf(1f, 0f))
        putVector(other, "other-model", VectorKind.TEXT, floatArrayOf(0f, 1f))
        putVector(bike, "other-model", VectorKind.IMAGE, floatArrayOf(1f, 0f))

        // Re-enriching with the active model leaves the other model's rows alone.
        repo.enrichMemory(bike)
        assertEquals(2, repo.vectorCoverage("other-model").textVectors)
        assertEquals(1, repo.vectorCoverage("other-model").imageVectors)
        assertEquals(2, repo.vectorCoverage(activeModel).textVectors)

        val hits = repo.scoreVectors("other-model", VectorKind.TEXT, floatArrayOf(1f, 0f), spaceId = null, limit = 5)
        assertEquals(listOf(bike), hits.map { it.memoryId })
        val photos = repo.scoreVectors("other-model", VectorKind.IMAGE, floatArrayOf(1f, 0f), spaceId = null, limit = 5)
        assertEquals(listOf(bike), photos.map { it.memoryId })
    }

    @Test
    fun `update search vectors embeds only what the active model is missing`() = runBlocking {
        val a = capture("paspoort verlopen")
        val b = capture("bonnetje albert heijn")
        putVector(a, "other-model", VectorKind.TEXT, floatArrayOf(1f, 0f))
        app.container.dbHelper.writableDatabase.delete(
            "memory_vectors", "memory_id = ? AND model_id = ?", arrayOf(b.toString(), activeModel)
        )
        assertEquals(1, repo.getVaultStats().staleVectorCount)

        val progress = mutableListOf<Pair<Int, Int>>()
        val updated = repo.updateSearchVectors { done, total -> progress += done to total }

        assertEquals(1, updated)
        assertEquals(listOf(1 to 1), progress)
        assertEquals(0, repo.getVaultStats().staleVectorCount)
        assertEquals(1, repo.vectorCoverage("other-model").textVectors)
        assertTrue(repo.searchVault("albert").records.any { it.raw.id == b })
    }
}
