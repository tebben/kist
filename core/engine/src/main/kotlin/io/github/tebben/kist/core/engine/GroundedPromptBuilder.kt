package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryRecord
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Formats compact, grounded single-pass prompts for small on-device LLMs
 * so answers stay factual, concise, and strictly cited with `[MEM·XXX]`.
 */
object GroundedPromptBuilder {

    /** Per-record OCR budget keeping 5 receipts/documents comfortably inside a 4k-token on-device context window. */
    const val MAX_OCR_CHARS_PER_RECORD = 1_400

    /** Per-record raw-text budget so long pasted notes or articles stay bounded and query-centered. */
    const val MAX_RAW_CHARS_PER_RECORD = 1_200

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
     * A record's header date is when it was saved, which is rarely when the ticket, appointment or trip in it
     * happens. Without this, "when were we at the concert?" was answered with the save date, or refused.
     */
    const val DATE_RULE =
        "Each record header shows when it was saved in Kist. For when something happened or happens, " +
            "use the record's \"Dates named\" line or dates in its text."

    /** Record line listing the dates found in its text ([EventDateExtractor]), e.g. `2026-09-18 16:30 (Friday)`. */
    const val DATES_LABEL = "Dates named:"

    /** Dates per record in the prompt; tickets repeat theirs, and longer lists are mostly noise. */
    const val MAX_DATES_PER_RECORD = 3

    /**
     * Dates to tell the model about [rec]: the date the user set as its event (ADR 0023) first, then the other dates
     * its text names.
     */
    fun datesFor(rec: MemoryRecord): List<EventDate> {
        val set = rec.raw.userEvent?.start ?: return rec.derived.eventDates
        return listOf(set) + rec.derived.eventDates.filter { it.date != set.date }
    }

    /**
     * `2026-09-18 16:30 (Friday)`, or with [today] `2026-09-18 16:30 (Friday, 90 days ago)`: weekday and distance
     * spelled out so the model need not compute them.
     */
    fun describeDate(date: EventDate, today: LocalDate? = null): String {
        val weekday = date.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        val distance = today?.let { ", " + relativeDays(date.date, it) }.orEmpty()
        return "${date.label} ($weekday$distance)"
    }

    private fun relativeDays(date: LocalDate, today: LocalDate): String {
        val days = ChronoUnit.DAYS.between(today, date)
        return when {
            days == 0L -> "today"
            days == 1L -> "tomorrow"
            days == -1L -> "yesterday"
            days > 0 -> "in $days days"
            else -> "${-days} days ago"
        }
    }

    /**
     * Heading of the recent-turns block. Facts still come only from the Archive; the conversation is there so
     * a follow-up such as "and what time?" can be read as "what time is the dentist?".
     */
    const val CONVERSATION_HEADER =
        "Conversation so far (use it only to understand what the new question refers to; facts come from the Archive):"

    /**
     * `Today: 2026-12-19 (Saturday), 20:20`: weekday spelled out and the local time added so "this weekend" or
     * "later today" need no calendar maths from a small model. Without [now] the time is left out.
     */
    fun todayLine(today: LocalDate, now: LocalTime? = null): String {
        val weekday = today.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        val time = now?.let { ", " + String.format(Locale.ROOT, "%02d:%02d", it.hour, it.minute) }.orEmpty()
        return "Today: $today ($weekday)$time"
    }

    fun buildPrompt(
        question: String,
        today: LocalDate,
        candidates: List<MemoryRecord>,
        dateHints: List<String> = emptyList(),
        history: List<ConversationTurn> = emptyList(),
        /** Local time of the question, read through `KistClock` by the caller; null leaves it out. */
        now: LocalTime? = null,
        /** Code of the record whose image is attached to this multimodal request (e.g. `MEM·014`), or null. */
        attachedImageCode: String? = null
    ): String = buildString {
        appendLine("You are Kist, an offline personal memory assistant.")
        appendLine(todayLine(today, now))
        appendLine("Rules: Answer in 1-2 concise sentences using ONLY the Archive records below.")
        appendLine("Cite supporting record codes verbatim like [MEM·014]. If unknown, say so.")
        appendLine(LIST_RULE)
        appendLine(NAME_RULE)
        appendLine(DATE_RULE)
        if (attachedImageCode != null) {
            appendLine("Attached image: shows record [$attachedImageCode]. Inspect it for visual details not in the text and cite [$attachedImageCode] when using it.")
        }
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
            val rawExcerpt = PassageExtractor.extract(
                text = rec.raw.text,
                query = question,
                maxChars = MAX_RAW_CHARS_PER_RECORD,
                flattenNewlines = false
            )
            appendLine("Raw: $rawExcerpt")
            datesFor(rec).take(MAX_DATES_PER_RECORD).takeIf { it.isNotEmpty() }?.let { dates ->
                appendLine("$DATES_LABEL ${dates.joinToString(", ") { describeDate(it) }}")
            }
            rec.raw.mediaName?.let { appendLine("File: $it") }
            rec.derived.ocrText?.takeIf { it.isNotBlank() }?.let { ocr ->
                val ocrExcerpt = PassageExtractor.extract(
                    text = ocr,
                    query = question,
                    maxChars = MAX_OCR_CHARS_PER_RECORD,
                    flattenNewlines = true
                )
                appendLine("OCR: $ocrExcerpt")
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
