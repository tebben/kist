package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.CapturePlaceholders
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

    const val RECIPE_CAPTION_PROMPT =
        "This is a recipe. In one or two factual sentences (max 45 words) name the dish and list its main " +
            "ingredients, with the servings, oven temperature, and cooking time verbatim when shown. Do not guess " +
            "anything that is not visible."

    /**
     * Vision prompt for [type], or `null` when the image needs no caption (receipts use OCR facts).
     * [language] is the language the caption must be written in (see [SummaryLanguagePolicy]).
     */
    fun captionPrompt(
        type: MediaType,
        ocrText: String?,
        language: LanguageOption = SummaryLanguages.ENGLISH
    ): String? {
        val base = when (type) {
            MediaType.PHOTO -> PHOTO_CAPTION_PROMPT
            MediaType.RECEIPT -> return null
            MediaType.SCREENSHOT -> SCREENSHOT_CAPTION_PROMPT
            MediaType.TICKET -> TICKET_CAPTION_PROMPT
            MediaType.RECIPE -> RECIPE_CAPTION_PROMPT
            MediaType.DOCUMENT -> DOCUMENT_CAPTION_PROMPT
        } + " " + SummaryLanguagePrompts.captionInstruction(language)
        val ocr = ocrText?.takeIf { it.isNotBlank() }?.takeIf { type != MediaType.PHOTO } ?: return base
        return "$base\nText read from the image by OCR (may contain errors):\n${ocr.take(MAX_CAPTION_OCR_CHARS)}"
    }

    /**
     * Summary instruction when the user typed a note with an attachment: the note is already stored verbatim,
     * so the summary should say what the attachment adds instead of restating it.
     */
    const val ATTACHMENT_SUMMARY_RULE =
        "SUMMARY: one factual sentence, max 25 words, about what the attachment shows or says, keep names, " +
            "numbers, dates and codes verbatim. The user's note is already saved, so do not repeat it"

    /** The caption is shown above the summary, so a summary that rewords it is just a second copy. */
    const val CAPTION_SAVED_RULE =
        "The %s line is already saved. The summary must not reword it; add what it leaves out."

    const val PLAIN_SUMMARY_RULE =
        "SUMMARY: one factual sentence, max 25 words, keep names, numbers, dates and codes verbatim"

    /** Recipes: the dish and what you need to know at a glance, not a restatement of every step. */
    const val RECIPE_SUMMARY_RULE =
        "SUMMARY: one factual sentence, max 25 words: the dish, its main ingredients, and the servings or " +
            "cooking time when given"

    fun buildEnrichmentPrompt(
        input: LlmEnrichmentInput,
        caption: String?,
        language: LanguageOption = SummaryLanguages.ENGLISH
    ): String = buildString {
        val note = userNote(input)
        val hasAttachment = input.kind != MemoryKind.FACT
        appendLine("You index a private offline memory archive. Read the memory and reply with exactly these lines.")
        appendLine(SummaryLanguagePrompts.summaryHeader(language))
        appendLine(
            when {
                hasAttachment && note != null -> ATTACHMENT_SUMMARY_RULE
                input.effectiveMediaType == MediaType.RECIPE -> RECIPE_SUMMARY_RULE
                else -> PLAIN_SUMMARY_RULE
            }
        )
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
        // A generated placeholder ("Captured photo") tells the model nothing, so it is left out.
        note?.let { text ->
            val label = if (hasAttachment) "User's note (context only)" else "Note"
            appendLine("$label: ${text.take(MAX_RAW_CHARS)}")
        }
        input.fileName?.takeIf { it.isNotBlank() }?.let { appendLine("File: $it") }
        caption?.takeIf { it.isNotBlank() }?.let { appendLine("${captionLabel(type)}: $it") }
        input.exifLocation?.takeIf { it.isNotBlank() }?.let { appendLine("Location: $it") }
        // File text is the document itself, not an OCR reading of a picture.
        val textLabel = if (input.kind == MemoryKind.FILE) "Text" else "OCR"
        input.ocrText?.takeIf { it.isNotBlank() }?.let { appendLine("$textLabel: ${it.take(MAX_OCR_CHARS)}") }
        input.structuredFacts?.takeIf { it.isNotBlank() }?.let { appendLine("Facts: $it") }
        appendLine()
        appendLine("Do not invent facts that are not in the memory.")
        if (!caption.isNullOrBlank()) appendLine(CAPTION_SAVED_RULE.format(captionLabel(type)))
        append(SummaryLanguagePrompts.summaryInstruction(language))
    }

    /** Language for this memory's caption, summary and tags under [setting]. */
    fun writingLanguage(input: LlmEnrichmentInput, setting: SummaryLanguage): LanguageOption =
        SummaryLanguagePolicy.resolve(setting, userNote(input), input.ocrText)

    /** The text the user typed, or `null` for a generated capture placeholder. */
    fun userNote(input: LlmEnrichmentInput): String? =
        input.rawText.trim().takeUnless { it.isEmpty() || CapturePlaceholders.isPlaceholder(it) }

    private fun captionLabel(type: MediaType?): String = when (type) {
        MediaType.SCREENSHOT -> "Screenshot"
        MediaType.TICKET -> "Ticket"
        MediaType.RECIPE -> "Recipe"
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
    private val maxTokens: Int = 160,
    /** Current Local Engine setting; read per memory so a change applies to the next capture. */
    private val summaryLanguage: () -> SummaryLanguage = { SummaryLanguage.DEFAULT },
    /** Meaning-based echo check; `null` keeps only the word-overlap check. */
    private val semanticEcho: SemanticEchoGuard? = null
) {

    /** Puts back the note's or OCR's spelling of names the model rewrote ([NameSpellingGuard]). */
    private fun restoreNames(summary: String, input: LlmEnrichmentInput): String =
        NameSpellingGuard.restore(
            summary,
            listOf(input.rawText, input.ocrText, input.structuredFacts, input.fileName, input.exifLocation)
        )

    /** True only when [summary] is clearly in a language other than [target]; unclear text counts as fine. */
    private fun isWrongLanguage(summary: String?, target: LanguageOption): Boolean {
        val detected = summary?.let(LanguageDetector::detect) ?: return false
        return detected != target.code
    }

    /** True when a real model is installed and selected, so enrichment should be attempted. */
    val isAvailable: Boolean
        get() = isEngineAvailable()

    suspend fun enrich(input: LlmEnrichmentInput): MemoryLlmEnrichment? =
        (enrichOutcome(input) as? LlmEnrichmentOutcome.Enriched)?.enrichment

    /**
     * Like [enrich], but says why nothing came back: no model could be loaded (not this memory's fault), or the
     * model failed or produced nothing usable for this memory.
     */
    suspend fun enrichOutcome(input: LlmEnrichmentInput): LlmEnrichmentOutcome {
        val engine = acquireEngine() ?: return LlmEnrichmentOutcome.Unavailable
        return try {
            val language = LlmEnrichmentPrompts.writingLanguage(input, summaryLanguage())
            val note = LlmEnrichmentPrompts.userNote(input)
            val captionPrompt = input.effectiveMediaType
                ?.takeIf { input.imagePath != null }
                ?.let { LlmEnrichmentPrompts.captionPrompt(it, input.ocrText, language) }
            val caption = captionPrompt?.let { prompt ->
                LlmEnrichmentParser.cleanCaption(engine.describeImage(input.imagePath!!, prompt))
            }

            val spaces = if (routeSpaces) input.candidateSpaces else emptyList()
            val prompt = LlmEnrichmentPrompts.buildEnrichmentPrompt(input.copy(candidateSpaces = spaces), caption, language)
            val allowedCodes = spaces.map { it.code }.toSet()
            var parsed = LlmEnrichmentParser.parseEnrichment(engine.generate(prompt, maxTokens), allowedCodes)
            // Small models drift back to English (or to the note's language); one retry with a louder line.
            if (isWrongLanguage(parsed.summary, language)) {
                val retryPrompt = prompt + "\n" + SummaryLanguagePrompts.retryInstruction(language)
                val retried = LlmEnrichmentParser.parseEnrichment(engine.generate(retryPrompt, maxTokens), allowedCodes)
                if (retried.summary != null && !isWrongLanguage(retried.summary, language)) parsed = retried
            }
            // Small models still echo the note or reword the caption now and then, sometimes translated; a
            // summary that only restates either adds nothing.
            val summary = parsed.summary?.let { restoreNames(it, input) }?.takeUnless {
                LlmEnrichmentParser.restatesNote(it, note) ||
                    AiSummaryText.paraphrases(it, caption) ||
                    semanticEcho?.restates(it, note) == true ||
                    semanticEcho?.restates(it, caption) == true
            }
            if (caption == null && summary == null && parsed.tags.isEmpty()) {
                return LlmEnrichmentOutcome.Failed("AI gave no usable text")
            }

            LlmEnrichmentOutcome.Enriched(
                MemoryLlmEnrichment(
                    caption = caption,
                    summary = summary,
                    tags = parsed.tags,
                    spaceCode = parsed.spaceCode,
                    modelId = engine.modelId
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            LlmEnrichmentOutcome.Failed(e.message?.takeIf { it.isNotBlank() } ?: "AI model error")
        }
    }
}

/** Result of one [MemoryLlmEnricher.enrichOutcome] call. */
sealed interface LlmEnrichmentOutcome {
    data class Enriched(val enrichment: MemoryLlmEnrichment) : LlmEnrichmentOutcome

    /** No real model is installed or it could not be loaded; nothing is wrong with the memory. */
    data object Unavailable : LlmEnrichmentOutcome

    /** The model ran on this memory and failed, or returned nothing usable. */
    data class Failed(val reason: String) : LlmEnrichmentOutcome
}
