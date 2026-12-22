package io.github.tebben.kist.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import io.github.tebben.kist.BuildConfig
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.KistContainer
import io.github.tebben.kist.core.data.ImageSignalReader
import io.github.tebben.kist.core.engine.LlmEnrichmentInput
import io.github.tebben.kist.core.engine.LlmEnrichmentOutcome
import io.github.tebben.kist.core.engine.MediaTypeDetector
import io.github.tebben.kist.core.engine.ModelCatalog
import io.github.tebben.kist.core.engine.OcrFailedException
import io.github.tebben.kist.core.engine.ReceiptFactExtractor
import io.github.tebben.kist.core.engine.eval.EnrichmentTiming
import io.github.tebben.kist.core.engine.eval.EvalVault
import io.github.tebben.kist.core.engine.eval.OcrBenchCase
import io.github.tebben.kist.core.engine.eval.OcrBenchPrompts
import io.github.tebben.kist.core.engine.eval.OcrBenchReport
import io.github.tebben.kist.core.engine.eval.OcrBenchRunInfo
import io.github.tebben.kist.core.engine.eval.OcrBenchScorer
import io.github.tebben.kist.core.engine.eval.OcrBenchSet
import io.github.tebben.kist.core.engine.eval.OcrEngineRun
import io.github.tebben.kist.core.engine.eval.OcrReading
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.ModelRole
import io.github.tebben.kist.core.model.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Debug-only entry point of the OCR bench, started by `just ocr-bench` (scripts/ocr-bench.sh). Never in release.
 *
 * Extras: `label` (names the run), `skip` (comma-separated: `paddle`, `gemma`, `enrich`).
 */
class DebugOcrBenchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_RUN_OCR_BENCH) return
        val app = context.applicationContext as KistApplication
        DebugOcrBenchRunner.start(
            app.container,
            label = intent.getStringExtra("label")?.takeIf { it.isNotBlank() } ?: "run",
            skip = intent.getStringExtra("skip").orEmpty().split(',').map { it.trim().lowercase() }.toSet()
        )
    }

    companion object {
        const val ACTION_RUN_OCR_BENCH = "io.github.tebben.kist.debug.RUN_OCR_BENCH"
    }
}

/**
 * Reads every image of the pushed bench set (`files/ocr-bench/set`, from scripts/ocr-bench/set) with PaddleOCR
 * and with the selected Gemma as an OCR model, scores both against the printed text, and times the production
 * enrichment call per image (ADR 0025). Nothing is written to any vault database: the readings go to
 * `files/ocr-bench/runs/<time>-<label>/` only. Progress goes to `files/ocr-bench/status` and logcat tag `KistOcrBench`.
 */
object DebugOcrBenchRunner {

    private const val TAG = "KistOcrBench"
    private val running = AtomicBoolean(false)
    private val GEMMA_PROMPTS = listOf(
        "Gemma OCR" to OcrBenchPrompts.TRANSCRIBE,
        "Gemma OCR rows" to OcrBenchPrompts.TRANSCRIBE_ROWS
    )

    fun start(container: KistContainer, label: String, skip: Set<String>) {
        val ctx = container.appContext
        if (!running.compareAndSet(false, true)) {
            Log.w(TAG, "A bench is already running; ignoring the new request")
            return
        }
        val safeLabel = label.replace(Regex("[^A-Za-z0-9._-]+"), "-").take(40)
        container.appScope.launch(Dispatchers.IO) {
            val status = File(ctx.filesDir, "ocr-bench").apply { mkdirs() }.let { File(it, "status") }
            try {
                status.writeText("starting\n")
                val dir = run(container, safeLabel, skip) { line ->
                    status.writeText("$line\n")
                    Log.i(TAG, line)
                }
                status.writeText("done ${dir.absolutePath}\n")
            } catch (t: Throwable) {
                Log.e(TAG, "OCR bench failed", t)
                status.writeText("failed ${t::class.simpleName}: ${t.message}\n")
            } finally {
                running.set(false)
            }
        }
    }

    private suspend fun run(container: KistContainer, label: String, skip: Set<String>, progress: (String) -> Unit): File {
        val ctx = container.appContext
        val startedAt = LocalDateTime.now()
        val setDir = File(ctx.filesDir, "ocr-bench/set")
        val truth = File(setDir, OcrBenchSet.TRUTH_FILE)
        check(truth.isFile) { "No bench set at ${setDir.absolutePath}; run 'just ocr-bench'" }
        val cases = OcrBenchSet.parse(truth.readText())
        val lifecycle = container.modelLifecycleManager
        val gemmaId = lifecycle.selectedModelId(ModelRole.LLM_VISION)
        val runs = mutableListOf<OcrEngineRun>()

        // Start cold: no model in RAM, so load times and memory are each engine's own.
        lifecycle.unloadAllModels()
        val memory = container.processMemory

        var paddleTexts: Map<String, String> = emptyMap()
        var paddleTypes: Map<String, MediaType> = emptyMap()
        if ("paddle" !in skip || "enrich" !in skip) {
            progress("loading PaddleOCR")
            val pssBefore = memory.appPssBytes()
            val loadMs = timed { check(container.modelManager.ensureAutoLoaded(ModelCatalog.PADDLE_OCR_ID)) { "PaddleOCR is not installed" } }
            val firstMs = timed { container.ocrEngine.recognizeText(file(setDir, cases.first()).absolutePath) }
            val readings = cases.mapIndexed { i, c ->
                var text = ""
                val ms = timed {
                    // A case the engine can't read scores as empty; the rest of the set still runs.
                    text = try { container.ocrEngine.recognizeText(file(setDir, c).absolutePath) } catch (_: OcrFailedException) { "" }
                }
                progress("paddle ${i + 1}/${cases.size} ${c.id} ($ms ms)")
                OcrReading("PaddleOCR", c.id, text, ms)
            }
            paddleTexts = readings.associate { it.caseId to it.text }
            paddleTypes = detectTypes(setDir, cases, paddleTexts)
            runs += OcrEngineRun(
                engine = "PaddleOCR",
                modelId = container.ocrEngine.modelId,
                loadMs = loadMs,
                firstCallMs = firstMs,
                pssBytes = memory.appPssBytes(),
                pssBeforeBytes = pssBefore,
                scores = cases.zip(readings) { c, r -> OcrBenchScorer.score(c, r) },
                readings = readings,
                detectedTypes = paddleTypes
            )
            lifecycle.unloadModel(ModelCatalog.PADDLE_OCR_ID)
        }

        val llm = container.llmEngine
        if ("gemma" !in skip && gemmaId != null) {
            progress("loading $gemmaId")
            val pssBefore = memory.appPssBytes()
            val loadMs = timed { llm.warmUp() }
            check(llm.isWarm && llm.modelId == gemmaId) { "$gemmaId did not load" }
            val first = file(setDir, cases.first()).absolutePath
            val firstMs = timed { llm.describeImage(first, OcrBenchPrompts.TRANSCRIBE, OcrBenchPrompts.TRANSCRIBE_MAX_TOKENS) }
            for ((engine, prompt) in GEMMA_PROMPTS) {
                val readings = cases.mapIndexed { i, c ->
                    var text = ""
                    val ms = timed {
                        text = llm.describeImage(file(setDir, c).absolutePath, prompt, OcrBenchPrompts.TRANSCRIBE_MAX_TOKENS)
                    }
                    progress("$engine ${i + 1}/${cases.size} ${c.id} ($ms ms)")
                    OcrReading(engine, c.id, text, ms)
                }
                runs += OcrEngineRun(
                    engine = engine,
                    modelId = gemmaId,
                    loadMs = loadMs,
                    firstCallMs = firstMs,
                    pssBytes = memory.appPssBytes(),
                    pssBeforeBytes = pssBefore,
                    scores = cases.zip(readings) { c, r -> OcrBenchScorer.score(c, r) },
                    readings = readings,
                    detectedTypes = detectTypes(setDir, cases, readings.associate { it.caseId to it.text })
                )
            }
        }

        val enrichment = mutableListOf<EnrichmentTiming>()
        if ("enrich" !in skip && gemmaId != null && paddleTexts.isNotEmpty()) {
            val spaces = EvalVault.Space.entries.filter { it != EvalVault.Space.INBOX }.mapIndexed { i, s ->
                Space(id = i + 2L, code = s.code, name = s.title, description = s.description, colorHex = s.colorHex)
            }
            cases.forEachIndexed { i, c ->
                val ocr = paddleTexts[c.id].orEmpty().takeIf { it.isNotBlank() }
                val type = paddleTypes[c.id] ?: c.type
                val facts = if (type == MediaType.RECEIPT && ocr != null) {
                    ReceiptFactExtractor.buildReceiptStructuredFacts(ocr, "2026-12-20")
                } else {
                    null
                }
                val input = LlmEnrichmentInput(
                    kind = MemoryKind.IMAGE,
                    rawText = "",
                    capturedDate = "2026-12-20",
                    ocrText = ocr,
                    structuredFacts = facts,
                    exifLocation = null,
                    imagePath = file(setDir, c).absolutePath,
                    candidateSpaces = spaces,
                    mediaType = type
                )
                var outcome: LlmEnrichmentOutcome = LlmEnrichmentOutcome.Unavailable
                val ms = timed { outcome = container.llmEnricher.enrichOutcome(input) }
                val e = (outcome as? LlmEnrichmentOutcome.Enriched)?.enrichment
                enrichment += EnrichmentTiming(
                    caseId = c.id,
                    type = type,
                    ms = ms,
                    pass = if (type == MediaType.RECEIPT) "text pass (receipt)" else "vision pass",
                    caption = e?.caption,
                    summary = e?.summary,
                    tags = e?.tags.orEmpty(),
                    space = e?.spaceCode,
                    failure = when (val o = outcome) {
                        is LlmEnrichmentOutcome.Failed -> o.reason
                        LlmEnrichmentOutcome.Unavailable -> "model unavailable"
                        is LlmEnrichmentOutcome.Enriched -> null
                    }
                )
                progress("enrich ${i + 1}/${cases.size} ${c.id} ($ms ms)")
            }
        }

        val info = OcrBenchRunInfo(
            label = label,
            startedAt = startedAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")),
            device = "${Build.MANUFACTURER} ${Build.MODEL}",
            appVersion = BuildConfig.VERSION_NAME,
            gemmaPrompts = GEMMA_PROMPTS.map { it.second },
            gemmaMaxTokens = OcrBenchPrompts.TRANSCRIBE_MAX_TOKENS
        )
        val name = startedAt.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + "-" + label
        val dir = File(ctx.filesDir, "ocr-bench/runs/$name").apply { mkdirs() }
        File(dir, "report.md").writeText(OcrBenchReport.toMarkdown(info, cases, runs, enrichment))
        File(dir, "results.tsv").writeText(OcrBenchReport.toTsv(runs))
        return dir
    }

    private fun detectTypes(setDir: File, cases: List<OcrBenchCase>, texts: Map<String, String>): Map<String, MediaType> =
        cases.associate { c -> c.id to MediaTypeDetector.detect(ImageSignalReader.read(file(setDir, c), texts[c.id])) }

    private fun file(setDir: File, case: OcrBenchCase) = File(setDir, case.file)

    private inline fun timed(block: () -> Unit): Long {
        val t = System.nanoTime()
        block()
        return (System.nanoTime() - t) / 1_000_000
    }
}
