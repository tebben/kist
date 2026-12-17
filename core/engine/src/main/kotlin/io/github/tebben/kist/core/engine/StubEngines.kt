package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.ModelMemoryTier
import io.github.tebben.kist.core.model.ModelRole
import io.github.tebben.kist.core.model.QueryTokenizer
import java.io.File
import kotlin.math.sqrt

/**
 * Deterministic hashed-ngram 256-dim local embedding engine used when EmbeddingGemma weights
 * are not yet downloaded and inside fast JVM unit tests.
 */
class LocalHeuristicEmbeddingEngine(
    override val dimensions: Int = 256,
    override val modelId: String = "kist-local-hash-256d"
) : EmbeddingEngine {
    override val isReady: Boolean = true

    override suspend fun embedDocument(text: String): FloatArray = hashEmbed(text)

    override suspend fun embedQuery(query: String): FloatArray = hashEmbed(query)

    private fun hashEmbed(text: String): FloatArray {
        val vec = FloatArray(dimensions)
        val tokens = QueryTokenizer.contentTerms(text, minLength = 2)

        for (token in tokens) {
            addFeature(vec, token, weight = 1.5f)
            if (token.length >= 3) {
                for (i in 0..token.length - 3) {
                    addFeature(vec, token.substring(i, i + 3), weight = 0.6f)
                }
            }
        }

        var norm = 0.0
        for (v in vec) norm += (v * v).toDouble()
        val denom = sqrt(norm).toFloat()
        if (denom > 0f) {
            for (i in vec.indices) vec[i] /= denom
        }
        return vec
    }

    private fun addFeature(vec: FloatArray, feature: String, weight: Float) {
        val bucket = (feature.hashCode() and 0x7fffffff) % dimensions
        vec[bucket] += weight
    }
}

/**
 * Deterministic grounded prompt responder used before Gemma 4 `.litertlm` weights are loaded.
 * Extracts directly from the grounded Archive prompt without fabricating facts.
 */
class StubLlmEngine(
    override val modelId: String = "extractive-local-stub"
) : LlmEngine {
    override val isReady: Boolean = true

    override suspend fun generate(prompt: String, maxTokens: Int): String {
        val hintsSection = prompt.substringAfter(GroundedPromptBuilder.HINTS_HEADER, "")
            .substringBefore("Archive:")
            .trim()
        val firstRecordBlock = prompt.substringAfter("Archive:", "")
            .substringBefore("Question:")
            .trimStart()
            .substringBefore("\n[MEM·")
        val archiveLines = firstRecordBlock
            .lines()
            .filter { it.isNotBlank() }

        val firstHeader = archiveLines.firstOrNull { it.startsWith("[MEM·") }.orEmpty()
        val code = Regex("""\[(MEM·\d+)\]""").find(firstHeader)?.groupValues?.get(1)
        val rawLine = archiveLines.firstOrNull { it.startsWith("Raw:") }
            ?.removePrefix("Raw:")?.trim().orEmpty()
        val ocrLine = archiveLines.firstOrNull { it.startsWith("OCR:") }
            ?.removePrefix("OCR:")?.trim().orEmpty()
        val factsLine = archiveLines.firstOrNull { it.startsWith("Receipt facts:") }
            ?.removePrefix("Receipt facts:")?.trim().orEmpty()
        // A date the record names (a ticket's event date) answers "when" better than the save date in the header.
        val namedDate = archiveLines.firstOrNull { it.startsWith(GroundedPromptBuilder.DATES_LABEL) }
            ?.let { Regex("""\d{4}-\d{2}-\d{2}(?: \d{2}:\d{2})?""").find(it)?.value }
        val dateMatch = namedDate ?: Regex("""\((\d{4}-\d{2}-\d{2})""").find(firstHeader)?.groupValues?.get(1)

        if (hintsSection.isNotBlank()) {
            val nextBday = Regex("""next_birthday=(\d{4}-\d{2}-\d{2})""").find(hintsSection)?.groupValues?.get(1)
            val age = Regex("""turning_age=(\d+)""").find(hintsSection)?.groupValues?.get(1)
            val dob = Regex("""birth_date=(\d{4}-\d{2}-\d{2})""").find(hintsSection)?.groupValues?.get(1)
            if (dob != null && nextBday != null && age != null) {
                val cite = code?.let { " [$it]" }.orEmpty()
                return "Birthday is $dob — on $nextBday, age will be $age.$cite"
            }
        }

        val snippet = joinWithoutRepeats(listOf(rawLine, ocrLine, factsLine))
        val question = prompt.substringAfterLast("Question:", "").substringBefore("\n").trim()
        val dateSuffix = dateMatch
            ?.takeIf { TimeQuestion.shouldAddCaptureDate(question, snippet) }
            ?.let { " ($it)" }
            .orEmpty()
        val cite = code?.let { " [$it]" }.orEmpty()
        return "$snippet$dateSuffix$cite".trim()
    }

    /**
     * Joins the Raw / OCR / Receipt facts lines with ` · `, dropping any `·`-separated part already present in the
     * text kept so far. Receipt facts often restate the OCR (store, total, date), which would otherwise show twice.
     */
    private fun joinWithoutRepeats(lines: List<String>): String {
        val kept = mutableListOf<String>()
        for (part in lines.flatMap { it.split(" · ") }.map { it.trim() }.filter { it.isNotEmpty() }) {
            val soFar = kept.joinToString(" ").normalizedForCompare()
            if (part.normalizedForCompare() !in soFar) kept += part
        }
        return kept.joinToString(" · ")
    }

    private fun String.normalizedForCompare(): String =
        lowercase().replace(Regex("""[\s.,;:]+$"""), "").replace(Regex("""\s+"""), " ")

    override suspend fun describeImage(imagePath: String, prompt: String): String =
        "Photo captured locally (${imagePath.substringAfterLast('/')})."

    override suspend fun unload() = Unit
}

/** Deterministic placeholder OCR engine when PaddleOCR Mobile weights are not installed. */
class StubOcrEngine(
    override val modelId: String = DEFAULT_MODEL_ID
) : OcrEngine {
    override val isReady: Boolean = true

    override suspend fun recognizeText(imagePath: String): String = ""

    companion object {
        const val DEFAULT_MODEL_ID = "paddleocr-stub-v1"
    }
}

/**
 * Placeholder [ManagedModelRuntime] verifying installed model directory readiness on disk
 * until Milestone 2.2–2.4 attach real ONNX / LiteRT-LM sessions.
 */
class StubManagedModelRuntime(
    override val modelId: String,
    override val role: ModelRole,
    override val memoryTier: ModelMemoryTier,
    private val onUnload: suspend () -> Unit = {}
) : ManagedModelRuntime {
    @Volatile
    override var isLoaded: Boolean = false
        private set

    override suspend fun load(modelDirPath: String): Boolean {
        val dir = File(modelDirPath)
        if (!dir.isDirectory) return false
        isLoaded = true
        return true
    }

    override suspend fun unload() {
        isLoaded = false
        onUnload()
    }
}
