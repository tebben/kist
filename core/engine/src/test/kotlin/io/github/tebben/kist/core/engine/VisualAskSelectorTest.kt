package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.RankedHit
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.core.model.Space
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class VisualAskSelectorTest {

    private val today = LocalDate.of(2026, 12, 18)
    private val inbox = Space(1L, "INBOX", "Inbox", colorHex = 0xFF62605AL)

    private fun record(
        id: Long,
        kind: MemoryKind,
        text: String,
        mediaRelPath: String? = "media/m$id.jpg",
        mediaType: MediaType? = null,
        ocrText: String? = null
    ) = MemoryRecord(
        raw = RawMemory(
            id = id,
            code = "MEM·%03d".format(id),
            kind = kind,
            rawText = text,
            mediaRelPath = mediaRelPath,
            capturedAtIso = "2026-12-18T10:00:00",
            capturedDate = "2026-12-18",
            capturedTime = "10:00",
            exifLocation = null
        ),
        derived = DerivedEnrichment(
            memoryId = id,
            spaceId = inbox.id,
            ocrText = ocrText,
            summary = null,
            structuredFacts = null,
            tags = emptyList(),
            pipelineVersion = 5,
            modelId = "test",
            status = EnrichmentStatus.INDEXED,
            mediaType = mediaType
        ),
        space = inbox
    )

    private val resolver: (String?) -> String? = { rel -> rel?.let { "/vault/$it" } }

    @Test
    fun `attaches image for visual cue questions in EN and NL`() {
        val photo = record(1, MemoryKind.IMAGE, "Hiking trip in the Alps with friends last summer", mediaType = MediaType.PHOTO)
        val en = VisualAskSelector.select("What color jacket am I wearing in the photo?", listOf(photo), emptySet(), false, resolver)
        assertEquals("/vault/media/m1.jpg", en?.imagePath)
        assertEquals(1L, en?.record?.raw?.id)

        val nl = VisualAskSelector.select("Wat staat er op de sticker?", listOf(photo), emptySet(), false, resolver)
        assertEquals("/vault/media/m1.jpg", nl?.imagePath)
    }

    @Test
    fun `attaches image for photo-vector hits and sparse-text images`() {
        val richPhoto = record(2, MemoryKind.PHOTO, "Detailed note describing our router setup in the utility closet", mediaType = MediaType.PHOTO)
        val fromImageVec = VisualAskSelector.select("router utility", listOf(richPhoto), setOf(2L), false, resolver)
        assertEquals("/vault/media/m2.jpg", fromImageVec?.imagePath)

        val sparse = record(3, MemoryKind.IMAGE, CapturePlaceholders.IMAGE, mediaType = MediaType.PHOTO)
        val sparsePick = VisualAskSelector.select("wifi router", listOf(sparse), emptySet(), false, resolver)
        assertEquals("/vault/media/m3.jpg", sparsePick?.imagePath)
    }

    @Test
    fun `skips image for notes, files, OCR-rich receipts without visual cues, and spending sums`() {
        val fact = record(4, MemoryKind.FACT, "Wifi password is secret", mediaRelPath = null)
        assertNull(VisualAskSelector.select("What color is the wifi?", listOf(fact), emptySet(), false, resolver))

        val pdf = record(5, MemoryKind.FILE, "Ticket PDF", mediaRelPath = "media/t.pdf", mediaType = MediaType.TICKET)
        assertNull(VisualAskSelector.select("Show me the ticket photo", listOf(pdf), setOf(5L), false, resolver))

        val receipt = record(
            6, MemoryKind.RECEIPT, "Albert Heijn groceries receipt from Saturday morning",
            mediaType = MediaType.RECEIPT, ocrText = "ALBERT HEIJN\nTOTAAL 25,10"
        )
        assertNull(VisualAskSelector.select("How much did I buy at AH?", listOf(receipt), emptySet(), false, resolver))
        assertNull(VisualAskSelector.select("What color logo is on the receipt?", listOf(receipt), setOf(6L), true, resolver))
    }

    @Test
    fun `pipeline forwards attached image path through DelegatingLlmEngine and annotates prompt`() = runBlocking {
        val photo = record(14, MemoryKind.IMAGE, "Router cabinet", mediaType = MediaType.PHOTO)
        val note = record(15, MemoryKind.FACT, "Wifi note about router", mediaRelPath = null)
        val capturedImagePaths = mutableListOf<List<String>>()
        val capturedPrompts = mutableListOf<String>()

        val primary = object : LlmEngine {
            override val modelId = ModelCatalog.GEMMA_4_E2B_ID
            override val isReady = true
            override suspend fun generate(prompt: String, maxTokens: Int) = "fallback"
            override suspend fun generateInteractive(
                prompt: String,
                maxTokens: Int,
                imagePaths: List<String>,
                systemPrompt: String?,
                onPartial: (String) -> Unit
            ): String {
                capturedPrompts += prompt
                capturedImagePaths += imagePaths
                return "Blue sticker on the router [MEM·014]."
            }
            override suspend fun describeImage(imagePath: String, prompt: String) = ""
            override suspend fun unload() = Unit
        }
        val delegating = DelegatingLlmEngine(
            primaries = mapOf(primary.modelId to primary),
            fallback = StubLlmEngine(),
            selectedPrimaryId = { primary.modelId },
            ensurePrimaryLoaded = { true }
        )

        val photoSource = object : MemorySearchSource {
            override suspend fun searchFtsIds(query: String, spaceId: Long?, limit: Int) = listOf(14L)
            override suspend fun scoreAllVectors(queryVector: FloatArray, spaceId: Long?, limit: Int) =
                listOf(RankedHit(14L, 0.9))
            override suspend fun getRecordsByIds(ids: List<Long>) = listOf(photo)
        }
        val visualPipeline = HybridRecallPipeline(photoSource, LocalHeuristicEmbeddingEngine(), delegating, resolver)
        visualPipeline.ask("Wat staat er op de sticker van de router?", today)

        assertEquals(listOf("/vault/media/m14.jpg"), capturedImagePaths.last())
        assertTrue(capturedPrompts.last().contains("Attached image: shows record [MEM·014]."))

        val noteSource = object : MemorySearchSource {
            override suspend fun searchFtsIds(query: String, spaceId: Long?, limit: Int) = listOf(15L)
            override suspend fun scoreAllVectors(queryVector: FloatArray, spaceId: Long?, limit: Int) =
                listOf(RankedHit(15L, 0.9))
            override suspend fun getRecordsByIds(ids: List<Long>) = listOf(note)
        }
        val notePipeline = HybridRecallPipeline(noteSource, LocalHeuristicEmbeddingEngine(), delegating, resolver)
        notePipeline.ask("What is the router note?", today)

        assertEquals(emptyList<String>(), capturedImagePaths.last())
        assertTrue(!capturedPrompts.last().contains("Attached image:"))
    }
}
