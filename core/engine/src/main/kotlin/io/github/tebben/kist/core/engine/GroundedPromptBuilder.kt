package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MemoryRecord
import java.time.LocalDate

/**
 * Formats compact, grounded single-pass prompts for small on-device LLMs
 * so answers stay factual, concise, and strictly cited with `[MEM·XXX]`.
 */
object GroundedPromptBuilder {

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
        if (dateHints.isNotEmpty()) {
            appendLine()
            appendLine("Deterministic Calendar Hints:")
            dateHints.forEach { appendLine("- $it") }
        }
        appendLine()
        appendLine("Archive:")
        candidates.forEach { rec ->
            append("[${rec.raw.code}] (${rec.raw.capturedDate} ${rec.raw.capturedTime}")
            rec.raw.exifLocation?.let { append(" · $it") }
            appendLine(" · ${rec.space.name}):")
            appendLine("Raw: ${rec.raw.rawText}")
            rec.derived.ocrText?.takeIf { it.isNotBlank() }?.let { appendLine("OCR: $it") }
            rec.derived.structuredFacts?.takeIf { it.isNotBlank() }?.let { appendLine("Facts: $it") }
        }
        appendLine()
        appendLine("Question: $question")
        append("Answer:")
    }
}
