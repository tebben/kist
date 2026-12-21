package io.github.tebben.kist.debug

import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import io.github.tebben.kist.BuildConfig
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.KistContainer
import io.github.tebben.kist.core.data.KistDatabaseHelper
import io.github.tebben.kist.core.data.KistRepository
import io.github.tebben.kist.core.engine.HybridRecallPipeline
import io.github.tebben.kist.core.engine.LinkSuggester
import io.github.tebben.kist.core.engine.OfflinePlaceIndex
import io.github.tebben.kist.core.engine.eval.AskEvalCase
import io.github.tebben.kist.core.engine.eval.AskEvalReport
import io.github.tebben.kist.core.engine.eval.AskEvalRunInfo
import io.github.tebben.kist.core.engine.eval.AskEvalRunner
import io.github.tebben.kist.core.engine.eval.AskEvalSet
import io.github.tebben.kist.core.engine.eval.EvalLinks
import io.github.tebben.kist.core.engine.eval.EvalVault
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.LocationSource
import io.github.tebben.kist.core.model.MemoryMarkdown
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Debug-only entry point of the Ask eval, started by `just eval` (scripts/eval.sh). Never in release builds.
 *
 * Extras: `label` (names the run), `only` (comma-separated case ids or categories, for a quick partial run),
 * `compare` (a run folder name to compare with instead of the previous run).
 */
class DebugEvalReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_RUN_EVAL) return
        val app = context.applicationContext as KistApplication
        DebugEvalRunner.start(
            app.container,
            label = intent.getStringExtra("label")?.takeIf { it.isNotBlank() } ?: "run",
            only = intent.getStringExtra("only").orEmpty(),
            compareWith = intent.getStringExtra("compare")
        )
    }

    companion object {
        const val ACTION_RUN_EVAL = "io.github.tebben.kist.debug.RUN_EVAL"
    }
}

/**
 * Builds the eval vault in its own database (`kist_eval.db`, so the Kist Dev vault is never touched), embeds it with
 * the real search model, asks every [AskEvalSet] question through the real [HybridRecallPipeline] with the selected
 * Gemma, and writes `report.md` + `results.tsv` to `files/eval/runs/<time>-<label>/` (and a copy of the report to
 * Downloads/Kist eval, readable on the phone). Progress goes to `files/eval/status` and logcat tag `KistEval`.
 */
object DebugEvalRunner {

    private const val TAG = "KistEval"
    private const val EVAL_DB = "kist_eval.db"
    private val running = AtomicBoolean(false)

    fun start(container: KistContainer, label: String, only: String, compareWith: String?) {
        val ctx = container.appContext
        if (!running.compareAndSet(false, true)) {
            Log.w(TAG, "An eval is already running; ignoring the new request")
            return
        }
        val safeLabel = label.replace(Regex("[^A-Za-z0-9._-]+"), "-").take(40)
        container.appScope.launch(Dispatchers.IO) {
            val status = statusFile(ctx)
            try {
                status.writeText("starting\n")
                val dir = run(container, safeLabel, selectCases(only), compareWith) { line ->
                    status.writeText("$line\n")
                    Log.i(TAG, line)
                }
                status.writeText("done ${dir.absolutePath}\n")
                Log.i(TAG, "Report: ${dir.absolutePath}/report.md")
            } catch (t: Throwable) {
                Log.e(TAG, "Eval failed", t)
                status.writeText("failed ${t::class.simpleName}: ${t.message}\n")
            } finally {
                running.set(false)
            }
        }
    }

    private fun selectCases(only: String): List<AskEvalCase> {
        val wanted = only.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (wanted.isEmpty()) return AskEvalSet.cases
        return AskEvalSet.cases.filter { c ->
            c.id.lowercase() in wanted || c.category.name.lowercase() in wanted || c.language in wanted
        }.ifEmpty { error("No eval questions match '$only'") }
    }

    private suspend fun run(
        container: KistContainer,
        label: String,
        cases: List<AskEvalCase>,
        compareWith: String?,
        progress: (String) -> Unit
    ): File {
        val ctx = container.appContext
        val startedAt = LocalDateTime.now()

        progress("loading search model")
        var t = System.nanoTime()
        container.embeddingEngine.embedQuery("warm-up")
        val embeddingLoadMs = msSince(t)

        progress("building eval vault")
        t = System.nanoTime()
        ctx.deleteDatabase(EVAL_DB)
        val helper = KistDatabaseHelper(ctx, EVAL_DB)
        try {
            val places = runCatching {
                ctx.assets.open(KistContainer.OFFLINE_PLACES_ASSET).use { OfflinePlaceIndex.read(it) }
            }.getOrNull()
            val repository = KistRepository(
                context = ctx,
                dbHelper = helper,
                mediaManager = container.mediaManager,
                embeddingEngine = container.embeddingEngine,
                ocrEngine = container.ocrEngine,
                offlinePlaces = { places }
            )
            val keyById = EvalVaultWriter.write(helper)
            EvalVault.knownPlaces.forEach { p ->
                repository.addKnownPlace(p.name, p.spot.latitude, p.spot.longitude, p.radiusMeters)
            }
            progress("naming places and embedding")
            repository.resolvePlaces(recheckKnownPlaces = true)
            repository.updateSearchVectors { done, total -> progress("embedding $done/$total") }
            val vaultBuildMs = msSince(t)
            progress("checking suggested links")
            val suggestedLinks = EvalLinks.report(LinkSuggester(repository.listAllMemories(), EvalVault.TODAY), keyById, repository::linkScores)

            val llm = container.llmEngine
            var answerLoadMs = 0L
            if (llm.hasSelectedPrimary && !llm.isWarm) {
                progress("loading answer model")
                t = System.nanoTime()
                llm.warmUp()
                answerLoadMs = msSince(t)
            }

            val pipeline = HybridRecallPipeline(
                searchSource = repository,
                embeddingEngine = container.embeddingEngine,
                llmEngine = llm,
                resolveMediaPath = { relPath -> container.mediaManager.resolveMediaFile(relPath)?.absolutePath }
            )
            val results = AskEvalRunner(pipeline, keyById::get).run(cases) { i, n, r ->
                progress("question $i/$n ${if (r.passed) "pass" else "FAIL"} ${r.id} (${r.totalMs} ms)")
            }

            val info = AskEvalRunInfo(
                label = label,
                startedAt = startedAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")),
                device = "${Build.MANUFACTURER} ${Build.MODEL}",
                appVersion = BuildConfig.VERSION_NAME,
                embeddingModel = container.embeddingEngine.modelId,
                answerModel = llm.modelId,
                embeddingLoadMs = embeddingLoadMs,
                answerLoadMs = answerLoadMs,
                vaultSize = keyById.size,
                vaultBuildMs = vaultBuildMs
            )
            return writeRun(ctx, startedAt, label, info, results, compareWith, suggestedLinks)
        } finally {
            helper.close()
        }
    }

    private fun writeRun(
        ctx: Context,
        startedAt: LocalDateTime,
        label: String,
        info: AskEvalRunInfo,
        results: List<io.github.tebben.kist.core.engine.eval.AskEvalCaseResult>,
        compareWith: String?,
        suggestedLinks: String
    ): File {
        val runsDir = File(ctx.filesDir, "eval/runs").apply { mkdirs() }
        val name = startedAt.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + "-" + label
        val previousDir = compareWith?.let { File(runsDir, it) }
            ?: runsDir.listFiles()?.filter { it.isDirectory && File(it, "results.tsv").isFile }?.maxByOrNull { it.name }
        val previous = previousDir?.let { File(it, "results.tsv") }?.takeIf { it.isFile }
            ?.let { AskEvalReport.parseTsv(it.readText()) }
        val dir = File(runsDir, name).apply { mkdirs() }
        val report = AskEvalReport.toMarkdown(info, results, previous) + suggestedLinks
        File(dir, "results.tsv").writeText(AskEvalReport.toTsv(info, results))
        File(dir, "report.md").writeText(report)
        runCatching { copyToDownloads(ctx, "kist-eval-$name.md", report) }
            .onFailure { Log.w(TAG, "Could not copy the report to Downloads", it) }
        return dir
    }

    /** A copy in Downloads/Kist eval, so the report can be read on the phone without a laptop. */
    private fun copyToDownloads(ctx: Context, fileName: String, text: String) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, "text/markdown")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Kist eval")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
    }

    private fun statusFile(ctx: Context) = File(ctx.filesDir, "eval").apply { mkdirs() }.let { File(it, "status") }

    private fun msSince(start: Long) = (System.nanoTime() - start) / 1_000_000
}

/** Writes [EvalVault] into an empty eval database the way capture + enrichment would have stored it. */
private object EvalVaultWriter {

    /** Inserts every memory; returns vault key by database id. */
    fun write(helper: KistDatabaseHelper): Map<Long, String> {
        val db = helper.writableDatabase
        val keyById = mutableMapOf<Long, String>()
        db.beginTransaction()
        try {
            val spaceIds = mutableMapOf(EvalVault.Space.INBOX to 1L)
            for (space in EvalVault.Space.entries.filter { it != EvalVault.Space.INBOX }) {
                spaceIds[space] = db.insertOrThrow("spaces", null, ContentValues().apply {
                    put("code", space.code)
                    put("name", space.title)
                    put("description", space.description)
                    put("color_hex", space.colorHex)
                    put("created_at_iso", "${EvalVault.TODAY}T00:00:00")
                })
            }
            for (m in EvalVault.memories) {
                val capturedIso = m.captured.toString().let { if (it.length == 16) "$it:00" else it }
                val id = db.insertOrThrow("raw_memories", null, ContentValues().apply {
                    put("kind", m.kind.name)
                    put("raw_text", m.text)
                    put("media_rel_path", null as String?)
                    put("captured_at_iso", capturedIso)
                    put("captured_date", m.captured.toLocalDate().toString())
                    put("captured_time", m.captured.toLocalTime().toString())
                    put("exif_location", null as String?)
                    put("media_name", m.fileName)
                })
                keyById[id] = m.key
                val spaceId = spaceIds.getValue(m.space)
                db.insertOrThrow("derived_enrichments", null, ContentValues().apply {
                    put("memory_id", id)
                    put("space_id", spaceId)
                    put("space_user_locked", if (spaceId != 1L) 1 else 0)
                    put("ocr_text", m.ocrText)
                    put("summary", m.summary)
                    put("structured_facts", m.structuredFacts)
                    put("tags_json", JSONArray(m.tags).toString())
                    put("pipeline_version", KistDatabaseHelper.PIPELINE_VERSION)
                    put("model_id", "eval-vault")
                    put("status", EnrichmentStatus.LLM_INDEXED.name)
                    put("updated_at_iso", capturedIso)
                    put("media_type", m.mediaType?.name)
                    put("event_dates", m.eventDates.takeIf { it.isNotEmpty() }?.let { d -> JSONArray(d.map { it.token }).toString() })
                })
                // Same columns FtsIndex writes; resolvePlaces rewrites the located rows with their town.
                db.insertOrThrow(KistDatabaseHelper.FTS_TABLE, null, ContentValues().apply {
                    put("docid", id)
                    put("memory_id", id)
                    put("raw_text", listOfNotNull(MemoryMarkdown.toPlainText(m.text), m.fileName).joinToString(" "))
                    put("ocr_text", m.ocrText.orEmpty())
                    put("summary", m.summary.orEmpty())
                    put("structured_facts", m.structuredFacts.orEmpty())
                    put("tags", m.tags.joinToString(" "))
                    put("exif_location", "")
                })
                m.spot?.let { spot ->
                    db.insertOrThrow("memory_locations", null, ContentValues().apply {
                        put("memory_id", id)
                        put("latitude", spot.latitude)
                        put("longitude", spot.longitude)
                        put("source", LocationSource.EXIF.name)
                        put("recorded_at_iso", capturedIso)
                    })
                }
            }
            val idByKey = keyById.entries.associate { (id, key) -> key to id }
            for ((a, b) in EvalVault.links) {
                val pair = listOf(idByKey.getValue(a), idByKey.getValue(b)).sorted()
                db.insertOrThrow("memory_links", null, ContentValues().apply {
                    put("low_id", pair[0])
                    put("high_id", pair[1])
                    put("status", "LINKED")
                    put("set_at_iso", "${EvalVault.TODAY}T00:00:00")
                })
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return keyById
    }
}
