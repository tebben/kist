package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MediaType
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
    val candidateSpaces: List<Space>,
    /** Detected media type; `null` lets [kind] decide (see [MediaType.resolve]). */
    val mediaType: MediaType? = null,
    /** Original name of an attached file, e.g. `factuur-2026-1234.pdf`. */
    val fileName: String? = null
) {
    /** Effective image type, or `null` for notes. */
    val effectiveMediaType: MediaType? get() = MediaType.resolve(kind, mediaType)
}

/** Compact prompts for Gemma-class on-device models; line-oriented output parses far more reliably than JSON. */
object LlmEnrichmentPrompts {

    const val MAX_OCR_CHARS = 1_200
    const val MAX_RAW_CHARS = 1_500

    /** OCR excerpt handed to the vision prompt; the VLM sees a downscaled image and misreads small text. */
    const val MAX_CAPTION_OCR_CHARS = 800

    const val PHOTO_CAPTION_PROMPT =
        "Describe this photo in one factual sentence (max 25 words). Mention visible objects, " +
            "places, readable text, brands, or model numbers. Do not guess names of people."

    const val SCREENSHOT_CAPTION_PROMPT =
        "This is a screenshot. In one or two factual sentences (max 45 words) say which app or website " +
            "it shows and what it is about: the conversation, article, booking, order, or setting, with the key " +
            "names, numbers, and dates. Do not guess anything that is not visible."

    const val DOCUMENT_CAPTION_PROMPT =
        "This is a photo of a document. In one or two factual sentences (max 45 words) say what kind of " +
            "document it is, who it is from, and what it is about, keeping names, numbers, and dates verbatim."

    const val TICKET_CAPTION_PROMPT =
        "This is a ticket. In one or two factual sentences (max 45 words) say what event, trip, or flight it is " +
            "for, with the date, time, venue or route, seat, and booking code verbatim. Do not guess anything that is " +
            "not visible."

    /** Vision prompt for [type], or `null` when the image needs no caption (receipts use OCR facts). */
    fun captionPrompt(type: MediaType, ocrText: String?): String? {
        val base = when (type) {
            MediaType.PHOTO -> return PHOTO_CAPTION_PROMPT
            MediaType.RECEIPT -> return null
            MediaType.SCREENSHOT -> SCREENSHOT_CAPTION_PROMPT
            MediaType.TICKET -> TICKET_CAPTION_PROMPT
            MediaType.DOCUMENT -> DOCUMENT_CAPTION_PROMPT
        }
        val ocr = ocrText?.takeIf { it.isNotBlank() } ?: return base
        return "$base\nText read from the image by OCR (may contain errors):\n${ocr.take(MAX_CAPTION_OCR_CHARS)}"
    }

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
        val type = input.effectiveMediaType
        appendLine("Memory (${(type?.name ?: input.kind.name).lowercase()}, ${input.capturedDate}):")
        appendLine("Note: ${input.rawText.take(MAX_RAW_CHARS)}")
        input.fileName?.takeIf { it.isNotBlank() }?.let { appendLine("File: $it") }
        caption?.takeIf { it.isNotBlank() }?.let { appendLine("${captionLabel(type)}: $it") }
        input.exifLocation?.takeIf { it.isNotBlank() }?.let { appendLine("Location: $it") }
        // File text is the document itself, not an OCR reading of a picture.
        val textLabel = if (input.kind == MemoryKind.FILE) "Text" else "OCR"
        input.ocrText?.takeIf { it.isNotBlank() }?.let { appendLine("$textLabel: ${it.take(MAX_OCR_CHARS)}") }
        input.structuredFacts?.takeIf { it.isNotBlank() }?.let { appendLine("Facts: $it") }
        appendLine()
        append("Do not invent facts that are not in the memory.")
    }

    private fun captionLabel(type: MediaType?): String = when (type) {
        MediaType.SCREENSHOT -> "Screenshot"
        MediaType.TICKET -> "Ticket"
        MediaType.DOCUMENT -> "Document"
        else -> "Photo"
    }
}

/**
 * Single-pass local AI enrichment: an optional type-specific image caption via [LlmEngine.describeImage]
 * (photos, screenshots, tickets, and documents; receipts rely on OCR facts), then one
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
            val captionPrompt = input.effectiveMediaType
                ?.takeIf { input.imagePath != null }
                ?.let { LlmEnrichmentPrompts.captionPrompt(it, input.ocrText) }
            val caption = captionPrompt?.let { prompt ->
                LlmEnrichmentParser.cleanCaption(engine.describeImage(input.imagePath!!, prompt))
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
