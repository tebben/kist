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

/** Nearby search: "near Den Bosch" lifts memories in Rosmalen and Vught, and never hides memories without GPS. */
class NearbyPlaceSearchTest {

    companion object {
        private lateinit var index: OfflinePlaceIndex

        @BeforeClass
        @JvmStatic
        fun load() {
            index = File("../data/src/main/assets/geo/places.kpl").inputStream().use { OfflinePlaceIndex.read(it) }
        }

        // Real coordinates around 's-Hertogenbosch.
        val ROSMALEN = LocatedMemory(1, 51.7167, 5.3650, listOf("Rosmalen, NL"))
        val VUGHT = LocatedMemory(2, 51.6533, 5.2875, listOf("Vught, NL"))
        val CENTRE = LocatedMemory(3, 51.6889, 5.3036, listOf("'s-Hertogenbosch, NL"))
        val GENT = LocatedMemory(4, 51.0543, 3.7174, listOf("Gent, BE"))
        val LISBON = LocatedMemory(5, 38.7223, -9.1393, listOf("Rua Augusta, Lisboa, PT"))
        val ALL = listOf(ROSMALEN, VUGHT, CENTRE, GENT, LISBON)
    }

    @Test
    fun `forward lookup finds towns by name, case and accents ignored`() {
        assertEquals(listOf("NL"), index.findByName("'S-HERTOGENBOSCH").map { it.countryCode })
        assertEquals(listOf("BE"), index.findByName("liege").map { it.countryCode })
        assertEquals(3, index.findByName("Breda").size)
        assertTrue(index.findByName("Lidl").isEmpty())
    }

    @Test
    fun `near Den Bosch ranks Rosmalen and Vught, nearest first, and leaves far memories out of the boost`() {
        val match = NearbyPlaceSearch.match("everything near Den Bosch", ALL, index)
        assertNotNull(match)
        assertEquals("Den Bosch", match!!.placeName)
        assertEquals(listOf(3L, 1L, 2L), match.memoryIds)
        assertTrue(match.distances.getValue(1L) in 3_000.0..6_000.0)
    }

    @Test
    fun `Dutch and English cues both work`() {
        for (query in listOf(
            "wat heb ik in de buurt van Den Bosch bewaard",
            "foto's omgeving den bosch",
            "what did I save in Vught",
            "restaurants around gent",
            "wat deed ik bij Rosmalen"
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
        assertTrue("den bosch" in NearbyPlaceSearch.mentions("near den bosch"))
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
        // Rosmalen is not in the GeoNames list (merged into 's-Hertogenbosch), but a geocoder label names it.
        assertTrue(index.findByName("Rosmalen").isEmpty())
        val match = NearbyPlaceSearch.match("near Rosmalen", ALL, index)
        assertEquals(1L, match?.memoryIds?.first())
        // Street parts of a geocoder label count too, the country code does not.
        assertEquals(5L, NearbyPlaceSearch.match("near Lisboa", ALL, index)?.memoryIds?.first())
    }

    @Test
    fun `known place names never resolve`() {
        val home = LocatedMemory(7, 51.70, 5.30, listOf("Home, NL"))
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
        // 20: the tiler's quote PDF about Den Bosch, no GPS. 1: a photo in Rosmalen that never says Den Bosch.
        val records = listOf(
            record(20, "Offerte tegelzetter Den Bosch badkamer"),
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
                NearbyPlaceSearch.match(query, listOf(ROSMALEN, GENT), index)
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
        val candidates = pipeline.retrieveTopCandidates("tegels bij Den Bosch", null, topK = 5).map { it.raw.id }
        assertTrue(20L in candidates)
        assertTrue(1L in candidates)
        assertFalse(4L in candidates)

        val result = pipeline.ask("Welke tegels bij Den Bosch?", LocalDate.of(2026, 12, 19))
        assertFalse(result.usedDateMath)
        assertTrue(prompts.last(), prompts.last().contains(Regex("""\[MEM·001] saved \d,\d km from Den Bosch""")))
        assertFalse(prompts.last().contains("[MEM·020] saved"))
    }
}
