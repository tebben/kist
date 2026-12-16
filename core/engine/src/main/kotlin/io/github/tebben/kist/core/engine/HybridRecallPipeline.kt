package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.AskResult
import io.github.tebben.kist.core.model.DateMath
import io.github.tebben.kist.core.model.HybridRanker
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.RankedHit
import java.time.LocalDate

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
    suspend fun getRecordsByIds(ids: List<Long>): List<MemoryRecord>
}

/**
 * Deterministic hybrid retrieval and answer pipeline:
 * 1. Runs lexical FTS5 + dense vector similarity in parallel -> RRF fusion.
 * 2. Computes deterministic calendar/age hints via [DateMath].
 * 3. Generates grounded reply citing `[MEM·XXX]` via [LlmEngine] (or extractive fallback).
 */
class HybridRecallPipeline(
    private val searchSource: MemorySearchSource,
    private val embeddingEngine: EmbeddingEngine,
    private val llmEngine: LlmEngine
) {

    suspend fun ask(
        question: String,
        today: LocalDate,
        spaceId: Long? = null,
        topK: Int = 5,
        onProgress: (AskProgress) -> Unit = {}
    ): AskResult {
        val trimmed = question.trim()
        require(trimmed.isNotEmpty()) { "Question cannot be empty" }

        onProgress(AskProgress.Retrieving)
        val candidates = retrieveTopCandidates(trimmed, spaceId, topK)
        if (candidates.isEmpty()) {
            return AskResult(
                question = trimmed,
                answer = "No matching memories found in your local archive.",
                citations = emptyList(),
                usedDateMath = false,
                usedModelId = llmEngine.modelId
            )
        }

        val dateHints = computeDateHints(trimmed, today, candidates)
        val prompt = GroundedPromptBuilder.buildPrompt(trimmed, today, candidates, dateHints)
        if (!llmEngine.isWarm) {
            onProgress(AskProgress.LoadingModel(llmEngine.targetModelId))
            llmEngine.warmUp()
        }
        onProgress(AskProgress.Generating(llmEngine.modelId))
        val generated = if (llmEngine.isReady) {
            LlmEnrichmentParser.cleanModelText(llmEngine.generate(prompt, maxTokens = ANSWER_MAX_TOKENS))
        } else {
            ""
        }
        val rawAnswer = generated.ifBlank { extractiveFallback(candidates.first(), dateHints) }

        val finalAnswer = ensureCitationPresent(rawAnswer, candidates.first())
        val citations = CitationParser.resolveCitations(finalAnswer, candidates)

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
    ): List<MemoryRecord> {
        val queryVec = embeddingEngine.embedQuery(query)
        val ftsIds = searchSource.searchFtsIds(query, spaceId, limit = topK * 3)
        val vectorHits = searchSource.scoreAllVectors(queryVec, spaceId, limit = topK * 3)
        val fusedIds = HybridRanker.fuseReciprocalRank(ftsIds, vectorHits)
            .take(topK)
            .map { it.memoryId }

        if (fusedIds.isEmpty()) return emptyList()
        val fetched = searchSource.getRecordsByIds(fusedIds).associateBy { it.raw.id }
        return fusedIds.mapNotNull { fetched[it] }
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
            val combined = "${rec.raw.rawText} ${rec.derived.structuredFacts.orEmpty()}"
            for (date in DateMath.extractIsoDates(combined)) {
                if (!date.isAfter(today) && date.year < today.year - 1) {
                    val calc = DateMath.calculateNextBirthday(date, today)
                    hints += "[${rec.raw.code}] birth_date=$date -> next_birthday=${calc.nextBirthday}, turning_age=${calc.turningAge}"
                }
            }
        }
        return hints
    }

    private fun extractiveFallback(top: MemoryRecord, dateHints: List<String>): String {
        if (dateHints.isNotEmpty()) {
            return "${top.raw.rawText} (${dateHints.first()}) [${top.raw.code}]"
        }
        val detail = top.derived.summary?.takeIf { it.isNotBlank() } ?: top.raw.rawText
        return "$detail (${top.raw.capturedDate}) [${top.raw.code}]"
    }

    private fun ensureCitationPresent(answer: String, fallbackTop: MemoryRecord): String =
        if (CitationParser.extractCitedIds(answer).isNotEmpty()) {
            answer.trim()
        } else {
            "${answer.trim()} [${fallbackTop.raw.code}]"
        }

    private companion object {
        const val ANSWER_MAX_TOKENS = 256
    }
}
