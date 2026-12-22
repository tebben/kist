package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.core.model.AskResult
import io.github.tebben.kist.core.model.DateMath
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.GeoMath
import io.github.tebben.kist.core.model.HybridRanker
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.RankedHit
import java.time.LocalDate
import java.time.LocalTime

/** Observable stages of one Ask request, surfaced live in the Ask UI. */
sealed interface AskProgress {
    data object Retrieving : AskProgress
    data class LoadingModel(val modelId: String) : AskProgress
    data class Generating(val modelId: String) : AskProgress
}

/** Read-only retrieval contract implemented by `:core:data` and test doubles. */
interface MemorySearchSource {
    suspend fun searchFtsIds(query: String, spaceId: Long?, limit: Int): List<Long>
    suspend fun scoreAllVectors(queryVector: FloatArray, spaceId: Long?, limit: Int): List<RankedHit>

    /**
     * Photos whose own image vector matches [queryVector] (ADR 0016), already thinned by [PhotoHitFilter].
     * Empty unless the active embedder reads images.
     */
    suspend fun scoreImageVectors(queryVector: FloatArray, spaceId: Long?): List<RankedHit> = emptyList()
    suspend fun getRecordsByIds(ids: List<Long>): List<MemoryRecord>

    /** Every memory whose effective type is receipt, for exact spending sums ([SpendingAnalyzer]). */
    suspend fun listReceipts(spaceId: Long?): List<MemoryRecord> = emptyList()

    /**
     * Memories whose effective captured date (respecting user date overlays) falls in
     * [startDateIso]..[endDateIso] inclusive, newest first.
     */
    suspend fun listByCapturedDateRange(
        startDateIso: String,
        endDateIso: String,
        spaceId: Long?,
        limit: Int
    ): List<MemoryRecord> = emptyList()

    /** Memories that may resolve to dated events via [EventResolver]. */
    suspend fun listEventCandidates(spaceId: Long?): List<MemoryRecord> = emptyList()

    /**
     * The place a query names ("near Den Haag") and the memories around it, closest first, or `null` when the
     * query names no place the user has memories near ([NearbyPlaceSearch]). Used as a ranking boost only.
     */
    suspend fun nearbyMatch(query: String, spaceId: Long?): NearbyMatch? = null

    /** Memories the user linked to [memoryId] (ADR 0028), in no particular order. */
    suspend fun linkedMemoryIds(memoryId: Long): List<Long> = emptyList()
}

/**
 * Deterministic hybrid retrieval and answer pipeline:
 * 1. Runs lexical FTS5 + dense vector similarity in parallel -> RRF fusion.
 * 2. Computes deterministic calendar/age hints via [DateMath] and exact spending sums via [SpendingAnalyzer].
 * 3. Generates grounded reply citing `[MEM·XXX]` via [LlmEngine] (or extractive fallback).
 */
class HybridRecallPipeline(
    private val searchSource: MemorySearchSource,
    private val embeddingEngine: EmbeddingEngine,
    private val llmEngine: LlmEngine,
    private val resolveMediaPath: (String?) -> String? = { null }
) {

    suspend fun ask(
        question: String,
        today: LocalDate,
        spaceId: Long? = null,
        topK: Int = 5,
        /** Earlier turns of the active conversation, oldest first; empty for a fresh conversation. */
        history: List<ConversationTurn> = emptyList(),
        /** Local time of the question for the prompt's "Today" line; null leaves the time out. */
        now: LocalTime? = null,
        onProgress: (AskProgress) -> Unit = {},
        onPartialAnswer: (String) -> Unit = {},
        /** The memories that go into the prompt, best first, once retrieval is done (the Ask eval scores these). */
        onCandidates: (List<MemoryRecord>) -> Unit = {}
    ): AskResult {
        val trimmed = question.trim()
        require(trimmed.isNotEmpty()) { "Question cannot be empty" }

        onProgress(AskProgress.Retrieving)
        // A follow-up searches with the previous question's words too and keeps the memories it cited.
        val fullQuestion = AskConversation.fullQuestion(trimmed, history)
        val routingQuestion = AskConversation.routingQuestion(trimmed, history)
        val carriedIds = AskConversation.carriedMemoryIds(trimmed, history)
        val carried = if (carriedIds.isEmpty()) emptyList() else searchSource.getRecordsByIds(carriedIds)
            .filter { spaceId == null || it.space.id == spaceId }
        val retrieval = retrieve(fullQuestion, spaceId, topK, today)
        // The memories of the previous answer never take every place: the follow-up may need others.
        val retrieved = (carried.take(unreserved(topK)) + retrieval.records + carried).distinctBy { it.raw.id }
        val spending = SpendingAnalyzer.parse(routingQuestion, today)?.let { q ->
            SpendingAnalyzer.summarize(q, searchSource.listReceipts(spaceId).flatMap(SpendingAnalyzer::fromRecord))
        }
        val temporal = if (spending == null) {
            TemporalQueryRouter.resolve(
                question = routingQuestion,
                today = today,
                spaceId = spaceId,
                searchSource = searchSource,
                fallbackCandidates = retrieved,
                maxRecords = topK
            )
        } else {
            null
        }
        // Spending answers lead with a few of the summed receipts; temporal answers lead with matching events/window rows.
        val spendRecords = spending?.receipts.orEmpty().map { it.record }
        val temporalRecords = temporal?.records.orEmpty()
        val lead = spendRecords.take(SPENDING_PROMPT_RECORDS) + temporalRecords
        // Agenda and spending records join the search hits; only a question that is nothing but an agenda or a
        // "what did I save" question may fill every place.
        val leadPlaces = if (temporal?.isWholeQuestion == true) topK else unreserved(topK)
        val found = (lead.take(leadPlaces) + retrieved + lead)
            .distinctBy { it.raw.id }
            .take(topK)
        // A period, agenda or spending question asks for a bounded set; a link would add something from outside it.
        val linked = if (spending == null && temporal == null && retrieval.periods.isEmpty()) {
            linkedRecord(found, retrieval, spaceId, topK)
        } else {
            null
        }
        val candidates = if (linked == null) found else found.take(topK - 1) + linked.record
        onCandidates(candidates)
        if (candidates.isEmpty() && spending == null) {
            return AskResult(
                question = trimmed,
                answer = "No matching memories found in your local archive.",
                citations = emptyList(),
                usedDateMath = false,
                usedModelId = llmEngine.modelId
            )
        }

        val birthdayHints = computeDateHints(routingQuestion, today, candidates)
        // The agenda and spending hints already name the period they computed.
        val periodHint = if (spending == null && temporal == null) periodHint(retrieval.periods, today) else null
        val dateHints = listOfNotNull(periodHint) + birthdayHints +
            eventDateHints(routingQuestion, today, candidates) +
            spending?.let(SpendingAnalyzer::hintLines).orEmpty() +
            temporal?.hints.orEmpty()
        // "Volker" in the question, "Völker" in the records: search folds accents, a small model does not link them.
        val promptQuestion = NameSpellingGuard.alignAccents(trimmed, nameSources(trimmed, candidates).drop(1))
        val promptHints = dateHints + nearbyHints(retrieval.nearby, candidates)
        val matched = candidates.mapNotNull { rec ->
            MatchedFile.of(rec, fullQuestion, retrieval.photoHits[rec.raw.id])?.let { rec.raw.id to it }
        }.toMap()
        val visualAttachment = VisualAskSelector.select(
            question = trimmed,
            candidates = candidates,
            imageHitIds = retrieval.photoHits.keys,
            hasSpendingSummary = spending != null,
            resolveMediaPath = resolveMediaPath,
            matched = matched
        )
        val prompt = GroundedPromptBuilder.buildPrompt(
            question = promptQuestion,
            today = today,
            candidates = candidates,
            dateHints = promptHints,
            history = history,
            now = now,
            attachedImageCode = visualAttachment?.record?.raw?.code,
            attachedPhoto = visualAttachment?.photo,
            matchedFiles = matched,
            linkedTo = linked?.let { mapOf(it.record.raw.id to it.partner.raw.code) }.orEmpty(),
            passageQuery = NameSpellingGuard.alignAccents(fullQuestion, nameSources(fullQuestion, candidates).drop(1))
        )
        if (!llmEngine.isWarm) {
            onProgress(AskProgress.LoadingModel(llmEngine.targetModelId))
            llmEngine.warmUp()
        }
        onProgress(AskProgress.Generating(llmEngine.modelId))
        val generated = if (llmEngine.isReady) {
            // Streamed so the answer appears as it is written instead of after the last token.
            val streamed = llmEngine.generateInteractive(
                prompt = prompt,
                maxTokens = ANSWER_MAX_TOKENS,
                imagePaths = listOfNotNull(visualAttachment?.imagePath),
                systemPrompt = GroundedPromptBuilder.systemPrompt()
            ) { partial ->
                onPartialAnswer(CitationParser.normalize(LlmEnrichmentParser.cleanModelText(partial)))
            }
            val cleaned = CitationParser.normalize(LlmEnrichmentParser.cleanModelText(streamed))
            NameSpellingGuard.restore(cleaned, nameSources(trimmed, candidates))
        } else {
            ""
        }
        val rawAnswer = generated.ifBlank {
            spending?.let(SpendingAnalyzer::extractiveAnswer) ?: extractiveFallback(trimmed, candidates.first(), birthdayHints, today)
        }

        val finalAnswer = rawAnswer.trim()
        val citations = CitationParser.resolveCitations(
            finalAnswer,
            (candidates + spendRecords + temporal?.hinted.orEmpty()).distinctBy { it.raw.id }
        )

        return AskResult(
            question = trimmed,
            answer = finalAnswer,
            citations = citations,
            usedDateMath = dateHints.isNotEmpty(),
            usedModelId = llmEngine.modelId
        )
    }

    suspend fun retrieveTopCandidates(
        query: String,
        spaceId: Long?,
        topK: Int,
        /** Anchor for days and periods in [query]; `null` searches on words and meaning alone. */
        today: LocalDate? = null
    ): List<MemoryRecord> = retrieve(query, spaceId, topK, today).records

    /** Places a carried or routed list may lead with; the rest stays for the best search hits. */
    private fun unreserved(topK: Int): Int = (topK - RESERVED_SEARCH_RECORDS).coerceAtLeast(1)

    private class Retrieval(
        val records: List<MemoryRecord>,
        val nearby: NearbyMatch?,
        /** The photo that matched best, by the id of its memory. */
        val photoHits: Map<Long, Long?>,
        val periods: List<DateWindow>,
        val queryVector: FloatArray,
        /** Every hit, best first, including those that did not get a place. */
        val ranking: List<Long>
    )

    private class LinkedRecord(val record: MemoryRecord, /** The hit it is linked to. */ val partner: MemoryRecord)

    /**
     * The memory the user linked to one of the best [LINK_SOURCES] of [found] that fits the question best, unless it
     * already has a place (ADR 0028). It takes the last place, so a link never grows the prompt; links of links are
     * not followed.
     */
    private suspend fun linkedRecord(found: List<MemoryRecord>, retrieval: Retrieval, spaceId: Long?, topK: Int): LinkedRecord? {
        if (topK <= LINK_SOURCES) return null
        val present = found.map { it.raw.id }.toSet()
        val partners = LinkedHashMap<Long, MemoryRecord>()
        for (hit in found.take(LINK_SOURCES)) {
            searchSource.linkedMemoryIds(hit.raw.id).filter { it !in present }.forEach { partners.putIfAbsent(it, hit) }
        }
        if (partners.isEmpty()) return null
        val usable = AskConversation.withoutSavedAnswers(searchSource.getRecordsByIds(partners.keys.toList()), searchSource)
            .filter { spaceId == null || it.space.id == spaceId }
        val best = if (usable.size < 2) usable.firstOrNull() else {
            // Linked memories often share no word with the question, so those without a rank go by meaning.
            val scored = searchSource.scoreAllVectors(retrieval.queryVector, spaceId, limit = ALL_VECTOR_HITS)
                .sortedByDescending { it.score }.map { it.memoryId }
            val order = (retrieval.ranking + scored).distinct().withIndex().associate { (index, id) -> id to index }
            usable.minByOrNull { order[it.raw.id] ?: Int.MAX_VALUE }
        }
        return best?.let { LinkedRecord(it, partners.getValue(it.raw.id)) }
    }

    private suspend fun retrieve(query: String, spaceId: Long?, topK: Int, today: LocalDate?): Retrieval {
        val queryVec = embeddingEngine.embedQuery(query)
        // "Vrijdag" or "in december" can be behind or ahead of today; memories from either count.
        val periods = if (today == null) emptyList() else listOfNotNull(
            PeriodParser.parse(query, today),
            PeriodParser.parse(query, today, preferFuture = true)
        ).distinct()
        val ftsIds = searchSource.searchFtsIds(query, spaceId, limit = topK * 3)
        val scored = searchSource.scoreAllVectors(queryVec, spaceId, limit = if (periods.isEmpty()) topK * 3 else ALL_VECTOR_HITS)
            .sortedByDescending { it.score }
        val vectorHits = scored.take(topK * 3)
        val imageHits = searchSource.scoreImageVectors(queryVec, spaceId)
        val photoHits = imageHits.associate { it.memoryId to it.fileId }
        val nearby = searchSource.nearbyMatch(query, spaceId)
        val periodIds = if (today == null || periods.isEmpty()) emptyList() else {
            val relevance = HybridRanker.fuseReciprocalRank(ftsIds, scored, imageHits = imageHits).map { it.memoryId }
            val matches = HybridRanker.fuseReciprocalRank(ftsIds, vectorHits, imageHits = imageHits).map { it.memoryId }
            periodIds(periods, relevance, matches, spaceId, today).take(topK * 3)
        }
        val ranked = HybridRanker.fuseReciprocalRank(
            ftsIds,
            vectorHits,
            imageHits = imageHits,
            nearbyIds = nearby?.memoryIds?.take(topK * 3).orEmpty(),
            nearbyWeight = NearbyPlaceSearch.FUSION_WEIGHT,
            periodIds = periodIds,
            periodWeight = PERIOD_FUSION_WEIGHT
        ).map { it.memoryId }
        if (ranked.isEmpty()) return Retrieval(emptyList(), nearby, photoHits, periods, queryVec, ranked)
        val found = AskConversation.withoutSavedAnswers(searchSource.getRecordsByIds(ranked), searchSource).associateBy { it.raw.id }
        val usable = ranked.filter { it in found }
        // The best memories of the period always get in; the other places go by rank, so a memory that matches the
        // question well is still found when the user has the day wrong.
        val ofPeriod = periodIds.filter { it in found }.take(unreserved(topK)).toSet()
        val others = usable.filter { it !in ofPeriod }.take(topK - ofPeriod.size)
        val records = usable.filter { it in ofPeriod || it in others }.mapNotNull { found[it] }
        return Retrieval(records, nearby, photoHits, periods, queryVec, ranked)
    }

    /**
     * Memories from [periods], by the day they were captured or a date they name, most relevant to the question first.
     * For a few days that is all of them: "what did I do on 5 december?" shares no word with that day's notes. A
     * longer period holds too much for that, so there only memories among [matches] on words or meaning count.
     */
    private suspend fun periodIds(
        periods: List<DateWindow>,
        relevance: List<Long>,
        matches: List<Long>,
        spaceId: Long?,
        today: LocalDate
    ): List<Long> {
        val (short, long) = periods.partition { it.days <= SHORT_PERIOD_DAYS }
        val inPeriod = mutableSetOf<Long>()
        if (short.isNotEmpty()) {
            short.forEach { period ->
                searchSource.listByCapturedDateRange(period.start.toString(), period.endInclusive.toString(), spaceId, PERIOD_RECORDS)
                    .mapTo(inPeriod) { it.raw.id }
            }
            searchSource.listEventCandidates(spaceId)
                .filter { rec -> short.any { isDatedIn(rec, it, today) } }
                .mapTo(inPeriod) { it.raw.id }
        }
        if (long.isNotEmpty() && matches.isNotEmpty()) {
            searchSource.getRecordsByIds(matches)
                .filter { rec -> long.any { isCapturedIn(rec, it) || isDatedIn(rec, it, today) } }
                .mapTo(inPeriod) { it.raw.id }
        }
        val rank = relevance.withIndex().associate { (index, id) -> id to index }
        return inPeriod.sortedBy { rank[it] ?: Int.MAX_VALUE }
    }

    private fun isCapturedIn(rec: MemoryRecord, period: DateWindow): Boolean =
        runCatching { LocalDate.parse(rec.raw.capturedDate) }.getOrNull()?.let { it in period } == true

    /** Whether [rec] names a day in [period], or its event runs through it. */
    private fun isDatedIn(rec: MemoryRecord, period: DateWindow, today: LocalDate): Boolean {
        val event = EventResolver.resolve(rec, today)
        if (event != null && !event.lastDate.isBefore(period.start) && !event.start.date.isAfter(period.endInclusive)) return true
        return rec.derived.eventDates.any { it.date in period }
    }

    /**
     * The dates "last weekend" or "vorige maand" stand for, so the model need not count back itself. Left out when
     * the period can be read as past or future.
     */
    private fun periodHint(periods: List<DateWindow>, today: LocalDate): String? {
        val period = periods.singleOrNull() ?: return null
        val label = if (period.days == 1L) GroundedPromptBuilder.describeDate(EventDate(period.start), today) else period.label
        return "The period the question names: $label"
    }

    /**
     * "Saved 5,6 km from The Hague" for records near the place the question named, so a small model links a
     * memory labelled Leidschendam or Rijswijk to a question about Den Haag. Records without GPS get no line.
     */
    private fun nearbyHints(nearby: NearbyMatch?, candidates: List<MemoryRecord>): List<String> {
        nearby ?: return emptyList()
        return candidates.mapNotNull { rec ->
            nearby.distances[rec.raw.id]?.let { meters ->
                "[${rec.raw.code}] saved ${GeoMath.formatDistance(meters).lowercase()} from ${nearby.placeName}"
            }
        }
    }

    private fun computeDateHints(
        question: String,
        today: LocalDate,
        candidates: List<MemoryRecord>
    ): List<String> {
        if (!BirthDates.isAskedFor(question)) return emptyList()

        val hints = mutableListOf<String>()
        for (rec in candidates) {
            // The user's words plus what was read off the media; the capture date is not a birth date.
            val combined = listOfNotNull(rec.raw.text, rec.derived.ocrText, rec.derived.structuredFacts).joinToString("\n")
            for (date in BirthDates.findIn(combined, today)) {
                val calc = DateMath.calculateNextBirthday(date, today)
                hints += "[${rec.raw.code}] birth_date=$date -> next_birthday=${calc.nextBirthday}, turning_age=${calc.turningAge}"
            }
        }
        return hints
    }

    /**
     * For "when" questions, the dates named in the top records (a ticket's "Vr 18 sep 2026 16:30") next to
     * their save date, so the model answers with the event date instead of the day the PDF was shared, or
     * instead of saying it does not know.
     */
    private fun eventDateHints(
        question: String,
        today: LocalDate,
        candidates: List<MemoryRecord>
    ): List<String> {
        if (!TimeQuestion.isAboutTime(question)) return emptyList()
        return candidates.filter { GroundedPromptBuilder.datesFor(it, today).isNotEmpty() }
            .take(EVENT_HINT_RECORDS)
            .map { rec ->
                val dates = GroundedPromptBuilder.datesFor(rec, today).take(GroundedPromptBuilder.MAX_DATES_PER_RECORD)
                    .joinToString(", ") { GroundedPromptBuilder.describeDate(it, today) }
                "[${rec.raw.code}] date named in the record: $dates; saved in Kist on ${rec.raw.capturedDate}"
            }
    }

    /** Text the user wrote or Kist read off the media; model summaries are left out, they may hold the misspelling. */
    private fun nameSources(question: String, candidates: List<MemoryRecord>): List<String?> =
        listOf(question) + candidates.flatMap { rec ->
            listOf(rec.raw.text, rec.raw.mediaName, PlaceLabels.display(rec), rec.derived.ocrText, rec.derived.structuredFacts)
        }

    private fun extractiveFallback(question: String, top: MemoryRecord, birthdayHints: List<String>, today: LocalDate): String {
        if (birthdayHints.isNotEmpty()) {
            return "${top.raw.text} (${birthdayHints.first()}) [${top.raw.code}]"
        }
        val detail = top.derived.summary?.takeIf { it.isNotBlank() } ?: top.raw.text
        // A date the record names (the concert, the appointment) answers "when" better than the save date.
        val eventOrSaved = GroundedPromptBuilder.datesFor(top, today).firstOrNull()?.label ?: top.raw.capturedDate
        val date = if (TimeQuestion.shouldAddCaptureDate(question, detail)) " ($eventOrSaved)" else ""
        return "$detail$date [${top.raw.code}]"
    }

    private companion object {
        const val ANSWER_MAX_TOKENS = 256
        const val SPENDING_PROMPT_RECORDS = 3
        const val EVENT_HINT_RECORDS = 3

        /** Places in the prompt the best search hits keep when agenda or spending records lead. */
        const val RESERVED_SEARCH_RECORDS = 2

        /** Two weeks: up to here every memory of the period counts, not only those that match the question. */
        const val SHORT_PERIOD_DAYS = 14L
        const val PERIOD_RECORDS = 200

        /** Enough meaning scores to order a whole period, or the links of a memory, by relevance. */
        const val ALL_VECTOR_HITS = 500

        /** Only links of the best hits count: lower hits are often not what the question is about. */
        const val LINK_SOURCES = 2

        /** As strong as a match on words and meaning together, since the question names the period outright. */
        const val PERIOD_FUSION_WEIGHT = 2.0
    }
}
