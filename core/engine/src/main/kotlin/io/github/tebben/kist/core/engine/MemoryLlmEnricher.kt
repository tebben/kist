package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.Space
import kotlin.coroutines.cancellation.CancellationException

/** Everything the enrichment pass may read about one memory (raw truth + existing derived text). */
data class LlmEnrichmentInput(
    val kind: MemoryKind,
    val rawText: String,
    val capturedDate: String,
    val ocrText: String?,
    val structuredFacts: String?,
    val exifLocation: String?,
    val imagePath: String?,
    val candidateSpaces: List<Space>
)

/** Compact prompts for Gemma-class on-device models; line-oriented output parses far more reliably than JSON. */
object LlmEnrichmentPrompts {

    const val MAX_OCR_CHARS = 1_200
    const val MAX_RAW_CHARS = 1_500

    const val PHOTO_CAPTION_PROMPT =
        "Describe this photo in one factual sentence (max 25 words). Mention visible objects, " +
            "places, readable text, brands, or model numbers. Do not guess names of people."

    fun buildEnrichmentPrompt(input: LlmEnrichmentInput, caption: String?): String = buildString {
        appendLine("You index a private offline memory archive. Read the memory and reply with exactly these lines:")
        appendLine("SUMMARY: one factual sentence, max 25 words, keep names, numbers, dates and codes verbatim")
        appendLine("TAGS: 2-${LlmEnrichmentParser.MAX_TAGS} short lowercase topic keywords, comma separated")
        if (input.candidateSpaces.isNotEmpty()) {
            appendLine("SPACE: the single best matching space code from the list below, or NONE")
            appendLine()
            appendLine("Spaces:")
            input.candidateSpaces.forEach { space ->
                val desc = space.description.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()
                appendLine("- ${space.code}: ${space.name}$desc")
            }
        }
        appendLine()
        appendLine("Memory (${input.kind.name.lowercase()}, ${input.capturedDate}):")
        appendLine("Note: ${input.rawText.take(MAX_RAW_CHARS)}")
        caption?.takeIf { it.isNotBlank() }?.let { appendLine("Photo: $it") }
        input.exifLocation?.takeIf { it.isNotBlank() }?.let { appendLine("Location: $it") }
        input.ocrText?.takeIf { it.isNotBlank() }?.let { appendLine("OCR: ${it.take(MAX_OCR_CHARS)}") }
        input.structuredFacts?.takeIf { it.isNotBlank() }?.let { appendLine("Facts: $it") }
        appendLine()
        append("Do not invent facts that are not in the memory.")
    }
}

/**
 * Single-pass local AI enrichment: optional photo caption via [LlmEngine.describeImage], then one
 * [LlmEngine.generate] call yielding summary, topic tags, and (optionally) an LLM-proposed Space.
 *
 * [acquireEngine] must return a *real*, loaded model or `null`; the extractive stub is never used here
 * so placeholder text is never persisted as AI-derived metadata.
 */
class MemoryLlmEnricher(
    private val acquireEngine: suspend () -> LlmEngine?,
    private val isEngineAvailable: () -> Boolean,
    private val routeSpaces: Boolean = true,
    private val maxTokens: Int = 160
) {

    /** True when a real model is installed and selected, so enrichment should be attempted. */
    val isAvailable: Boolean
        get() = isEngineAvailable()

    suspend fun enrich(input: LlmEnrichmentInput): MemoryLlmEnrichment? {
        val engine = acquireEngine() ?: return null
        return try {
            val caption = if (input.kind == MemoryKind.PHOTO && input.imagePath != null) {
                LlmEnrichmentParser.cleanCaption(
                    engine.describeImage(input.imagePath, LlmEnrichmentPrompts.PHOTO_CAPTION_PROMPT)
                )
            } else {
                null
            }

            val spaces = if (routeSpaces) input.candidateSpaces else emptyList()
            val prompt = LlmEnrichmentPrompts.buildEnrichmentPrompt(input.copy(candidateSpaces = spaces), caption)
            val parsed = LlmEnrichmentParser.parseEnrichment(
                raw = engine.generate(prompt, maxTokens),
                allowedSpaceCodes = spaces.map { it.code }.toSet()
            )
            if (caption == null && parsed.summary == null && parsed.tags.isEmpty()) return null

            MemoryLlmEnrichment(
                caption = caption,
                summary = parsed.summary,
                tags = parsed.tags,
                spaceCode = parsed.spaceCode,
                modelId = engine.modelId
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: IllegalStateException) {
            null
        }
    }
}
