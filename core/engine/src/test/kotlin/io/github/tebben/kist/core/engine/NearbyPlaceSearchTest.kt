package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.HybridRanker
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.QueryTokenizer
import io.github.tebben.kist.core.model.RankedHit
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.core.model.Space
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** Nearby search: "near Den Haag" lifts memories in Leidschendam and Rijswijk, and never hides memories without GPS. */
class NearbyPlaceSearchTest {

    companion object {
        private lateinit var index: OfflinePlaceIndex

        @BeforeClass
        @JvmStatic
        fun load() {
            index = File("../data/src/main/assets/geo/places.kpl").inputStream().use { OfflinePlaceIndex.read(it) }
        }

        // Real coordinates around 's-Gravenhage.
        val LEIDSCHENDAM = LocatedMemory(1, 52.0833, 4.3889, listOf("Leidschendam, NL"))
        val RIJSWIJK = LocatedMemory(2, 52.0300, 4.3300, listOf("Rijswijk, NL"))
        val CENTRE = LocatedMemory(3, 52.0786, 4.3000, listOf("'s-Gravenhage, NL"))
        val GENT = LocatedMemory(4, 51.0543, 3.7174, listOf("Gent, BE"))
        val LISBON = LocatedMemory(5, 38.7223, -9.1393, listOf("Rua Augusta, Lisboa, PT"))
        val ALL = listOf(LEIDSCHENDAM, RIJSWIJK, CENTRE, GENT, LISBON)
    }

    @Test
    fun `forward lookup finds towns by name, case and accents ignored`() {
        assertEquals(listOf("NL"), index.findByName("'S-HERTOGENBOSCH").map { it.countryCode })
        assertEquals(listOf("BE"), index.findByName("liege").map { it.countryCode })
        assertEquals(3, index.findByName("Breda").size)
        assertTrue(index.findByName("Lidl").isEmpty())
    }

    @Test
    fun `near Den Haag ranks Leidschendam and Rijswijk, nearest first, and leaves far memories out of the boost`() {
        val match = NearbyPlaceSearch.match("everything near Den Haag", ALL, index)
        assertNotNull(match)
        assertEquals("Den Haag", match!!.placeName)
        assertEquals(listOf(3L, 2L, 1L), match.memoryIds)
        assertTrue(match.distances.getValue(1L) in 5_000.0..8_000.0)
    }

    @Test
    fun `Dutch and English cues both work`() {
        for (query in listOf(
            "wat heb ik in de buurt van Den Haag bewaard",
            "foto's omgeving den haag",
            "what did I save in Rijswijk",
            "restaurants around gent",
            "wat deed ik bij Leidschendam"
        )) {
            assertNotNull(query, NearbyPlaceSearch.match(query, ALL, index))
        }
    }

    @Test
    fun `a shop name after bij is not a place`() {
        assertNull(NearbyPlaceSearch.match("wat had ik bij de Lidl gekocht", ALL, index))
        assertNull(NearbyPlaceSearch.match("bonnetje van de Albert Heijn bij de Jumbo", ALL, index))
    }

    @Test
    fun `weak cues need a capitalised name, strong cues do not`() {
        // "Best" is a town near Eindhoven; "in best" lower case is just a word.
        assertTrue(NearbyPlaceSearch.mentions("what was in best shape").isEmpty())
        assertEquals(listOf("Best"), NearbyPlaceSearch.mentions("what did I buy in Best"))
        assertTrue("den haag" in NearbyPlaceSearch.mentions("near den haag"))
    }

    @Test
    fun `a town without any of the user's memories nearby does nothing`() {
        // Amsterdam resolves, but nothing was saved there.
        assertNull(NearbyPlaceSearch.match("near Amsterdam", ALL, index))
        assertNull(NearbyPlaceSearch.match("near Gent", emptyList(), index))
    }

    @Test
    fun `a shared name resolves to the town the user has memories around`() {
        val breda = LocatedMemory(9, 51.5866, 4.7760, listOf("Breda, NL"))
        val match = NearbyPlaceSearch.match("near Breda", listOf(breda, GENT), index)
        assertEquals(listOf(9L), match?.memoryIds)
    }

    @Test
    fun `own place labels resolve names the town list does not have`() {
        // Leidschendam is not in the GeoNames list (merged into 's-Gravenhage), but a geocoder label names it.
        assertTrue(index.findByName("Leidschendam").isEmpty())
        val match = NearbyPlaceSearch.match("near Leidschendam", ALL, index)
        assertEquals(1L, match?.memoryIds?.first())
        // Street parts of a geocoder label count too, the country code does not.
        assertEquals(5L, NearbyPlaceSearch.match("near Lisboa", ALL, index)?.memoryIds?.first())
    }

    @Test
    fun `known place names never resolve`() {
        val home = LocatedMemory(7, 52.08, 4.30, listOf("Home, NL"))
        assertNull(NearbyPlaceSearch.match("near Home", listOf(home), null, knownPlaceNames = listOf("home")))
    }

    @Test
    fun `nearby list is a boost, a memory found by words and distance beats one found by either`() {
        val fused = HybridRanker.fuseReciprocalRank(
            ftsIds = listOf(10L, 2L),
            vectorHits = emptyList(),
            nearbyIds = listOf(3L, 2L)
        ).map { it.memoryId }
        assertEquals(2L, fused.first())
        assertEquals(setOf(10L, 2L, 3L), fused.toSet())
    }

    @Test
    fun `Ask still finds a memory without GPS, and nearby records get a distance hint`() = runBlocking {
        val inbox = Space(1L, "INBOX", "Inbox", colorHex = 0xFF5A5A5AL)
        fun record(id: Long, text: String) = MemoryRecord(
            raw = RawMemory(
                id = id, code = "MEM·%03d".format(id), kind = MemoryKind.FACT, rawText = text, mediaRelPath = null,
                capturedAtIso = "2026-12-17T17:40:00", capturedDate = "2026-12-17", capturedTime = "17:40",
                exifLocation = null
            ),
            derived = DerivedEnrichment(
                memoryId = id, spaceId = 1L, ocrText = null, summary = null, structuredFacts = null,
                tags = emptyList(), pipelineVersion = 1, modelId = "test", status = EnrichmentStatus.INDEXED
            ),
            space = inbox
        )
        // 20: the tiler's quote PDF about Den Haag, no GPS. 1: a photo in Leidschendam that never says Den Haag.
        val records = listOf(
            record(20, "Offerte tegelzetter Den Haag badkamer"),
            record(1, "Nieuwe tegels uitgezocht"),
            record(4, "Koffie in de stad")
        )
        val source = object : MemorySearchSource {
            override suspend fun searchFtsIds(query: String, spaceId: Long?, limit: Int): List<Long> {
                val terms = QueryTokenizer.contentTerms(query, minLength = 3)
                return records.filter { rec -> terms.any { it in rec.raw.text.lowercase() } }.map { it.raw.id }
            }
            override suspend fun scoreAllVectors(queryVector: FloatArray, spaceId: Long?, limit: Int) =
                emptyList<RankedHit>()
            override suspend fun getRecordsByIds(ids: List<Long>) = records.filter { it.raw.id in ids }
            override suspend fun nearbyMatch(query: String, spaceId: Long?) =
                NearbyPlaceSearch.match(query, listOf(LEIDSCHENDAM, GENT), index)
        }
        val prompts = mutableListOf<String>()
        val llm = object : LlmEngine by StubLlmEngine() {
            override suspend fun generate(prompt: String, maxTokens: Int): String {
                prompts += prompt
                return "Tegels [MEM·020]"
            }

            override suspend fun generateInteractive(
                prompt: String,
                maxTokens: Int,
                imagePaths: List<String>,
                systemPrompt: String?,
                onPartial: (String) -> Unit
            ) =
                generate(listOfNotNull(systemPrompt, prompt).joinToString("\n\n"), maxTokens).also(onPartial)
        }
        val pipeline = HybridRecallPipeline(source, LocalHeuristicEmbeddingEngine(), llm)
        val candidates = pipeline.retrieveTopCandidates("tegels bij Den Haag", null, topK = 5).map { it.raw.id }
        assertTrue(20L in candidates)
        assertTrue(1L in candidates)
        assertFalse(4L in candidates)

        val result = pipeline.ask("Welke tegels bij Den Haag?", LocalDate.of(2026, 12, 19))
        assertFalse(result.usedDateMath)
        assertTrue(prompts.last(), prompts.last().contains(Regex("""\[MEM·001] saved \d,\d km from Den Haag""")))
        assertFalse(prompts.last().contains("[MEM·020] saved"))
    }
}
