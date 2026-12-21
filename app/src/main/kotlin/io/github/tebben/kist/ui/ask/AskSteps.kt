package io.github.tebben.kist.ui.ask

import io.github.tebben.kist.core.model.KistClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import io.github.tebben.kist.core.engine.AskProgress
import io.github.tebben.kist.core.engine.ConversationTurn
import io.github.tebben.kist.core.engine.ModelCatalog
import io.github.tebben.kist.core.model.AskResult

/** One timed phase of an Ask request. A one-off model load is its own step, separate from answering. */
data class AskStep(
    val progress: AskProgress,
    val startedAtMs: Long,
    val finishedAtMs: Long? = null
) {
    val durationMs: Long? get() = finishedAtMs?.let { it - startedAtMs }
}

/** In-flight Ask request: the question shows immediately, followed by a live step timeline. */
data class PendingAsk(
    val question: String,
    val steps: List<AskStep>,
    /** The answer so far while the model is still writing it; blank until the first words arrive. */
    val partialAnswer: String = ""
) {
    val startedAtMs: Long get() = steps.first().startedAtMs

    /** Closes the running step and opens [next]; repeated reports of the same stage are ignored. */
    fun advance(next: AskProgress, nowMs: Long = KistClock.millis()): PendingAsk {
        if (steps.last().progress == next) return this
        val closed = steps.dropLast(1) + steps.last().copy(finishedAtMs = nowMs)
        return copy(steps = closed + AskStep(next, nowMs))
    }

    fun complete(result: AskResult, nowMs: Long = KistClock.millis()): AnsweredAsk =
        AnsweredAsk(result, steps.map { if (it.finishedAtMs == null) it.copy(finishedAtMs = nowMs) else it })

    companion object {
        fun start(question: String, nowMs: Long = KistClock.millis()): PendingAsk =
            PendingAsk(question, listOf(AskStep(AskProgress.Retrieving, nowMs)))
    }
}

/** Finished Ask answer plus its step timings, shown as a compact footer on the answer card. */
data class AnsweredAsk(
    val result: AskResult,
    val steps: List<AskStep> = emptyList(),
    /** Code of the memory this answer was saved as (`MEM·042`), once the person pressed SAVE. */
    val savedAs: String? = null
) {
    /** This answer as a turn the pipeline can read the next follow-up against. */
    fun toTurn(): ConversationTurn = ConversationTurn(result.question, result.answer, result.citations.map { it.memoryId })

    /** When the question was sent, or `null` for answers without a recorded timeline. */
    val askedAtMs: Long? get() = steps.firstOrNull()?.startedAtMs
}

internal fun modelName(modelId: String): String =
    ModelCatalog.findById(modelId)?.displayName?.uppercase() ?: "EXTRACTIVE RECALL"
