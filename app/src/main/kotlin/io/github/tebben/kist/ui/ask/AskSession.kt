package io.github.tebben.kist.ui.ask

import io.github.tebben.kist.core.engine.AskProgress
import io.github.tebben.kist.core.model.AskResult
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.SourceCitation
import io.github.tebben.kist.core.model.Space
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The one active Ask conversation. Kist keeps no chat archive: memories are the source of truth, and a
 * useful answer is kept with SAVE (a normal memory). This only lets the open conversation survive leaving
 * the app or Android ending the process, and it ends by itself after [IDLE_RESET_MS] without a question.
 */
data class AskSession(
    val answers: List<AnsweredAsk> = emptyList(),
    /** Time of the last question or answer; drives the idle reset. */
    val lastActivityMs: Long = 0L
) {
    fun isExpired(nowMs: Long): Boolean = answers.isNotEmpty() && nowMs - lastActivityMs >= IDLE_RESET_MS

    /** This session, or a fresh one when it has been idle too long. */
    fun freshIfIdle(nowMs: Long): AskSession = if (isExpired(nowMs)) AskSession() else this

    companion object {
        const val IDLE_RESET_MS = 30 * 60_000L
    }
}

/** Stores [AskSession] as one small JSON file in app-private storage; overwritten on every change. */
class AskSessionStore(private val file: File) {

    fun load(): AskSession = runCatching {
        if (!file.isFile) AskSession() else AskSessionCodec.decode(file.readText())
    }.getOrDefault(AskSession())

    fun save(session: AskSession) {
        runCatching {
            if (session.answers.isEmpty()) {
                file.delete()
            } else {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(AskSessionCodec.encode(session))
                tmp.renameTo(file)
            }
        }
    }
}

internal object AskSessionCodec {
    private const val VERSION = 1

    fun encode(session: AskSession): String = JSONObject()
        .put("v", VERSION)
        .put("lastActivityMs", session.lastActivityMs)
        .put("answers", JSONArray().apply { session.answers.forEach { put(answer(it)) } })
        .toString()

    fun decode(json: String): AskSession {
        val root = JSONObject(json)
        if (root.optInt("v") != VERSION) return AskSession()
        val answers = root.getJSONArray("answers")
        return AskSession(
            answers = (0 until answers.length()).map { readAnswer(answers.getJSONObject(it)) },
            lastActivityMs = root.getLong("lastActivityMs")
        )
    }

    private fun answer(a: AnsweredAsk) = JSONObject()
        .put("question", a.result.question)
        .put("answer", a.result.answer)
        .put("usedDateMath", a.result.usedDateMath)
        .put("model", a.result.usedModelId)
        .put("savedAs", a.savedAs ?: JSONObject.NULL)
        .put("citations", JSONArray().apply { a.result.citations.forEach { put(citation(it)) } })
        .put("steps", JSONArray().apply {
            a.steps.forEach { step ->
                put(
                    JSONObject()
                        .put("p", progressKey(step.progress))
                        .put("start", step.startedAtMs)
                        .put("end", step.finishedAtMs ?: step.startedAtMs)
                )
            }
        })

    private fun readAnswer(o: JSONObject): AnsweredAsk {
        val cites = o.getJSONArray("citations")
        val steps = o.getJSONArray("steps")
        return AnsweredAsk(
            result = AskResult(
                question = o.getString("question"),
                answer = o.getString("answer"),
                citations = (0 until cites.length()).map { readCitation(cites.getJSONObject(it)) },
                usedDateMath = o.getBoolean("usedDateMath"),
                usedModelId = o.getString("model")
            ),
            steps = (0 until steps.length()).mapNotNull { i ->
                val s = steps.getJSONObject(i)
                readProgress(s.getString("p"))?.let { AskStep(it, s.getLong("start"), s.getLong("end")) }
            },
            savedAs = o.optString("savedAs").takeIf { !o.isNull("savedAs") && it.isNotEmpty() }
        )
    }

    private fun citation(c: SourceCitation) = JSONObject()
        .put("id", c.memoryId)
        .put("code", c.memoryCode)
        .put("title", c.title)
        .put("date", c.capturedDate)
        .put("kind", c.kind.name)
        .put("media", c.mediaRelPath ?: JSONObject.NULL)
        .put("space", JSONObject()
            .put("id", c.space.id)
            .put("code", c.space.code)
            .put("name", c.space.name)
            .put("color", c.space.colorHex))

    private fun readCitation(o: JSONObject): SourceCitation {
        val sp = o.getJSONObject("space")
        return SourceCitation(
            memoryId = o.getLong("id"),
            memoryCode = o.getString("code"),
            title = o.getString("title"),
            capturedDate = o.getString("date"),
            space = Space(id = sp.getLong("id"), code = sp.getString("code"), name = sp.getString("name"), colorHex = sp.getLong("color")),
            kind = runCatching { MemoryKind.valueOf(o.getString("kind")) }.getOrDefault(MemoryKind.FACT),
            mediaRelPath = if (o.isNull("media")) null else o.getString("media")
        )
    }

    private fun progressKey(p: AskProgress): String = when (p) {
        AskProgress.Retrieving -> "R"
        is AskProgress.LoadingModel -> "L:${p.modelId}"
        is AskProgress.Generating -> "G:${p.modelId}"
    }

    private fun readProgress(key: String): AskProgress? = when {
        key == "R" -> AskProgress.Retrieving
        key.startsWith("L:") -> AskProgress.LoadingModel(key.removePrefix("L:"))
        key.startsWith("G:") -> AskProgress.Generating(key.removePrefix("G:"))
        else -> null
    }
}
