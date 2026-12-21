package io.github.tebben.kist.core.engine.eval

import io.github.tebben.kist.core.engine.AskConversation
import io.github.tebben.kist.core.engine.ConversationTurn
import io.github.tebben.kist.core.engine.EmbeddingDocument
import io.github.tebben.kist.core.engine.GroundedPromptBuilder
import io.github.tebben.kist.core.engine.HybridRecallPipeline
import io.github.tebben.kist.core.engine.LinkSuggester
import io.github.tebben.kist.core.engine.LlmEngine
import io.github.tebben.kist.core.engine.LocalHeuristicEmbeddingEngine
import io.github.tebben.kist.core.engine.MemorySearchSource
import io.github.tebben.kist.core.engine.OfflinePlaceIndex
import io.github.tebben.kist.core.engine.ReceiptFactExtractor
import io.github.tebben.kist.core.engine.StubLlmEngine
import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.GeoMath
import io.github.tebben.kist.core.model.HybridRanker
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryLocation
import io.github.tebben.kist.core.model.MemoryPlace
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.core.model.QueryTokenizer
import io.github.tebben.kist.core.model.RankedHit
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.core.model.Space
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * Keeps the Ask eval set consistent and runs it end to end with the JVM stand-in models, so the runner, scoring and
 * report work before anyone spends phone time on them. The real scores come from `just eval` on the phone.
 */
class AskEvalSetTest {

    companion object {
        private lateinit var places: OfflinePlaceIndex

        @BeforeClass
        @JvmStatic
        fun load() {
            places = File("../data/src/main/assets/geo/places.kpl").inputStream().use { OfflinePlaceIndex.read(it) }
        }
    }

    @Test
    fun `set has about fifty questions in both languages and every category`() {
        val cases = AskEvalSet.cases
        assertTrue("expected at least 50 questions, got ${cases.size}", cases.size >= 50)
        assertTrue(cases.count { it.language == "nl" } >= 20)
        assertTrue(cases.count { it.language == "en" } >= 20)
        assertTrue(cases.all { it.language == "nl" || it.language == "en" })
        assertEquals(EvalCategory.entries.toSet(), cases.map { it.category }.toSet())
        assertTrue(cases.count { it.category == EvalCategory.PLACE } >= 6)
    }

    @Test
    fun `ids are unique and every expected memory exists`() {
        val ids = AskEvalSet.cases.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        val keys = EvalVault.memories.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        for (case in AskEvalSet.cases) {
            assertTrue("${case.id} has no checks", case.checks.isNotEmpty())
            case.expected.forEach { key -> assertTrue("${case.id}: unknown key $key", key in keys) }
            if (case.category == EvalCategory.NOT_IN_VAULT) assertTrue(case.expected.isEmpty()) else assertTrue(case.expected.isNotEmpty())
        }
    }

    @Test
    fun `vault is pinned before the eval day and receipts parse`() {
        for (m in EvalVault.memories) {
            assertFalse("${m.key} is after the eval day", m.captured.toLocalDate().isAfter(EvalVault.TODAY))
            if (m.mediaType == MediaType.RECEIPT) {
                assertTrue("${m.key} has no receipt total", ReceiptFactExtractor.extract(m.ocrText.orEmpty()).totalCents != null)
            }
        }
    }

    @Test
    fun `place spots get the town names the questions rely on`() {
        val ids = EvalVault.memories.mapNotNull { it.spot }.toSet()
        for (spot in ids) {
            val label = places.nearest(spot.latitude, spot.longitude)?.name
            assertEquals("offline label for $spot", spot.town, label)
        }
        // Home and Office are known places: what is saved there carries no town in search, as on the phone.
        assertTrue(EvalVault.knownPlaces.all { it.spot == EvalVault.HOME_SPOT || it.spot == EvalVault.OFFICE_SPOT })
    }

    @Test
    fun `answer checks read dates and folded text`() {
        val feb13 = AnswerCheck.MentionsDate(LocalDate.of(2027, 2, 13))
        listOf("Op zaterdag 13 februari 2027", "on February 13th", "13-02-2027", "2027-02-13 om 20:00", "13 Feb.", "the 13th of February")
            .forEach { assertTrue(it, feb13.passes(it)) }
        listOf("op 3 februari", "13 maart", "2027-03-13").forEach { assertFalse(it, feb13.passes(it)) }
        assertTrue(AnswerCheck.AnyOf(listOf("Volker")).passes("We gaan naar VÖLKER"))
        assertTrue(AnswerCheck.AnyOf(listOf("pasteis")).passes("Pastéis de nata"))
        assertTrue(AnswerCheck.SaysNotFound.passes("Ik kan geen informatie vinden over je paspoort."))
        assertTrue(AnswerCheck.SaysNotFound.passes("I couldn't find that in your memories."))
        assertFalse(AnswerCheck.SaysNotFound.passes("Je paspoort verloopt op 2028-04-01."))
    }

    @Test
    fun `runs end to end with stand-in models and the report round-trips`() = runBlocking {
        val records = buildRecords()
        val embedder = LocalHeuristicEmbeddingEngine()
        val vectors = records.associate { it.raw.id to embedder.embedDocument(vectorInput(it)) }
        val pipeline = HybridRecallPipeline(InMemorySource(records, vectors), embedder, StubLlmEngine())
        val keyById = records.associate { it.raw.id to EvalVault.memories[(it.raw.id - 1).toInt()].key }

        val results = AskEvalRunner(pipeline, keyById::get).run()
        assertEquals(AskEvalSet.cases.size, results.size)
        assertTrue(results.none { it.error != null })

        val score = AskEvalScore.of(results)
        // Stand-in hash vectors + word search: a floor, not a target. Real numbers come from the phone.
        assertTrue("stub retrieval fell to ${score.hitAt5}/${score.withExpected}", score.hitAt5 >= score.withExpected / 2)

        val info = AskEvalRunInfo(
            label = "jvm-stub", startedAt = "2026-12-18T20:15", device = "JVM", appVersion = "test",
            embeddingModel = embedder.modelId, answerModel = "stub-llm", embeddingLoadMs = 0, answerLoadMs = 0,
            vaultSize = records.size, vaultBuildMs = 0
        )
        val tsv = AskEvalReport.toTsv(info, results)
        val parsed = AskEvalReport.parseTsv(tsv)
        assertEquals(results.map { it.id }, parsed.results.map { it.id })
        assertEquals(results.map { it.passed }, parsed.results.map { it.passed })
        assertEquals(results.map { it.answer }, parsed.results.map { it.answer })
        assertEquals("jvm-stub", AskEvalReport.infoOf(parsed).label)

        val report = AskEvalReport.toMarkdown(info, results, previous = parsed)
        assertTrue(report.contains("## Score"))
        assertTrue(report.contains("## Compared with jvm-stub"))
        assertTrue(report.contains("Now failing (0)"))
        assertTrue(report.contains("stand-in model"))
        File("build/reports/ask-eval").mkdirs()
        File("build/reports/ask-eval/jvm-stub.md").writeText(report)
        File("build/reports/ask-eval/jvm-stub.tsv").writeText(tsv)
    }

    /** What one question puts in front of the model: the memory keys and the whole prompt. */
    private fun ask(
        question: String,
        vararg earlier: ConversationTurn,
        links: List<Pair<String, String>> = EvalVault.links,
        spaceId: Long? = null
    ): Pair<List<String>, String> = runBlocking {
        val records = buildRecords()
        val embedder = LocalHeuristicEmbeddingEngine()
        val vectors = records.associate { it.raw.id to embedder.embedDocument(vectorInput(it)) }
        var seen = ""
        val llm = object : LlmEngine by StubLlmEngine() {
            override suspend fun generateInteractive(
                prompt: String, maxTokens: Int, imagePaths: List<String>, systemPrompt: String?, onPartial: (String) -> Unit
            ): String {
                seen = prompt
                return "ok"
            }
        }
        var keys = emptyList<String>()
        HybridRecallPipeline(InMemorySource(records, vectors, links), embedder, llm).ask(
            question, EvalVault.TODAY, spaceId = spaceId, history = earlier.toList(),
            onCandidates = { found -> keys = found.map { EvalVault.memories[(it.raw.id - 1).toInt()].key } }
        )
        keys to seen
    }

    @Test
    fun `a day in the question brings up the memories of that day`() {
        assertTrue(ask("What did I do on 5 December?").first.containsAll(listOf("ah_dec05", "stamppot_recipe")))
        assertTrue(ask("Wat heb ik afgelopen zaterdag gedaan?").first.containsAll(listOf("amsterdam_market", "shell_rijswijk")))
        assertTrue("amsterdam_market" in ask("What did I do in Amsterdam last weekend?").first)
        // The wrong day: that day's memories get in, and so does the one the question is really about.
        val wrongDay = ask("Wat was de wifi code voor gasten, van 5 december?").first
        assertTrue(wrongDay.toString(), "wifi_guest" in wrongDay && "ah_dec05" in wrongDay)
        assertTrue(ask("Wat heb ik afgelopen zaterdag gedaan?").second.contains("The period the question names: 2026-12-12 (Saturday, 6 days ago)"))
    }

    @Test
    fun `a memory linked to a top hit takes the last place`() {
        for (case in AskEvalSet.cases.filter { it.category == EvalCategory.LINKED }) {
            val without = ask(case.question, links = emptyList()).first
            assertFalse("${case.id} needs no link", without.any { it in case.expected })
            val (keys, prompt) = ask(case.question)
            assertEquals(case.id, without.take(4) + case.expected, keys)
            assertTrue(prompt, prompt.contains("${GroundedPromptBuilder.LINKED_LABEL} [MEM·"))
        }
    }

    @Test
    fun `of several links only the one that fits the question best is added`() {
        val links = listOf("boiler_service", "travel_insurance", "monstera").map { "klm_lisbon" to it }
        val keys = ask("Wat is de vlucht naar Lissabon en welke verzekering hebben we, met annulering?", links = links).first
        assertEquals(5, keys.size)
        assertTrue(keys.toString(), "travel_insurance" in keys)
        val flight = ask("What's my flight number to Lisbon?", links = links.reversed()).first
        assertEquals(flight, ask("What's my flight number to Lisbon?", links = links).first)
        assertEquals(1, flight.count { key -> links.any { it.second == key } && key !in ask("What's my flight number to Lisbon?", links = emptyList()).first })
    }

    @Test
    fun `links are not followed twice, across Spaces with a Space chosen, or for periods, agendas and totals`() {
        val flight = "What's my flight number to Lisbon?"
        val plain = ask(flight, links = emptyList()).first
        assertEquals(plain, ask(flight, links = listOf("travel_insurance" to "stamppot_recipe")).first)
        assertFalse("travel_insurance" in ask(flight, spaceId = spaces.getValue(EvalVault.Space.TRAVEL).id).first)
        for (question in listOf(
            "What did I do on 5 December?", "Welke afspraken heb ik volgende week?", "Hoeveel heb ik deze maand bij Albert Heijn uitgegeven?"
        )) {
            val without = ask(question, links = emptyList()).first
            val links = EvalVault.memories.map { it.key }.filter { it !in without }.flatMap { other -> without.take(2).map { it to other } }
            val (keys, prompt) = ask(question, links = links)
            assertEquals(question, without, keys)
            assertFalse(prompt.contains(GroundedPromptBuilder.LINKED_LABEL))
        }
    }

    @Test
    fun `suggested links report counts right, wrong and missed pairs`() = runBlocking {
        val records = buildRecords()
        val keyById = records.associate { it.raw.id to EvalVault.memories[(it.raw.id - 1).toInt()].key }
        assertTrue(EvalVault.related.flatten().toSet().all { it in keyById.values })
        val suggester = LinkSuggester(records, EvalVault.TODAY)
        // Every pair equally close: what the second sign alone lets through.
        val report = EvalLinks.report(suggester, keyById) { id -> keyById.keys.filter { it != id }.associateWith { 0.8 } }
        File("build/reports/ask-eval").mkdirs()
        File("build/reports/ask-eval/links.md").writeText(report)
        assertTrue(report, report.contains("| 0.70 |") && report.contains("Missed:"))
        // Without meaning scores only codes count, and no two memories of the eval vault share one.
        assertTrue(EvalLinks.report(suggester, keyById) { emptyMap() }.contains("| 0.70 | 0 | 0 | - |"))
    }

    @Test
    fun `follow-ups reach the spending and agenda helpers`() {
        val november = ConversationTurn("Hoeveel heb ik in november bij Albert Heijn uitgegeven?", "€ 31,10 [MEM·001]", listOf(1L))
        val (keys, prompt) = ask("En in december?", november)
        assertEquals(setOf("ah_dec05", "ah_dec16"), keys.take(2).toSet())
        assertTrue(prompt, prompt.contains("46,07") && prompt.contains("in 2026-12"))

        val week = ConversationTurn("Wat staat er deze week op de planning?", "De kerstborrel.")
        val next = ask("En volgende week?", week)
        assertTrue(next.first.toString(), next.first.containsAll(listOf("ns_ticket", "christmas_dinner")))
        assertTrue(next.second.contains("Scheduled events (computed by Kist for 2026-12-21–2026-12-27"))
    }

    @Test
    fun `complete questions are never read as follow-ups`() {
        val earlier = listOf(ConversationTurn("Wat is de code van de fietsenstalling?", "4711"))
        val flagged = AskEvalSet.cases.filter { it.history.isEmpty() && AskConversation.isFollowUp(it.question, earlier) }.map { it.question }
        assertEquals(emptyList<String>(), flagged)
        AskEvalSet.cases.filter { it.history.isNotEmpty() }.forEach { assertTrue(it.question, AskConversation.isFollowUp(it.question, earlier)) }
    }

    // region Stand-in vault

    private val spaces = EvalVault.Space.entries.mapIndexed { i, s -> s to Space(i + 1L, s.code, s.title, s.description, s.colorHex) }.toMap()

    /** The vault as the phone would read it back: ids in list order, towns from the offline index. */
    private fun buildRecords(): List<MemoryRecord> = EvalVault.memories.mapIndexed { index, m ->
        val id = index + 1L
        val known = m.spot?.let { s ->
            EvalVault.knownPlaces.withIndex().firstOrNull { (_, p) ->
                GeoMath.distanceMeters(p.spot.latitude, p.spot.longitude, s.latitude, s.longitude) <= p.radiusMeters
            }
        }
        MemoryRecord(
            raw = RawMemory(
                id = id, code = "MEM·%03d".format(id), kind = m.kind, rawText = m.text, mediaRelPath = null,
                capturedAtIso = m.captured.toString(), capturedDate = m.captured.toLocalDate().toString(),
                capturedTime = m.captured.toLocalTime().toString(), exifLocation = null, mediaName = m.fileName
            ),
            derived = DerivedEnrichment(
                memoryId = id, spaceId = spaces.getValue(m.space).id, ocrText = m.ocrText, summary = m.summary,
                structuredFacts = m.structuredFacts, tags = m.tags, pipelineVersion = 1, modelId = "eval",
                status = EnrichmentStatus.LLM_INDEXED, mediaType = m.mediaType, eventDates = m.eventDates
            ),
            space = spaces.getValue(m.space),
            location = m.spot?.let { MemoryLocation(it.latitude, it.longitude) },
            place = m.spot?.let { s ->
                MemoryPlace(
                    offlineLabel = places.nearest(s.latitude, s.longitude)?.label,
                    knownPlaceId = known?.index?.plus(1L),
                    knownPlaceName = known?.value?.name
                )
            }
        )
    }

    private fun vectorInput(r: MemoryRecord): String = EmbeddingDocument.build(
        EmbeddingDocument.Parts(
            note = r.raw.text, fileName = r.raw.mediaName, caption = r.derived.summary,
            receiptFacts = r.derived.structuredFacts, tags = r.derived.tags, location = PlaceLabels.searchable(r),
            ocrText = r.derived.ocrText
        )
    )

    private class InMemorySource(
        private val records: List<MemoryRecord>,
        private val vectors: Map<Long, FloatArray>,
        private val links: List<Pair<String, String>> = EvalVault.links
    ) : MemorySearchSource {
        private fun text(r: MemoryRecord) = AnswerCheck.fold(
            listOfNotNull(r.raw.text, r.raw.mediaName, r.derived.ocrText, r.derived.summary, r.derived.structuredFacts,
                r.derived.tags.joinToString(" "), PlaceLabels.searchable(r)).joinToString(" ")
        )

        override suspend fun searchFtsIds(query: String, spaceId: Long?, limit: Int): List<Long> {
            val terms = QueryTokenizer.contentTerms(query, minLength = 2).map(AnswerCheck::fold).distinct()
            return records.map { it.raw.id to terms.count { t -> t in text(it) } }
                .filter { it.second > 0 }.sortedByDescending { it.second }.take(limit).map { it.first }
        }

        override suspend fun scoreAllVectors(queryVector: FloatArray, spaceId: Long?, limit: Int): List<RankedHit> =
            records.map { RankedHit(it.raw.id, HybridRanker.cosineSimilarity(queryVector, vectors.getValue(it.raw.id)).toDouble()) }
                .sortedByDescending { it.score }.take(limit)

        override suspend fun getRecordsByIds(ids: List<Long>): List<MemoryRecord> = records.filter { it.raw.id in ids }

        override suspend fun linkedMemoryIds(memoryId: Long): List<Long> {
            val key = EvalVault.memories[(memoryId - 1).toInt()].key
            return links.mapNotNull { (a, b) -> if (a == key) b else if (b == key) a else null }
                .map { other -> EvalVault.memories.indexOfFirst { it.key == other } + 1L }
        }

        override suspend fun listReceipts(spaceId: Long?): List<MemoryRecord> =
            records.filter { it.mediaType == MediaType.RECEIPT }

        override suspend fun listByCapturedDateRange(
            startDateIso: String,
            endDateIso: String,
            spaceId: Long?,
            limit: Int
        ): List<MemoryRecord> = records
            .filter { (spaceId == null || it.space.id == spaceId) && it.raw.capturedDate in startDateIso..endDateIso }
            .sortedWith(compareByDescending<MemoryRecord> { it.raw.capturedDate }.thenByDescending { it.raw.capturedTime })
            .take(limit)

        override suspend fun listEventCandidates(spaceId: Long?): List<MemoryRecord> = records
            .filter { spaceId == null || it.space.id == spaceId }
            .filter {
                it.derived.eventDates.isNotEmpty() ||
                    it.mediaType == MediaType.TICKET ||
                    it.raw.kind == io.github.tebben.kist.core.model.MemoryKind.FACT
            }
    }

    // endregion
}
