package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MemoryMarkdown

/** Structured AI enrichment parsed from one local LLM/VLM pass. Derived data only — never raw. */
data class MemoryLlmEnrichment(
    val caption: String?,
    val summary: String?,
    val tags: List<String>,
    val spaceCode: String?,
    val modelId: String
)

/** Parsed `CAPTION / SUMMARY / TAGS / SPACE` block before the model ID is attached. */
data class ParsedEnrichmentBlock(
    val summary: String?,
    val tags: List<String>,
    val spaceCode: String?,
    /** Only filled by the single-pass image reply ([parseImageEnrichment]). */
    val caption: String? = null
)

/**
 * Tolerant parser + sanitizer for small on-device model output. Gemma-class models occasionally wrap
 * replies in markdown, bold labels, thinking blocks, or echo `Answer:`; everything here is defensive.
 */
object LlmEnrichmentParser {

    const val MAX_TAGS = 6
    private const val MAX_TAG_LENGTH = 24
    private const val MAX_SUMMARY_CHARS = 240
    private const val MAX_CAPTION_CHARS = 280

    private val thinkingBlock = Regex("""(?is)<(think|thought|thinking)>.*?</\1>""")
    private val channelBlock = Regex("""(?is)<\|channel\|?>.*?<channel\|>""")
    private val controlTokens = Regex("""<(start|end)_of_turn>\s*(model|user)?|<\|?[a-z_]+\|?>""", RegexOption.IGNORE_CASE)
    private val codeFence = Regex("""```[a-zA-Z]*""")
    private val leadingAnswer = Regex("""^\s*(\*\*)?\s*(answer|antwoord)\s*:\s*(\*\*)?\s*""", RegexOption.IGNORE_CASE)
    private val fieldLine = Regex("""^[\s>*#\-]*\**\s*(summary|tags|space|caption)\s*\**\s*[\:=]\s*\**\s*(.*)$""", RegexOption.IGNORE_CASE)
    private val noneValues = setOf("none", "inbox", "n/a", "na", "null", "unknown", "-", "")

    /** Removes thinking blocks, chat-template control tokens, markdown fences, and echoed `Answer:` labels. */
    fun cleanModelText(raw: String): String {
        var text = raw
            .replace(thinkingBlock, "")
            .replace(channelBlock, "")
            .replace(controlTokens, "")
            .replace(codeFence, "")
            .trim()
        text = text.replace(leadingAnswer, "")
        return text.trim().trim('"').trim()
    }

    /**
     * True when [summary] says nothing beyond [source] (the user's note or the image caption): equal after
     * normalizing case, punctuation, and spacing, or wholly contained in it.
     */
    fun restatesNote(summary: String, source: String?): Boolean {
        val s = normalizeForEcho(summary)
        val n = source?.let(::normalizeForEcho).orEmpty()
        if (s.isEmpty() || n.isEmpty()) return false
        return " $n ".contains(" $s ")
    }

    private fun normalizeForEcho(text: String): String =
        text.lowercase().replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

    /** Normalizes a caption to a single tidy sentence-ish line. */
    fun cleanCaption(raw: String): String? {
        val firstMeaningful = cleanModelText(raw)
            .lines()
            .map { it.trim() }
            .map { line -> fieldLine.find(line)?.groupValues?.get(2)?.trim() ?: line }
            .firstOrNull { it.isNotBlank() }
            ?: return null
        return MemoryMarkdown.toPlainText(firstMeaningful.removePrefix("*").removeSuffix("*").trim())
            .trim()
            .take(MAX_CAPTION_CHARS)
            .ifBlank { null }
    }

    /**
     * Parses `SUMMARY:`, `TAGS:` and `SPACE:` lines. [allowedSpaceCodes] restricts SPACE to the user's
     * existing (non-Inbox) Space codes so hallucinated Spaces never reach the database.
     */
    fun parseEnrichment(raw: String, allowedSpaceCodes: Set<String>): ParsedEnrichmentBlock {
        var summary: String? = null
        var tags: List<String> = emptyList()
        var space: String? = null

        for (line in cleanModelText(raw).lines()) {
            val match = fieldLine.find(line) ?: continue
            val key = match.groupValues[1].lowercase()
            val value = match.groupValues[2].trim().trim('*').trim()
            when (key) {
                "summary" -> if (summary == null) summary = sanitizeSummary(value)
                "tags" -> if (tags.isEmpty()) tags = sanitizeTags(value)
                "space" -> if (space == null) space = matchSpaceCode(value, allowedSpaceCodes)
            }
        }
        return ParsedEnrichmentBlock(summary = summary, tags = tags, spaceCode = space)
    }

    /** Converts free-form tag lists (`#Running, trail shoes; Strava`) into `#running`, `#trail-shoes`, `#strava`. */
    fun sanitizeTags(value: String): List<String> =
        value.split(',', ';', '|', '\n')
            .asSequence()
            .map { it.trim().trimStart('#').trim().lowercase() }
            .map { it.replace(Regex("""[^\p{L}\p{N}]+"""), "-").trim('-') }
            .filter { it.length in 2..MAX_TAG_LENGTH }
            .filter { it !in noneValues }
            .map { "#$it" }
            .distinct()
            .take(MAX_TAGS)
            .toList()

    /** Returns the canonical Space code matching [value] (case-insensitive, `#`/brackets tolerated) or `null`. */
    fun matchSpaceCode(value: String, allowedSpaceCodes: Set<String>): String? {
        val token = value.trim()
            .trim('[', ']', '#', '"', '\'', '.', '`')
            .substringBefore(' ')
            .substringBefore('(')
            .trim()
        if (token.lowercase() in noneValues) return null
        return allowedSpaceCodes.firstOrNull { it.equals(token, ignoreCase = true) }
    }

    /**
     * Parses the single-pass image reply: `CAPTION:`, `TAGS:` and `SPACE:` lines. When the model skipped the
     * `CAPTION:` label and just wrote the description, the first unlabelled line is taken as the caption.
     */
    fun parseImageEnrichment(raw: String, allowedSpaceCodes: Set<String>): ParsedEnrichmentBlock {
        val cleaned = cleanModelText(raw)
        val block = parseEnrichment(cleaned, allowedSpaceCodes)
        val labelled = cleaned.lines().firstNotNullOfOrNull { line ->
            fieldLine.find(line)
                ?.takeIf { it.groupValues[1].equals("caption", ignoreCase = true) }
                ?.groupValues?.get(2)
                ?.let(::cleanCaption)
        }
        val caption = labelled ?: cleaned.lines()
            .map { it.trim() }
            .firstOrNull { it.isNotBlank() && fieldLine.find(it) == null }
            ?.let(::cleanCaption)
        return block.copy(summary = null, caption = caption?.takeUnless { it.lowercase() in noneValues })
    }

    /** One plain sentence: stray `**bold**` or `` `code` `` from the model is unwrapped, never stored. */
    private fun sanitizeSummary(value: String): String? =
        value.takeIf { it.lowercase() !in noneValues }
            ?.let(MemoryMarkdown::toPlainText)
            ?.take(MAX_SUMMARY_CHARS)
            ?.trim()
            ?.ifBlank { null }
}
