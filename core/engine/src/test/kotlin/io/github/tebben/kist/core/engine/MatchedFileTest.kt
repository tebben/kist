package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.FileReading
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryFile
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.RankedHit
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchedFileTest {

    private fun file(id: Long, caption: String? = null, ocr: String? = null, name: String? = null, kind: MemoryKind = MemoryKind.IMAGE) =
        MemoryFile(id, (id - 1).toInt(), kind, "media/f$id.jpg", name, reading = FileReading(ocrText = ocr, caption = caption, isComplete = true))

    private fun memory(vararg files: MemoryFile, text: String = "Weekend in Gent"): MemoryRecord =
        testRecord(7, text, kind = MemoryKind.IMAGE, type = MediaType.PHOTO).copy(files = files.toList())

    private val trip = memory(
        file(1, caption = "Canal houses at dusk."),
        file(2, caption = "A waffle with cream and strawberries."),
        file(3, ocr = "TREINKAARTJE\nGent-Sint-Pieters 14:05"),
        file(4, name = "Hotel booking.pdf", kind = MemoryKind.FILE)
    )

    private fun matched(query: String, photoHit: Long? = null, record: MemoryRecord = trip) = MatchedFile.of(record, query, photoHit)?.id

    @Test
    fun `words read from, said about or naming one file point at it`() {
        assertEquals(2L, matched("waffle"))
        assertEquals(3L, matched("hoe laat ging de trein?"))
        assertEquals(4L, matched("hotel booking"))
        // Its own words say more than looks do.
        assertEquals(2L, matched("the strawberries", photoHit = 1))
    }

    @Test
    fun `without words the photo that looks like it counts`() {
        assertEquals(1L, matched("architecture", photoHit = 1))
        assertNull(matched("architecture"))
        assertNull(matched("architecture", photoHit = 99))
    }

    @Test
    fun `words of the note say nothing about one photo`() {
        assertNull(matched("weekend gent"))
        assertEquals(2L, matched("waffle in gent"))
    }

    @Test
    fun `a tie is settled by looks or not at all`() {
        val two = memory(file(1, caption = "A red bridge."), file(2, caption = "A bridge at night."), file(3))
        assertNull(matched("bridge", record = two))
        assertEquals(2L, matched("bridge", photoHit = 2, record = two))
        assertNull(matched("bridge", photoHit = 3, record = two))
    }

    @Test
    fun `a memory with one file has no choice to make`() = assertNull(matched("waffle", photoHit = 2, record = memory(file(2, caption = "A waffle."))))

    private fun ask(question: String, record: MemoryRecord, photoHit: Long?): Pair<String, List<String>> = runBlocking {
        var sent = ""
        var images = emptyList<String>()
        val llm = object : LlmEngine {
            override val modelId = "test"
            override val isReady = true
            override suspend fun generate(prompt: String, maxTokens: Int) = ""
            override suspend fun generateInteractive(prompt: String, maxTokens: Int, imagePaths: List<String>, systemPrompt: String?, onPartial: (String) -> Unit): String {
                sent = prompt
                images = imagePaths
                return "Yes [MEM·007]."
            }
            override suspend fun describeImage(imagePath: String, prompt: String) = ""
            override suspend fun unload() = Unit
        }
        val source = object : MemorySearchSource {
            override suspend fun searchFtsIds(query: String, spaceId: Long?, limit: Int) = listOf(7L)
            override suspend fun scoreAllVectors(queryVector: FloatArray, spaceId: Long?, limit: Int) = listOf(RankedHit(7L, 0.9))
            override suspend fun scoreImageVectors(queryVector: FloatArray, spaceId: Long?) = listOfNotNull(photoHit?.let { RankedHit(7L, 0.8, it) })
            override suspend fun getRecordsByIds(ids: List<Long>) = listOf(record)
        }
        HybridRecallPipeline(source, LocalHeuristicEmbeddingEngine(), llm, { path -> path?.let { "/vault/$it" } }).ask(question, LocalDate.of(2026, 12, 22))
        sent to images
    }

    @Test
    fun `Ask looks at the photo the question is about and gets its description`() {
        val (prompt, images) = ask("What was on the waffle in the photo?", trip, photoHit = null)
        assertEquals(listOf("/vault/media/f2.jpg"), images)
        assertTrue(prompt, "Attached image: shows photo 2 of 3 of record [MEM·007]." in prompt)
        assertTrue(prompt, "AI description of photo 2 of 3: A waffle with cream and strawberries." in prompt)
        assertEquals(listOf("/vault/media/f1.jpg"), ask("What colour is the architecture?", trip, photoHit = 1).second)
    }

    @Test
    fun `a memory with one photo asks as before`() {
        val (prompt, images) = ask("What was on the waffle in the photo?", memory(file(2, caption = "A waffle.")), photoHit = 2)
        assertEquals(listOf("/vault/media/f2.jpg"), images)
        assertTrue(prompt, "Attached image: shows record [MEM·007]." in prompt)
        assertFalse(prompt, "AI description" in prompt)
    }

    @Test
    fun `photos behind a document can be looked at too`() {
        val booking = memory(file(1, name = "Booking.pdf", kind = MemoryKind.FILE), file(2, caption = "The hotel room."))
            .let { it.copy(raw = it.raw.copy(kind = MemoryKind.FILE)) }
        assertEquals(listOf("/vault/media/f2.jpg"), ask("What does the room look like in the photo?", booking, photoHit = null).second)
    }
}
