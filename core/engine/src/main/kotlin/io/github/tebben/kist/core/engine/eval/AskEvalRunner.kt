package io.github.tebben.kist.core.engine.eval

import io.github.tebben.kist.core.engine.ConversationTurn
import io.github.tebben.kist.core.engine.HybridRecallPipeline
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.LocalTime

/** Outcome of one [AskEvalCase]. Keys, not database ids, so results from two vault builds compare. */
data class AskEvalCaseResult(
    val id: String,
    val language: String,
    val category: EvalCategory,
    val question: String,
    val expected: List<String>,
    /** Vault keys of the memories that went into the prompt, best first. */
    val candidates: List<String>,
    /** Vault keys the answer cited. */
    val cited: List<String>,
    val answer: String,
    /** Labels of the [AnswerCheck]s that failed; empty when the answer is correct. */
    val failedChecks: List<String>,
    val retrievalMs: Long,
    /** Time to the first streamed answer text, or -1 when the model did not stream (fallback answer). */
    val firstTokenMs: Long,
    val totalMs: Long,
    val error: String? = null
) {
    /** 1-based rank of the first expected memory among the prompt memories; 0 when none made it. */
    val rank: Int get() = candidates.indexOfFirst { it in expected } + 1

    /** Share of the expected memories that went into the prompt (1.0 for questions with nothing expected). */
    val recall: Double
        get() = if (expected.isEmpty()) 1.0 else expected.count { it in candidates }.toDouble() / expected.size

    val retrievalHit: Boolean get() = expected.isEmpty() || rank > 0
    val citedExpected: Boolean get() = expected.isEmpty() || cited.any { it in expected }
    val answerCorrect: Boolean get() = error == null && failedChecks.isEmpty()

    /** The headline number: right memory in the prompt and a correct answer. */
    val passed: Boolean get() = retrievalHit && answerCorrect
}

/** Models and timings around one eval run, for the report header. */
data class AskEvalRunInfo(
    val label: String,
    val startedAt: String,
    val device: String,
    val appVersion: String,
    val embeddingModel: String,
    val answerModel: String,
    val embeddingLoadMs: Long,
    val answerLoadMs: Long,
    val vaultSize: Int,
    val vaultBuildMs: Long
)

/**
 * Runs [AskEvalSet] questions through a real [HybridRecallPipeline] and scores them. Pure Kotlin: the phone
 * wires it to the real models (`DebugEvalRunner`), the JVM test to stand-ins.
 */
class AskEvalRunner(
    private val pipeline: HybridRecallPipeline,
    /** Vault key for a database memory id. */
    private val keyOf: (Long) -> String?,
    private val today: LocalDate = EvalVault.TODAY,
    private val now: LocalTime = EvalVault.NOW,
    private val nanoTime: () -> Long = System::nanoTime
) {

    suspend fun run(
        cases: List<AskEvalCase> = AskEvalSet.cases,
        onCaseDone: (index: Int, total: Int, result: AskEvalCaseResult) -> Unit = { _, _, _ -> }
    ): List<AskEvalCaseResult> = cases.mapIndexed { index, case ->
        runCase(case).also { onCaseDone(index + 1, cases.size, it) }
    }

    suspend fun runCase(case: AskEvalCase): AskEvalCaseResult {
        var candidates = emptyList<String>()
        var retrievalMs = 0L
        var firstTokenMs = -1L
        var start = 0L
        return try {
            val history = buildHistory(case.history)
            start = nanoTime()
            val result = pipeline.ask(
                question = case.question,
                today = today,
                history = history,
                now = now,
                onCandidates = { records ->
                    retrievalMs = millisSince(start)
                    candidates = records.map { keyOf(it.raw.id) ?: it.raw.code }
                },
                onPartialAnswer = { partial ->
                    if (firstTokenMs < 0 && partial.isNotBlank()) firstTokenMs = millisSince(start)
                }
            )
            val total = millisSince(start)
            AskEvalCaseResult(
                id = case.id,
                language = case.language,
                category = case.category,
                question = case.question,
                expected = case.expected,
                candidates = candidates,
                cited = result.citations.map { keyOf(it.memoryId) ?: it.memoryCode },
                answer = result.answer,
                failedChecks = case.checks.filterNot { it.passes(result.answer) }.map { it.label },
                retrievalMs = retrievalMs,
                firstTokenMs = firstTokenMs,
                totalMs = total
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AskEvalCaseResult(
                id = case.id, language = case.language, category = case.category, question = case.question,
                expected = case.expected, candidates = candidates, cited = emptyList(), answer = "",
                failedChecks = case.checks.map { it.label }, retrievalMs = retrievalMs, firstTokenMs = firstTokenMs,
                totalMs = if (start == 0L) 0 else millisSince(start), error = "${e::class.simpleName}: ${e.message}"
            )
        }
    }

    /** Asks the earlier questions of a follow-up for real, so the follow-up gets the turns the app would have. */
    private suspend fun buildHistory(questions: List<String>): List<ConversationTurn> {
        val turns = mutableListOf<ConversationTurn>()
        for (q in questions) {
            val r = pipeline.ask(question = q, today = today, history = turns.toList(), now = now)
            turns += ConversationTurn(r.question, r.answer, r.citations.map { it.memoryId })
        }
        return turns
    }

    private fun millisSince(start: Long): Long = (nanoTime() - start) / 1_000_000
}
