package io.github.tebben.kist.core.engine.eval

import io.github.tebben.kist.core.engine.ReceiptFactExtractor
import io.github.tebben.kist.core.model.MediaType
import java.text.Normalizer
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * OCR bench (`just ocr-bench`, docs/spec/ocr-bench.md): PaddleOCR and Gemma vision OCR read the same synthetic
 * receipts, documents, a ticket and a screenshot (scripts/ocr-bench/set), and each reading is scored against the
 * text printed on the image.
 */
data class OcrBenchCase(
    val id: String,
    val file: String,
    /** Type Kist should detect for the image. */
    val type: MediaType,
    val language: String,
    /** Every printed line, top to bottom. */
    val text: String,
    /** Strings an index must contain to find the image again: merchant, total, date, codes, names. */
    val fields: List<String>,
    /** Receipt facts [ReceiptFactExtractor] should find, for receipts and invoices. */
    val facts: ExpectedFacts? = null,
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val isPng: Boolean = false
)

data class ExpectedFacts(val store: String, val total: String, val date: String)

/** Reads `truth.txt` (scripts/ocr-bench/set), the line format scripts/ocr-bench/generate.py writes. */
object OcrBenchSet {

    const val TRUTH_FILE = "truth.txt"

    fun parse(truth: String): List<OcrBenchCase> {
        val cases = mutableListOf<OcrBenchCase>()
        val blocks = truth.lines().fold(mutableListOf<MutableList<String>>()) { acc, line ->
            if (line.startsWith("== ")) acc.add(mutableListOf(line)) else acc.lastOrNull()?.add(line)
            acc
        }
        for (block in blocks) {
            val id = block.first().removePrefix("== ").trim()
            val textStart = block.indexOf("text:")
            require(textStart > 0) { "Case $id has no text: line" }
            val headers = block.subList(1, textStart).filter { ':' in it }
                .map { it.substringBefore(':').trim() to it.substringAfter(':').trim() }
            fun one(key: String) = headers.firstOrNull { it.first == key }?.second
            val size = one("size")?.split('x')?.mapNotNull { it.toIntOrNull() }
            val facts = one("facts")?.split('|')?.map { it.trim() }?.takeIf { it.size == 3 }
            cases += OcrBenchCase(
                id = id,
                file = requireNotNull(one("file")) { "Case $id has no file" },
                type = MediaType.valueOf(requireNotNull(one("type")) { "Case $id has no type" }),
                language = one("lang").orEmpty(),
                text = block.subList(textStart + 1, block.size).joinToString("\n").trim(),
                fields = headers.filter { it.first == "field" }.map { it.second },
                facts = facts?.let { ExpectedFacts(it[0], it[1], it[2]) },
                widthPx = size?.getOrNull(0) ?: 0,
                heightPx = size?.getOrNull(1) ?: 0,
                isPng = one("png") == "yes"
            )
        }
        return cases
    }
}

/** The prompt Gemma gets to read an image as OCR would; plain lines, nothing added. */
object OcrBenchPrompts {
    const val TRANSCRIBE =
        "Transcribe all text in this image exactly as printed, line by line, from top to bottom. Keep every " +
            "number, price, date, code and name verbatim. Output only the text, no comments, no Markdown."
    /** [TRANSCRIBE] plus the receipt layout rule: amounts stay on their label's line. */
    const val TRANSCRIBE_ROWS = TRANSCRIBE + " Write each row of the image as one line: keep every price or amount on " +
        "the same line as its item or label (for example `TOTAAL 22,03`)."
    const val TRANSCRIBE_MAX_TOKENS = 1_536
}

/** One engine's reading of one image. */
data class OcrReading(val engine: String, val caseId: String, val text: String, val ms: Long)

data class OcrScore(
    val engine: String,
    val caseId: String,
    val ms: Long,
    /** Character error rate: edit distance / reference length, on [OcrBenchScorer.normalize]d text. */
    val cer: Double,
    /** Share of reference words found (multiset, order-free). */
    val wordRecall: Double,
    /** Share of read words that are on the image; low means invented or garbled words. */
    val wordPrecision: Double,
    val fieldsFound: Int,
    val fieldsTotal: Int,
    val missedFields: List<String>,
    /** Store, total and date from [ReceiptFactExtractor] on this reading; `null` when the case has no facts. */
    val storeOk: Boolean?,
    val totalOk: Boolean?,
    val dateOk: Boolean?,
    val extracted: String?
) {
    val factsOk: Int get() = listOf(storeOk, totalOk, dateOk).count { it == true }
}

object OcrBenchScorer {

    /** Lowercase, NFC, Markdown and table pipes dropped, tokens without a letter or digit dropped, one space. */
    fun normalize(text: String): String = tokens(text).joinToString(" ")

    fun tokens(text: String): List<String> = Normalizer.normalize(text, Normalizer.Form.NFC)
        .lowercase()
        .replace(markdownNoise, " ")
        .split(whitespace)
        .map { it.trim() }
        .filter { token -> token.any { it.isLetterOrDigit() } }

    fun score(case: OcrBenchCase, reading: OcrReading): OcrScore {
        val ref = normalize(case.text)
        val hyp = normalize(reading.text)
        val refWords = tokens(case.text)
        val hypWords = tokens(reading.text)
        val common = multisetIntersection(refWords, hypWords)
        val compactHyp = compact(reading.text)
        val missed = case.fields.filterNot { compact(it) in compactHyp }
        val facts = case.facts
        val extracted = facts?.let { ReceiptFactExtractor.extract(reading.text) }
        return OcrScore(
            engine = reading.engine,
            caseId = case.id,
            ms = reading.ms,
            cer = if (ref.isEmpty()) 0.0 else min(1.0, levenshtein(ref, hyp).toDouble() / ref.length),
            wordRecall = if (refWords.isEmpty()) 1.0 else common.toDouble() / refWords.size,
            wordPrecision = if (hypWords.isEmpty()) 0.0 else common.toDouble() / hypWords.size,
            fieldsFound = case.fields.size - missed.size,
            fieldsTotal = case.fields.size,
            missedFields = missed,
            storeOk = facts?.let { sameStore(extracted?.storeName, it.store) },
            totalOk = facts?.let { amountOf(extracted?.totalAmount) == amountOf(it.total) },
            dateOk = facts?.let { extracted?.isoDate == it.date },
            extracted = extracted?.let { listOf(it.storeName ?: "–", it.totalAmount ?: "–", it.isoDate ?: "–").joinToString(" · ") }
        )
    }

    /** `€ 20,50`, `$ 20,50` and `20,50` are the same total: receipts often print no currency. */
    private fun amountOf(total: String?): String? = total?.substringAfterLast(' ')

    /** Store line as printed, ignoring case, spacing and a trailing branch number. */
    private fun sameStore(found: String?, expected: String): Boolean =
        found != null && compact(found).startsWith(compact(expected))

    private fun compact(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFC).lowercase().replace(markdownNoise, "").replace(whitespace, "")

    private fun multisetIntersection(a: List<String>, b: List<String>): Int {
        val counts = b.groupingBy { it }.eachCount().toMutableMap()
        var n = 0
        for (w in a) {
            val c = counts[w] ?: 0
            if (c > 0) {
                n++
                counts[w] = c - 1
            }
        }
        return n
    }

    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            val ca = a[i - 1]
            for (j in 1..b.length) {
                val cost = if (ca == b[j - 1]) 0 else 1
                cur[j] = min(min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val t = prev
            prev = cur
            cur = t
        }
        return prev[b.length]
    }

    private val markdownNoise = Regex("""\*\*|__|`+|\|""")
    private val whitespace = Regex("""\s+""")
}

/** Everything one engine did over the set, for the summary table. */
data class OcrEngineRun(
    val engine: String,
    val modelId: String,
    /** Load of the weights from cold, in ms. */
    val loadMs: Long,
    /** First call after loading (kernel set-up, caches), not counted in [scores]. */
    val firstCallMs: Long,
    /** App PSS after this engine's pass, in bytes; `null` when unreadable. */
    val pssBytes: Long?,
    /** App PSS just before this engine loaded, so [pssBytes] minus this is the engine's own cost. */
    val pssBeforeBytes: Long? = null,
    val scores: List<OcrScore>,
    val readings: List<OcrReading>,
    /** Type [io.github.tebben.kist.core.engine.MediaTypeDetector] gives each image from this engine's text. */
    val detectedTypes: Map<String, MediaType> = emptyMap()
)

/** One production enrichment call (ADR 0025): one vision pass for captioned images, one text pass for receipts. */
data class EnrichmentTiming(
    val caseId: String,
    val type: MediaType,
    val ms: Long,
    val pass: String,
    val caption: String?,
    val summary: String?,
    val tags: List<String>,
    val space: String?,
    val failure: String?
)

data class OcrBenchRunInfo(
    val label: String,
    val startedAt: String,
    val device: String,
    val appVersion: String,
    val gemmaPrompts: List<String>,
    val gemmaMaxTokens: Int
)

object OcrBenchReport {

    fun toMarkdown(
        info: OcrBenchRunInfo,
        cases: List<OcrBenchCase>,
        runs: List<OcrEngineRun>,
        enrichment: List<EnrichmentTiming>
    ): String = buildString {
        appendLine("# OCR bench — ${info.label}")
        appendLine()
        appendLine("${info.startedAt} · ${info.device} · Kist ${info.appVersion} · ${cases.size} images")
        appendLine()
        appendLine("## Summary")
        appendLine()
        appendLine("| Engine | Load | First call | Median / image | p90 / image | CER | Word recall | Word precision | Fields | Store | Total | Date | Type right | App PSS (added) |")
        appendLine("|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|")
        for (run in runs) {
            val s = run.scores
            val withFacts = s.filter { it.storeOk != null }
            val typeRight = cases.count { run.detectedTypes[it.id] == it.type }
            appendLine(
                "| ${run.engine} (`${run.modelId}`) | ${ms(run.loadMs)} | ${ms(run.firstCallMs)} | " +
                    "${ms(percentile(s.map { it.ms }, 50))} | ${ms(percentile(s.map { it.ms }, 90))} | " +
                    "${pct(s.map { it.cer }.average())} | ${pct(s.map { it.wordRecall }.average())} | " +
                    "${pct(s.map { it.wordPrecision }.average())} | ${s.sumOf { it.fieldsFound }}/${s.sumOf { it.fieldsTotal }} | " +
                    "${withFacts.count { it.storeOk == true }}/${withFacts.size} | ${withFacts.count { it.totalOk == true }}/${withFacts.size} | " +
                    "${withFacts.count { it.dateOk == true }}/${withFacts.size} | " +
                    "${if (run.detectedTypes.isEmpty()) "–" else "$typeRight/${cases.size}"} | ${mb(run.pssBytes)} (${added(run)}) |"
            )
        }
        appendLine()
        appendLine("CER and word scores are means over images, on lowercased text without Markdown and punctuation-only tokens. Fields: merchant, total, date, codes and names found verbatim. Store / Total / Date: `ReceiptFactExtractor` on the reading gives the right value (receipts and the invoice). Type right: `MediaTypeDetector` on the reading picks the expected type.")
        appendLine()
        info.gemmaPrompts.forEachIndexed { i, prompt ->
            appendLine("Gemma OCR prompt ${i + 1} (${info.gemmaMaxTokens} tokens max): `$prompt`")
            appendLine()
        }
        appendLine()

        appendLine("## Per image")
        appendLine()
        appendLine("| Image | Type | " + runs.joinToString(" | ") { "${it.engine} ms · CER · fields · facts" } + " |")
        appendLine("|---|---|" + runs.joinToString("") { "---|" })
        for (case in cases) {
            val cells = runs.map { run ->
                val sc = run.scores.firstOrNull { it.caseId == case.id } ?: return@map "–"
                val facts = if (sc.storeOk == null) "" else " · ${sc.factsOk}/3"
                val type = run.detectedTypes[case.id]?.let { if (it == case.type) "" else " · as ${it.name.lowercase()}" }.orEmpty()
                "${sc.ms} · ${pct(sc.cer)} · ${sc.fieldsFound}/${sc.fieldsTotal}$facts$type"
            }
            appendLine("| ${case.id} | ${case.type.name.lowercase()} | ${cells.joinToString(" | ")} |")
        }
        appendLine()

        appendLine("## Missed fields and facts")
        appendLine()
        for (run in runs) {
            appendLine("### ${run.engine}")
            appendLine()
            val misses = run.scores.filter { it.missedFields.isNotEmpty() || (it.storeOk != null && it.factsOk < 3) }
            if (misses.isEmpty()) appendLine("None.")
            for (sc in misses) {
                val facts = sc.extracted?.takeIf { sc.factsOk < 3 }?.let { " · facts read: $it" }.orEmpty()
                appendLine("- **${sc.caseId}**: ${sc.missedFields.joinToString(", ") { "`$it`" }.ifEmpty { "all fields" }}$facts")
            }
            appendLine()
        }

        if (enrichment.isNotEmpty()) {
            appendLine("## Production enrichment (ADR 0025)")
            appendLine()
            appendLine("The real `MemoryLlmEnricher` on each image, with PaddleOCR's text and type: one vision pass (`CAPTION / TAGS / SPACE`) for captioned types, one text pass for receipts.")
            appendLine()
            val byPass = enrichment.filter { it.failure == null }.groupBy { it.pass }
            for ((pass, list) in byPass) {
                appendLine("- **$pass**: ${list.size} images, median ${ms(percentile(list.map { it.ms }, 50))}, p90 ${ms(percentile(list.map { it.ms }, 90))}")
            }
            enrichment.filter { it.failure != null }.forEach { appendLine("- **${it.caseId}** failed: ${it.failure}") }
            appendLine()
            appendLine("| Image | Type | Pass | ms | Caption / summary | Tags | Space |")
            appendLine("|---|---|---|---:|---|---|---|")
            for (e in enrichment) {
                appendLine("| ${e.caseId} | ${e.type.name.lowercase()} | ${e.pass} | ${e.ms} | ${cell(e.caption ?: e.summary ?: e.failure ?: "–")} | ${cell(e.tags.joinToString(", "))} | ${e.space ?: "–"} |")
            }
            appendLine()
        }

        appendLine("## Readings")
        appendLine()
        for (case in cases) {
            appendLine("### ${case.id}")
            appendLine()
            for (run in runs) {
                val reading = run.readings.firstOrNull { it.caseId == case.id } ?: continue
                appendLine("<details><summary>${run.engine} (${reading.ms} ms)</summary>")
                appendLine()
                appendLine("```")
                appendLine(reading.text.replace("```", "'''"))
                appendLine("```")
                appendLine()
                appendLine("</details>")
                appendLine()
            }
        }
    }

    fun toTsv(runs: List<OcrEngineRun>): String = buildString {
        appendLine("engine\tcase\tms\tcer\tword_recall\tword_precision\tfields_found\tfields_total\tstore_ok\ttotal_ok\tdate_ok\tdetected_type")
        for (run in runs) for (s in run.scores) {
            appendLine(
                listOf(
                    run.engine, s.caseId, s.ms, fmt4(s.cer), fmt4(s.wordRecall),
                    fmt4(s.wordPrecision), s.fieldsFound, s.fieldsTotal, s.storeOk ?: "", s.totalOk ?: "",
                    s.dateOk ?: "", run.detectedTypes[s.caseId]?.name ?: ""
                ).joinToString("\t")
            )
        }
    }

    fun percentile(values: List<Long>, p: Int): Long {
        if (values.isEmpty()) return 0
        val sorted = values.sorted()
        val index = ((p / 100.0) * (sorted.size - 1)).let { kotlin.math.round(it).toInt() }
        return sorted[max(0, min(sorted.size - 1, index))]
    }

    private fun ms(v: Long) = if (v >= 10_000) String.format(Locale.ROOT, "%.1f s", v / 1000.0).replace('.', ',') else "$v ms"
    private fun pct(v: Double) = if (v.isNaN()) "–" else String.format(Locale.ROOT, "%.1f %%", v * 100).replace('.', ',')
    private fun fmt4(v: Double) = String.format(Locale.ROOT, "%.4f", v)
    private fun added(run: OcrEngineRun): String {
        val before = run.pssBeforeBytes ?: return "–"
        val after = run.pssBytes ?: return "–"
        return "+${(after - before) / (1024 * 1024)} MB"
    }

    private fun mb(v: Long?) = v?.let { "${it / (1024 * 1024)} MB" } ?: "–"
    private fun cell(text: String) = text.replace("|", "\\|").replace("\n", " ")
}
