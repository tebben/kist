package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MemoryRecord
import java.time.LocalDate

/**
 * Formats compact, grounded single-pass prompts for small on-device LLMs
 * so answers stay factual, concise, and strictly cited with `[MEM·XXX]`.
 */
object GroundedPromptBuilder {

    /** Per-record OCR budget keeping 5 receipts well inside a 4k-token on-device context window. */
    const val MAX_OCR_CHARS_PER_RECORD = 1_200

    /** Heading of the date-math and spending hint block; [StubLlmEngine] reads hints from below it. */
    const val HINTS_HEADER = "Deterministic Hints (computed by Kist; trust these over your own math):"

    /**
     * Records mix Dutch and English; small models otherwise anglicise names (Marleen -> Marlene)
     * or translate the question's language away. [NameSpellingGuard] backs this up after generation.
     */
    const val NAME_RULE =
        "Copy names of people, places and things exactly as spelled in the records or the question; " +
            "never translate or correct them. Answer in the language of the question."

    fun buildPrompt(
        question: String,
        today: LocalDate,
        candidates: List<MemoryRecord>,
        dateHints: List<String> = emptyList()
    ): String = buildString {
        appendLine("You are Kist, an offline personal memory assistant.")
        appendLine("Today: $today")
        appendLine("Rules: Answer in 1-2 concise sentences using ONLY the Archive records below.")
        appendLine("Cite supporting record codes verbatim like [MEM·014]. If unknown, say so.")
        appendLine(NAME_RULE)
        if (dateHints.isNotEmpty()) {
            appendLine()
            appendLine(HINTS_HEADER)
            dateHints.forEach { appendLine("- $it") }
        }
        appendLine()
        appendLine("Archive:")
        candidates.forEach { rec ->
            append("[${rec.raw.code}] (${rec.raw.capturedDate} ${rec.raw.capturedTime}")
            PlaceLabels.display(rec)?.let { append(" · $it") }
            appendLine(" · ${rec.space.name}):")
            appendLine("Raw: ${rec.raw.text}")
            rec.raw.mediaName?.let { appendLine("File: $it") }
            rec.derived.ocrText?.takeIf { it.isNotBlank() }?.let { ocr ->
                appendLine("OCR: ${ocr.replace('\n', ' ').take(MAX_OCR_CHARS_PER_RECORD)}")
            }
            rec.derived.structuredFacts?.takeIf { it.isNotBlank() }?.let { appendLine("Facts: $it") }
            if (rec.derived.status == EnrichmentStatus.LLM_INDEXED) {
                rec.derived.summary?.takeIf { it.isNotBlank() }?.let { appendLine("AI summary: $it") }
            }
        }
        appendLine()
        appendLine("Question: $question")
        append("Answer:")
    }
}
