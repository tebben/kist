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
 * ADR 0016: vectors are stored per embedding model and kind, so a second model's vectors never overwrite the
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

    @Test
    fun `new vectors are stored as compact int8 BLOBs and legacy float32 BLOBs score alongside them`() = runBlocking {
        val a = capture("fietsband geplakt bij Jansen")
        val b = capture("tandarts controle")

        // New writes use compact int8 format: 7 + dimensions bytes instead of 4 * dimensions.
        val db = app.container.dbHelper.writableDatabase
        db.rawQuery(
            "SELECT dimensions, vector_blob FROM memory_vectors WHERE memory_id = ? AND model_id = ? AND kind = 'TEXT'",
            arrayOf(a.toString(), activeModel)
        ).use { c ->
            assertTrue(c.moveToFirst())
            val dims = c.getInt(0)
            val blob = c.getBlob(1)
            assertEquals(VectorCodec.INT8_HEADER_BYTES + dims, blob.size)
            assertTrue(VectorCodec.isQuantizedInt8(blob, dims))
        }

        // Mix a legacy float32 BLOB and a compact int8 BLOB under the same model, plus a stray wrong-width row.
        db.insertOrThrow("memory_vectors", null, ContentValues().apply {
            put("memory_id", a)
            put("model_id", "mixed-model")
            put("kind", VectorKind.TEXT.name)
            put("dimensions", 4)
            put("vector_blob", VectorCodec.toFloat32Bytes(floatArrayOf(0.8f, 0.6f, 0f, 0f)))
        })
        db.insertOrThrow("memory_vectors", null, ContentValues().apply {
            put("memory_id", b)
            put("model_id", "mixed-model")
            put("kind", VectorKind.TEXT.name)
            put("dimensions", 4)
            put("vector_blob", VectorCodec.toBytes(floatArrayOf(0.6f, 0.8f, 0f, 0f)))
        })
        db.insertOrThrow("memory_vectors", null, ContentValues().apply {
            put("memory_id", b)
            put("model_id", "mixed-model")
            put("kind", VectorKind.IMAGE.name)
            put("dimensions", 2)
            put("vector_blob", VectorCodec.toBytes(floatArrayOf(1f, 0f)))
        })

        val hits = repo.scoreVectors(
            "mixed-model",
            VectorKind.TEXT,
            floatArrayOf(1f, 0f, 0f, 0f),
            spaceId = null,
            limit = 5
        )
        assertEquals(listOf(a, b), hits.map { it.memoryId })
        assertEquals(0.8, hits[0].score, 0.01)
        assertEquals(0.6, hits[1].score, 0.01)

        // Querying with a mismatched width drops out cleanly.
        assertTrue(
            repo.scoreVectors("mixed-model", VectorKind.IMAGE, floatArrayOf(1f, 0f, 0f, 0f), spaceId = null, limit = 5)
                .isEmpty()
        )
    }
}
