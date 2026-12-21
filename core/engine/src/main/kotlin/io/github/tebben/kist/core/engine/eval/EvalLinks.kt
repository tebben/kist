package io.github.tebben.kist.core.engine.eval

import io.github.tebben.kist.core.engine.LinkReason
import io.github.tebben.kist.core.engine.LinkSuggester
import java.util.Locale

/**
 * Scores [LinkSuggester] on [EvalVault]: how many of the pairs it would propose belong together, at several values of
 * [LinkSuggester.MIN_SCORE]. Meaning scores only exist with the real search model, so this runs on the phone as part
 * of `just eval`. Keep suggestions only when about half of them are right.
 */
object EvalLinks {

    private data class Pair(val keys: Set<String>, val reason: LinkReason, val score: Double?) {
        val right: Boolean get() = keys in EvalVault.related
    }

    /** Report section; [scoresOf] gives the meaning scores of every other memory against one, by memory id. */
    suspend fun report(suggester: LinkSuggester, keyById: Map<Long, String>, scoresOf: suspend (Long) -> Map<Long, Double>): String {
        val scores = keyById.keys.associateWith { scoresOf(it) }
        fun pairs(minScore: Double): List<Pair> = keyById.keys.flatMap { id ->
            suggester.suggest(id, scores.getValue(id), minScore = minScore)
                .map { Pair(setOf(keyById.getValue(id), keyById.getValue(it.memoryId)), it.reason, it.score) }
        }.distinctBy { it.keys }.sortedByDescending { it.score ?: 1.0 }

        return buildString {
            append("\n## Suggested links\n\n")
            append("${EvalVault.related.size} pairs belong together. Kist uses a minimum score of ${number(LinkSuggester.MIN_SCORE)}.\n\n")
            append("| Minimum score | Suggested pairs | Right | Share right |\n|---|---|---|---|\n")
            for (step in STEPS) {
                val found = pairs(step / 100.0)
                val right = found.count { it.right }
                val share = if (found.isEmpty()) "-" else "${right * 100 / found.size}%"
                append("| ${number(step / 100.0)} | ${found.size} | $right | $share |\n")
            }
            val shown = pairs(LinkSuggester.MIN_SCORE)
            append("\nSuggested at ${number(LinkSuggester.MIN_SCORE)}:\n\n")
            if (shown.isEmpty()) append("None.\n")
            shown.forEach { append("- ${if (it.right) "right" else "WRONG"} · ${it.keys.joinToString(" + ")} · ${describe(it.reason)} · ${it.score?.let(::number) ?: "no score"}\n") }
            val idByKey = keyById.entries.associate { (id, key) -> key to id }
            append("\nMissed:\n\n")
            (EvalVault.related - shown.map { it.keys }.toSet()).forEach { pair ->
                val (a, b) = pair.map(idByKey::getValue)
                append("- ${pair.joinToString(" + ")} · ${scores.getValue(a)[b]?.let(::number) ?: "no score"}\n")
            }
        }
    }

    private fun describe(reason: LinkReason): String = when (reason) {
        is LinkReason.SharedCode -> "code ${reason.code}"
        is LinkReason.SameEvent -> "event on ${reason.date}"
        LinkReason.SameDayAndPlace -> "same day and place"
        is LinkReason.SharedName -> "both mention ${reason.name}"
    }

    private fun number(value: Double): String = String.format(Locale.ROOT, "%.2f", value)

    private val STEPS = 40..90 step 5
}
