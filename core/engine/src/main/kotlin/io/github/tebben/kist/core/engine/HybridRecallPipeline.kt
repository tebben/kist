package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.core.model.AskResult
import io.github.tebben.kist.core.model.DateMath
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
        val carriedIds = AskConversation.carriedMemoryIds(trimmed, history)
        val carried = if (carriedIds.isEmpty()) emptyList() else searchSource.getRecordsByIds(carriedIds)
            .filter { spaceId == null || it.space.id == spaceId }
        val retrieval = retrieve(AskConversation.retrievalQuery(trimmed, history), spaceId, topK)
        val retrieved = (carried + retrieval.records).distinctBy { it.raw.id }
        val spending = SpendingAnalyzer.parse(trimmed, today)?.let { q ->
            SpendingAnalyzer.summarize(q, searchSource.listReceipts(spaceId).mapNotNull(SpendingAnalyzer::fromRecord))
        }
        val temporal = if (spending == null) {
            TemporalQueryRouter.resolve(
                question = trimmed,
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
        val candidates = (spendRecords.take(SPENDING_PROMPT_RECORDS) + temporalRecords + retrieved)
            .distinctBy { it.raw.id }
            .take(topK)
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

        val birthdayHints = computeDateHints(trimmed, today, candidates)
        val dateHints = birthdayHints +
            eventDateHints(trimmed, today, candidates) +
            spending?.let(SpendingAnalyzer::hintLines).orEmpty() +
            temporal?.hints.orEmpty()
        // "Volker" in the question, "Völker" in the records: search folds accents, a small model does not link them.
        val promptQuestion = NameSpellingGuard.alignAccents(trimmed, nameSources(trimmed, candidates).drop(1))
        val promptHints = dateHints + nearbyHints(retrieval.nearby, candidates)
        val visualAttachment = VisualAskSelector.select(
            question = trimmed,
            candidates = candidates,
            imageHitIds = retrieval.imageHitIds,
            hasSpendingSummary = spending != null,
            resolveMediaPath = resolveMediaPath
        )
        val prompt = GroundedPromptBuilder.buildPrompt(
            question = promptQuestion,
            today = today,
            candidates = candidates,
            dateHints = promptHints,
            history = history,
            now = now,
            attachedImageCode = visualAttachment?.record?.raw?.code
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
                onPartialAnswer(LlmEnrichmentParser.cleanModelText(partial))
            }
            val cleaned = LlmEnrichmentParser.cleanModelText(streamed)
            NameSpellingGuard.restore(cleaned, nameSources(trimmed, candidates))
        } else {
            ""
        }
        val rawAnswer = generated.ifBlank {
            spending?.let(SpendingAnalyzer::extractiveAnswer) ?: extractiveFallback(trimmed, candidates.first(), birthdayHints)
        }

        val finalAnswer = candidates.firstOrNull()?.let { ensureCitationPresent(rawAnswer, it) } ?: rawAnswer.trim()
        val uncitedRefusal = CitationParser.extractCitedIds(finalAnswer).isEmpty() && RefusalDetector.isRefusal(finalAnswer)
        val citations = if (uncitedRefusal) {
            emptyList()
        } else {
            CitationParser.resolveCitations(
                finalAnswer,
                (candidates + spendRecords + temporalRecords).distinctBy { it.raw.id }
            )
        }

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
        topK: Int
    ): List<MemoryRecord> = retrieve(query, spaceId, topK).records

    private class Retrieval(
        val records: List<MemoryRecord>,
        val nearby: NearbyMatch?,
        val imageHitIds: Set<Long>
    )

    private suspend fun retrieve(query: String, spaceId: Long?, topK: Int): Retrieval {
        val queryVec = embeddingEngine.embedQuery(query)
        val ftsIds = searchSource.searchFtsIds(query, spaceId, limit = topK * 3)
        val vectorHits = searchSource.scoreAllVectors(queryVec, spaceId, limit = topK * 3)
        val imageHits = searchSource.scoreImageVectors(queryVec, spaceId)
        val imageHitIds = imageHits.map { it.memoryId }.toSet()
        val nearby = searchSource.nearbyMatch(query, spaceId)
        val fusedIds = HybridRanker.fuseReciprocalRank(
            ftsIds,
            vectorHits,
            imageHits = imageHits,
            nearbyIds = nearby?.memoryIds?.take(topK * 3).orEmpty(),
            nearbyWeight = NearbyPlaceSearch.FUSION_WEIGHT
        )
            .take(topK)
            .map { it.memoryId }

        if (fusedIds.isEmpty()) return Retrieval(emptyList(), nearby, imageHitIds)
        val fetched = searchSource.getRecordsByIds(fusedIds).associateBy { it.raw.id }
        return Retrieval(fusedIds.mapNotNull { fetched[it] }, nearby, imageHitIds)
    }

    /**
     * "Saved 4,2 km from 's-Gravenhage" for records near the place the question named, so a small model links a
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
        val qLower = question.lowercase()
        val asksBirthdayOrAge = listOf("birthday", "born", "age", "how old", "verjaardag", "oud")
            .any { it in qLower }
        if (!asksBirthdayOrAge) return emptyList()

        val hints = mutableListOf<String>()
        for (rec in candidates) {
            // The user's words plus what was read off the media; the capture date is not a birth date.
            val combined = listOfNotNull(rec.raw.text, rec.derived.ocrText, rec.derived.structuredFacts).joinToString(" ")
            for (date in DateMath.extractIsoDates(combined)) {
                if (!date.isAfter(today) && date.year < today.year - 1) {
                    val calc = DateMath.calculateNextBirthday(date, today)
                    hints += "[${rec.raw.code}] birth_date=$date -> next_birthday=${calc.nextBirthday}, turning_age=${calc.turningAge}"
                }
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
        return candidates.filter { GroundedPromptBuilder.datesFor(it).isNotEmpty() }
            .take(EVENT_HINT_RECORDS)
            .map { rec ->
                val dates = GroundedPromptBuilder.datesFor(rec).take(GroundedPromptBuilder.MAX_DATES_PER_RECORD)
                    .joinToString(", ") { GroundedPromptBuilder.describeDate(it, today) }
                "[${rec.raw.code}] date named in the record: $dates; saved in Kist on ${rec.raw.capturedDate}"
            }
    }

    /** Text the user wrote or Kist read off the media; model summaries are left out, they may hold the misspelling. */
    private fun nameSources(question: String, candidates: List<MemoryRecord>): List<String?> =
        listOf(question) + candidates.flatMap { rec ->
            listOf(rec.raw.text, rec.raw.mediaName, PlaceLabels.display(rec), rec.derived.ocrText, rec.derived.structuredFacts)
        }

    private fun extractiveFallback(question: String, top: MemoryRecord, birthdayHints: List<String>): String {
        if (birthdayHints.isNotEmpty()) {
            return "${top.raw.text} (${birthdayHints.first()}) [${top.raw.code}]"
        }
        val detail = top.derived.summary?.takeIf { it.isNotBlank() } ?: top.raw.text
        // A date the record names (the concert, the appointment) answers "when" better than the save date.
        val eventOrSaved = GroundedPromptBuilder.datesFor(top).firstOrNull()?.label ?: top.raw.capturedDate
        val date = if (TimeQuestion.shouldAddCaptureDate(question, detail)) " ($eventOrSaved)" else ""
        return "$detail$date [${top.raw.code}]"
    }

    private fun ensureCitationPresent(answer: String, fallbackTop: MemoryRecord): String {
        val trimmed = answer.trim()
        if (CitationParser.extractCitedIds(trimmed).isNotEmpty()) return trimmed
        if (RefusalDetector.isRefusal(trimmed)) return trimmed
        return "$trimmed [${fallbackTop.raw.code}]"
    }

    private companion object {
        const val ANSWER_MAX_TOKENS = 256
        const val SPENDING_PROMPT_RECORDS = 3
        const val EVENT_HINT_RECORDS = 3
    }
}
