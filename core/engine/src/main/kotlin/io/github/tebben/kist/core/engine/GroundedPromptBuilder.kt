package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MediaType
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

    /** Lists render as K.01 lists in Ask (see MemoryMarkdown); prose stays prose. */
    const val LIST_RULE =
        "When the answer lists several items or steps, put each on its own line starting with \"- \"; otherwise no markdown."

    /**
     * Records mix Dutch and English; small models otherwise anglicise names (Marleen -> Marlene)
     * or translate the question's language away. [NameSpellingGuard] backs this up after generation.
     */
    const val NAME_RULE =
        "Copy names of people, places and things exactly as spelled in the records or the question; " +
            "never translate or correct them. Answer in the language of the question."

    /**
     * Heading of the recent-turns block. Facts still come only from the Archive; the conversation is there so
     * a follow-up such as "and what time?" can be read as "what time is the dentist?".
     */
    const val CONVERSATION_HEADER =
        "Conversation so far (use it only to understand what the new question refers to; facts come from the Archive):"

    fun buildPrompt(
        question: String,
        today: LocalDate,
        candidates: List<MemoryRecord>,
        dateHints: List<String> = emptyList(),
        history: List<ConversationTurn> = emptyList()
    ): String = buildString {
        appendLine("You are Kist, an offline personal memory assistant.")
        appendLine("Today: $today")
        appendLine("Rules: Answer in 1-2 concise sentences using ONLY the Archive records below.")
        appendLine("Cite supporting record codes verbatim like [MEM·014]. If unknown, say so.")
        appendLine(LIST_RULE)
        appendLine(NAME_RULE)
        val turns = AskConversation.promptTurns(history)
        if (turns.isNotEmpty()) {
            appendLine()
            appendLine(CONVERSATION_HEADER)
            turns.forEach { turn ->
                appendLine("User: ${turn.question}")
                appendLine("Kist: ${turn.answer}")
            }
        }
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
            // Only receipts carry real facts (store, total, date, serials parsed from the OCR).
            rec.derived.structuredFacts
                ?.takeIf { rec.mediaType == MediaType.RECEIPT && it.isNotBlank() }
                ?.let { appendLine("Receipt facts: $it") }
            if (rec.derived.status == EnrichmentStatus.LLM_INDEXED) {
                rec.derived.summary?.takeIf { it.isNotBlank() }?.let { appendLine("AI summary: $it") }
            }
        }
        appendLine()
        appendLine("Question: $question")
        append("Answer:")
    }
}
