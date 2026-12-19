package io.github.tebben.kist.core.engine.eval

import java.util.Locale
import kotlin.math.roundToLong

/** Headline numbers of one run (or one slice of it). */
data class AskEvalScore(
    val cases: Int,
    /** Questions the vault can answer (retrieval numbers are out of these). */
    val withExpected: Int,
    val passed: Int,
    val answerCorrect: Int,
    val hitAt1: Int,
    val hitAt3: Int,
    val hitAt5: Int,
    val meanReciprocalRank: Double,
    val meanRecall: Double,
    val citedExpected: Int,
    val errors: Int,
    val retrievalMedianMs: Long,
    val firstTokenMedianMs: Long,
    val totalMedianMs: Long,
    val totalP90Ms: Long
) {
    companion object {
        fun of(results: List<AskEvalCaseResult>): AskEvalScore {
            // Retrieval numbers only count questions that have a right memory to find.
            val withExpected = results.filter { it.expected.isNotEmpty() }
            fun hitAt(k: Int) = withExpected.count { it.rank in 1..k }
            return AskEvalScore(
                cases = results.size,
                withExpected = withExpected.size,
                passed = results.count { it.passed },
                answerCorrect = results.count { it.answerCorrect },
                hitAt1 = hitAt(1),
                hitAt3 = hitAt(3),
                hitAt5 = hitAt(5),
                meanReciprocalRank = withExpected.map { if (it.rank > 0) 1.0 / it.rank else 0.0 }.averageOrZero(),
                meanRecall = withExpected.map { it.recall }.averageOrZero(),
                citedExpected = withExpected.count { it.citedExpected },
                errors = results.count { it.error != null },
                retrievalMedianMs = percentile(results.map { it.retrievalMs }, 0.5),
                firstTokenMedianMs = percentile(results.map { it.firstTokenMs }.filter { it >= 0 }, 0.5),
                totalMedianMs = percentile(results.map { it.totalMs }, 0.5),
                totalP90Ms = percentile(results.map { it.totalMs }, 0.9)
            )
        }

        private fun List<Double>.averageOrZero() = if (isEmpty()) 0.0 else average()

        internal fun percentile(values: List<Long>, p: Double): Long {
            if (values.isEmpty()) return -1
            val sorted = values.sorted()
            val index = ((sorted.size - 1) * p).roundToLong().toInt()
            return sorted[index]
        }
    }
}

/**
 * Turns eval results into a readable Markdown report and a tab-separated file the next run (or
 * `just eval-compare`) reads back for a before/after comparison.
 */
object AskEvalReport {

    private const val META_PREFIX = "# "
    private val columns = listOf(
        "id", "lang", "category", "pass", "answer_ok", "rank", "recall", "cited_ok",
        "retrieval_ms", "first_token_ms", "total_ms", "expected", "candidates", "cited", "failed_checks",
        "question", "answer", "error"
    )

    // region TSV

    fun toTsv(info: AskEvalRunInfo, results: List<AskEvalCaseResult>): String = buildString {
        infoFields(info).forEach { (k, v) -> append(META_PREFIX).append(k).append('=').append(clean(v)).append('\n') }
        append(columns.joinToString("\t")).append('\n')
        for (r in results) {
            val row = listOf(
                r.id, r.language, r.category.name, flag(r.passed), flag(r.answerCorrect), r.rank.toString(),
                "%.2f".format(Locale.ROOT, r.recall), flag(r.citedExpected), r.retrievalMs.toString(),
                r.firstTokenMs.toString(), r.totalMs.toString(), r.expected.joinToString(","),
                r.candidates.joinToString(","), r.cited.joinToString(","), r.failedChecks.joinToString(" ; "),
                r.question, r.answer, r.error.orEmpty()
            )
            append(row.joinToString("\t") { clean(it) }).append('\n')
        }
    }

    data class Parsed(val info: Map<String, String>, val results: List<AskEvalCaseResult>)

    fun parseTsv(text: String): Parsed {
        val info = mutableMapOf<String, String>()
        val results = mutableListOf<AskEvalCaseResult>()
        var header: List<String>? = null
        for (line in text.lineSequence()) {
            if (line.isBlank()) continue
            if (line.startsWith(META_PREFIX)) {
                val body = line.removePrefix(META_PREFIX)
                info[body.substringBefore('=')] = body.substringAfter('=', "")
                continue
            }
            val cells = line.split('\t')
            if (header == null) {
                header = cells
                continue
            }
            val row = header.zip(cells).toMap()
            fun cell(name: String) = row[name].orEmpty()
            fun list(name: String, sep: String = ",") = cell(name).split(sep).map { it.trim() }.filter { it.isNotEmpty() }
            results += AskEvalCaseResult(
                id = cell("id"),
                language = cell("lang"),
                category = runCatching { EvalCategory.valueOf(cell("category")) }.getOrDefault(EvalCategory.NOTE),
                question = unclean(cell("question")),
                expected = list("expected"),
                candidates = list("candidates"),
                cited = list("cited"),
                answer = unclean(cell("answer")),
                failedChecks = list("failed_checks", ";"),
                retrievalMs = cell("retrieval_ms").toLongOrNull() ?: 0,
                firstTokenMs = cell("first_token_ms").toLongOrNull() ?: -1,
                totalMs = cell("total_ms").toLongOrNull() ?: 0,
                error = cell("error").takeIf { it.isNotEmpty() }?.let(::unclean)
            )
        }
        return Parsed(info, results)
    }

    /** Run info back from a parsed TSV header. */
    fun infoOf(parsed: Parsed): AskEvalRunInfo {
        val m = parsed.info
        return AskEvalRunInfo(
            label = m["label"].orEmpty(),
            startedAt = m["started_at"].orEmpty(),
            device = m["device"].orEmpty(),
            appVersion = m["app_version"].orEmpty(),
            embeddingModel = m["embedding_model"].orEmpty(),
            answerModel = m["answer_model"].orEmpty(),
            embeddingLoadMs = m["embedding_load_ms"]?.toLongOrNull() ?: -1,
            answerLoadMs = m["answer_load_ms"]?.toLongOrNull() ?: -1,
            vaultSize = m["vault_size"]?.toIntOrNull() ?: 0,
            vaultBuildMs = m["vault_build_ms"]?.toLongOrNull() ?: -1
        )
    }

    private fun flag(b: Boolean) = if (b) "1" else "0"
    private fun clean(s: String) = s.replace("\\", "\\\\").replace("\t", " ").replace("\r", "").replace("\n", "\\n")
    private fun unclean(s: String) = s.replace(Regex("""\\(\\|n)""")) { if (it.groupValues[1] == "n") "\n" else "\\" }

    private fun infoFields(info: AskEvalRunInfo) = listOf(
        "label" to info.label,
        "started_at" to info.startedAt,
        "device" to info.device,
        "app_version" to info.appVersion,
        "embedding_model" to info.embeddingModel,
        "answer_model" to info.answerModel,
        "embedding_load_ms" to info.embeddingLoadMs.toString(),
        "answer_load_ms" to info.answerLoadMs.toString(),
        "vault_size" to info.vaultSize.toString(),
        "vault_build_ms" to info.vaultBuildMs.toString()
    )

    // endregion

    // region Markdown

    /** The full report; with [previous] (an earlier run's TSV, parsed) it adds a before/after section. */
    fun toMarkdown(info: AskEvalRunInfo, results: List<AskEvalCaseResult>, previous: Parsed? = null): String = buildString {
        val score = AskEvalScore.of(results)
        append("# Ask eval · ${info.label}\n\n")
        append("${info.startedAt} · ${info.device} · Kist ${info.appVersion}\n\n")
        append("- Answer model: `${info.answerModel}` (load ${seconds(info.answerLoadMs)})\n")
        append("- Search model: `${info.embeddingModel}` (load ${seconds(info.embeddingLoadMs)})\n")
        append("- Eval vault: ${info.vaultSize} memories, built and embedded in ${seconds(info.vaultBuildMs)}\n")
        append("- Asked as of ${EvalVault.TODAY} ${EvalVault.NOW} (fixed, so runs compare)\n\n")
        if (FALLBACK_HINTS.any { it in info.answerModel.lowercase() } || FALLBACK_HINTS.any { it in info.embeddingModel.lowercase() }) {
            append("> **Warning:** a stand-in model answered. Install and select Gemma and EmbeddingGemma 2 in Local Engine for a real score.\n\n")
        }

        append("## Score\n\n")
        append(scoreTable(score, previous?.let { AskEvalScore.of(it.results) }))
        append('\n')

        previous?.let { append(comparison(results, it)) }

        append("## By category\n\n")
        append(sliceTable(results.groupBy { it.category.name.lowercase().replace('_', ' ') }))
        append("\n## By language\n\n")
        append(sliceTable(results.groupBy { it.language }))

        val failures = results.filterNot { it.passed }
        append("\n## Failures (${failures.size})\n\n")
        if (failures.isEmpty()) append("None.\n")
        for (r in failures) {
            append("### ${r.id}\n\n")
            append("**Q:** ${r.question}\n\n")
            append("**A:** ${r.answer.ifBlank { "(empty)" }.replace("\n", " ")}\n\n")
            val why = buildList {
                if (!r.retrievalHit) add("expected ${r.expected.joinToString()} not in the prompt")
                else if (r.recall < 1.0) add("only ${pct(r.recall)} of the expected memories in the prompt")
                if (r.failedChecks.isNotEmpty()) add("failed ${r.failedChecks.joinToString("; ")}")
                r.error?.let { add("error $it") }
            }
            append("- Why: ${why.joinToString("; ")}\n")
            append("- Prompt memories: ${r.candidates.joinToString().ifBlank { "none" }}\n")
            append("- Cited: ${r.cited.joinToString().ifBlank { "none" }}\n\n")
        }

        append("## All questions\n\n")
        append("| | id | rank | cited | time | answer |\n|---|---|---|---|---|---|\n")
        for (r in results) {
            val mark = if (r.passed) "✓" else "✗"
            val rank = if (r.expected.isEmpty()) "–" else if (r.rank == 0) "miss" else r.rank.toString()
            val cited = if (r.expected.isEmpty()) "–" else if (r.citedExpected) "yes" else "no"
            append("| $mark | ${r.id} | $rank | $cited | ${seconds(r.totalMs)} | ${cell(r.answer, 140)} |\n")
        }
    }

    private fun scoreTable(now: AskEvalScore, before: AskEvalScore?): String = buildString {
        val withExpected = now.withExpected
        fun row(name: String, value: String, prev: String?, delta: String?) {
            append(if (before == null) "| $name | $value |\n" else "| $name | $value | ${prev.orEmpty()} | ${delta.orEmpty()} |\n")
        }
        append(if (before == null) "| metric | value |\n|---|---|\n" else "| metric | now | before | change |\n|---|---|---|---|\n")
        fun ratio(n: Int, d: Int) = "$n/$d (${pct(if (d == 0) 0.0 else n.toDouble() / d)})"
        fun pp(a: Int, ad: Int, b: Int, bd: Int): String {
            val diff = (if (ad == 0) 0.0 else a.toDouble() / ad) - (if (bd == 0) 0.0 else b.toDouble() / bd)
            return "%+.0f pp".format(Locale.ROOT, diff * 100)
        }
        row("**Passed** (right memory + correct answer)", ratio(now.passed, now.cases),
            before?.let { ratio(it.passed, it.cases) }, before?.let { pp(now.passed, now.cases, it.passed, it.cases) })
        row("Answer correct", ratio(now.answerCorrect, now.cases),
            before?.let { ratio(it.answerCorrect, it.cases) }, before?.let { pp(now.answerCorrect, now.cases, it.answerCorrect, it.cases) })
        row("Right memory 1st", ratio(now.hitAt1, withExpected),
            before?.let { ratio(it.hitAt1, it.withExpected) }, before?.let { pp(now.hitAt1, withExpected, it.hitAt1, it.withExpected) })
        row("Right memory in top 3", ratio(now.hitAt3, withExpected),
            before?.let { ratio(it.hitAt3, it.withExpected) }, before?.let { pp(now.hitAt3, withExpected, it.hitAt3, it.withExpected) })
        row("Right memory in prompt (top 5)", ratio(now.hitAt5, withExpected),
            before?.let { ratio(it.hitAt5, it.withExpected) }, before?.let { pp(now.hitAt5, withExpected, it.hitAt5, it.withExpected) })
        row("Mean reciprocal rank", decimal(now.meanReciprocalRank),
            before?.let { decimal(it.meanReciprocalRank) },
            before?.let { "%+.2f".format(Locale.ROOT, now.meanReciprocalRank - it.meanReciprocalRank).replace('.', ',') })
        row("All expected memories in prompt", pct(now.meanRecall),
            before?.let { pct(it.meanRecall) }, before?.let { "%+.0f pp".format(Locale.ROOT, (now.meanRecall - it.meanRecall) * 100) })
        row("Cited a right memory", ratio(now.citedExpected, withExpected),
            before?.let { ratio(it.citedExpected, it.withExpected) }, before?.let { pp(now.citedExpected, withExpected, it.citedExpected, it.withExpected) })
        row("Search time (median)", seconds(now.retrievalMedianMs),
            before?.let { seconds(it.retrievalMedianMs) }, before?.let { msDelta(now.retrievalMedianMs, it.retrievalMedianMs) })
        row("First answer text (median)", seconds(now.firstTokenMedianMs),
            before?.let { seconds(it.firstTokenMedianMs) }, before?.let { msDelta(now.firstTokenMedianMs, it.firstTokenMedianMs) })
        row("Full answer (median)", seconds(now.totalMedianMs),
            before?.let { seconds(it.totalMedianMs) }, before?.let { msDelta(now.totalMedianMs, it.totalMedianMs) })
        row("Full answer (90th percentile)", seconds(now.totalP90Ms),
            before?.let { seconds(it.totalP90Ms) }, before?.let { msDelta(now.totalP90Ms, it.totalP90Ms) })
        if (now.errors > 0) row("Errors", now.errors.toString(), before?.errors?.toString(), null)
    }

    /** Questions that flipped between [previous] and now, and the ones only one run has. */
    private fun comparison(results: List<AskEvalCaseResult>, previous: Parsed): String = buildString {
        val before = previous.results.associateBy { it.id }
        val fixed = results.filter { it.passed && before[it.id]?.passed == false }
        val broken = results.filter { !it.passed && before[it.id]?.passed == true }
        val rankMoves = results.mapNotNull { r ->
            val b = before[r.id] ?: return@mapNotNull null
            if (r.expected.isEmpty() || r.rank == b.rank) null else Triple(r.id, b.rank, r.rank)
        }
        val added = results.count { it.id !in before }
        append("## Compared with ${previous.info["label"] ?: "previous run"} (${previous.info["started_at"].orEmpty()})\n\n")
        append("Before: answer `${previous.info["answer_model"].orEmpty()}`, search `${previous.info["embedding_model"].orEmpty()}`\n\n")
        append("- Now passing (${fixed.size}): ${fixed.joinToString { it.id }.ifEmpty { "none" }}\n")
        append("- Now failing (${broken.size}): ${broken.joinToString { it.id }.ifEmpty { "none" }}\n")
        if (rankMoves.isNotEmpty()) {
            append("- Rank moved: ")
            append(rankMoves.joinToString { (id, a, b) -> "$id ${rankLabel(a)}→${rankLabel(b)}" })
            append('\n')
        }
        if (added > 0) append("- New questions without an earlier result: $added\n")
        append('\n')
    }

    private fun sliceTable(groups: Map<String, List<AskEvalCaseResult>>): String = buildString {
        append("| slice | questions | passed | answer ok | right memory in prompt | median time |\n|---|---|---|---|---|---|\n")
        for ((name, rs) in groups.toSortedMap()) {
            val s = AskEvalScore.of(rs)
            val withExpected = rs.count { it.expected.isNotEmpty() }
            val hit = if (withExpected == 0) "–" else "${s.hitAt5}/$withExpected"
            append("| $name | ${rs.size} | ${s.passed} | ${s.answerCorrect} | $hit | ${seconds(s.totalMedianMs)} |\n")
        }
    }

    private fun decimal(x: Double) = "%.2f".format(Locale.ROOT, x).replace('.', ',')
    private fun rankLabel(rank: Int) = if (rank == 0) "miss" else rank.toString()
    private fun pct(x: Double) = "%.0f%%".format(Locale.ROOT, x * 100)

    /** European decimal comma: `2,4 s`. */
    private fun seconds(ms: Long) = if (ms < 0) "–" else "%.1f s".format(Locale.ROOT, ms / 1000.0).replace('.', ',')

    private fun msDelta(now: Long, before: Long) =
        if (now < 0 || before < 0) "" else ("%+.1f s".format(Locale.ROOT, (now - before) / 1000.0)).replace('.', ',')

    private fun cell(text: String, max: Int): String {
        val flat = text.replace("\n", " ").replace("|", "/").trim()
        return if (flat.length <= max) flat else flat.take(max - 1) + "…"
    }

    /** Model ids that mean a stand-in answered instead of the real on-device model. */
    private val FALLBACK_HINTS = listOf("stub", "heuristic", "fallback")

    // endregion
}
