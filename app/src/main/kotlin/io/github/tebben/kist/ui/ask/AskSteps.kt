package io.github.tebben.kist.ui.ask

import io.github.tebben.kist.core.model.KistClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.engine.AskProgress
import io.github.tebben.kist.core.engine.ConversationTurn
import io.github.tebben.kist.core.engine.ModelCatalog
import io.github.tebben.kist.core.model.AskResult
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.ui.components.ActivityMeter
import io.github.tebben.kist.ui.theme.LocalKistColors
import kotlinx.coroutines.delay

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

/**
 * Live step timeline shown inside Kist's pending reply: finished steps with their duration, then the
 * running step with an elapsed counter, an indeterminate bar and (for a model load) a one-line hint.
 */
@Composable
fun PendingStepTimeline(pending: PendingAsk, modifier: Modifier = Modifier) {
    var nowMs by remember { mutableLongStateOf(KistClock.millis()) }
    LaunchedEffect(pending.startedAtMs) {
        while (true) {
            nowMs = KistClock.millis()
            delay(250)
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        pending.steps.forEach { step ->
            if (step.finishedAtMs != null) {
                FinishedStepRow(step)
            } else {
                RunningStepRow(step, elapsedMs = nowMs - step.startedAtMs)
            }
        }
    }
}

@Composable
private fun FinishedStepRow(step: AskStep) {
    val colors = LocalKistColors.current
    StepRow(
        glyph = "✓",
        label = finishedLabel(step.progress),
        trailing = EuropeanFormat.formatSeconds(step.durationMs ?: 0L),
        accent = colors.muted
    )
}

@Composable
private fun RunningStepRow(step: AskStep, elapsedMs: Long) {
    val colors = LocalKistColors.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        StepRow(
            glyph = "●",
            label = runningLabel(step.progress),
            trailing = "${elapsedMs.coerceAtLeast(0L) / 1000L} s",
            accent = colors.signal
        )
        // K.01: the running step gets the same level meter as the display, so searching, loading the
        // model and writing the answer each visibly "play" inside the chat reply.
        ActivityMeter(busy = true, color = colors.signal, bars = 32)
        runningHint(step.progress)?.let { hint ->
            Text(text = hint, style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        }
    }
}

@Composable
private fun StepRow(glyph: String, label: String, trailing: String, accent: Color) {
    val colors = LocalKistColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = glyph,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(18.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (accent == colors.signal) colors.signal else colors.ink,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        Text(text = trailing, style = MaterialTheme.typography.labelSmall, color = colors.muted)
    }
}

/** Compact `Q01 · SEARCH 0,4 s · MODEL LOAD 6,0 s · ANSWER 8,9 s` footer for a finished reply. */
@Composable
fun AskTimingFooter(steps: List<AskStep>, modifier: Modifier = Modifier, lead: String? = null) {
    val colors = LocalKistColors.current
    val timings = steps.map { step ->
        "${footerLabel(step.progress)} ${EuropeanFormat.formatSeconds(step.durationMs ?: 0L)}"
    }
    val text = buildAnnotatedString {
        if (lead != null) {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(lead) }
            if (timings.isNotEmpty()) append(" · ")
        }
        append(timings.joinToString(" · "))
    }
    if (text.isEmpty()) return
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = colors.muted,
        modifier = modifier
    )
}

internal fun modelName(modelId: String): String =
    ModelCatalog.findById(modelId)?.displayName?.uppercase() ?: "EXTRACTIVE RECALL"

private fun runningLabel(progress: AskProgress): String = when (progress) {
    AskProgress.Retrieving -> "SEARCHING LOCAL ARCHIVE…"
    is AskProgress.LoadingModel -> "LOADING ${modelName(progress.modelId)} INTO RAM…"
    is AskProgress.Generating -> "${modelName(progress.modelId)} · WRITING ANSWER…"
}

private fun finishedLabel(progress: AskProgress): String = when (progress) {
    AskProgress.Retrieving -> "SEARCHED LOCAL ARCHIVE"
    is AskProgress.LoadingModel -> "LOADED ${modelName(progress.modelId)} INTO RAM"
    is AskProgress.Generating -> "${modelName(progress.modelId)} · ANSWER WRITTEN"
}

private fun footerLabel(progress: AskProgress): String = when (progress) {
    AskProgress.Retrieving -> "SEARCH"
    is AskProgress.LoadingModel -> "MODEL LOAD"
    is AskProgress.Generating -> "ANSWER"
}

private fun runningHint(progress: AskProgress): String? = when (progress) {
    is AskProgress.LoadingModel ->
        "One-time step: the model then stays in RAM for 2 min after each answer, so follow-up questions skip it."
    else -> null
}
