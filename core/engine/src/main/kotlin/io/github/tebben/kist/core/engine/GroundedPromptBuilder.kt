package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryFile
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
     * Records mix Dutch and English; small models otherwise anglicise names (Marieke -> Marike)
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

    /** Record line for a memory that is in the Archive because the user linked it to a hit (ADR 0028). */
    const val LINKED_LABEL = "Linked by the user, belongs with:"

    /** Dates per record in the prompt; tickets repeat theirs, and longer lists are mostly noise. */
    const val MAX_DATES_PER_RECORD = 3

    /**
     * Dates to tell the model about [rec]: its event as Calendar shows it (ADR 0023) first, then the other dates its
     * text names. [EventResolver] also reads "morgen", "zaterdag" and dates without a year, against the day the note
     * was saved, which a small model gets wrong.
     */
    fun datesFor(rec: MemoryRecord, today: LocalDate): List<EventDate> {
        val event = EventResolver.resolve(rec, today)?.start ?: return rec.derived.eventDates
        return listOf(event) + rec.derived.eventDates.filter { it.date != event.date }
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
     * a follow-up such as "and what time?" can be read as "what time is the dentist?". Earlier answers can be
     * incomplete, so the model is told to read the records again rather than build on them.
     */
    const val CONVERSATION_HEADER =
        "Conversation so far (only to understand what the new question refers to; earlier answers may be " +
            "incomplete, so take every fact again from the Archive):"

    /**
     * `Today: 2026-12-19 (Saturday), 20:20`: weekday spelled out and the local time added so "this weekend" or
     * "later today" need no calendar maths from a small model. Without [now] the time is left out.
     */
    fun todayLine(today: LocalDate, now: LocalTime? = null): String {
        val weekday = today.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        val time = now?.let { ", " + String.format(Locale.ROOT, "%02d:%02d", it.hour, it.minute) }.orEmpty()
        return "Today: $today ($weekday)$time"
    }

    /**
     * Who the model is and whose records it reads. Without it, Gemma echoed the notes' own voice ("We hebben ...")
     * instead of answering the person, because nothing said the records are the user's own notes.
     */
    const val ROLE =
        "You are Kist, the user's private memory assistant, running offline on the user's phone. " +
            "Each message gives you an Archive of notes, photos, receipts and documents the user saved about their " +
            "own life, in any language. First-person words in those records (I, we, my, our, in whatever language) " +
            "mean the user and the people with them. Talk to the user directly in the second person, like an " +
            "assistant answering them, using the plural form when the record speaks of several people. Never " +
            "answer in the first person as if you were the user."

    /**
     * What a good answer is. Replaces the old "1-2 concise sentences" rule, which made a small model keep only the
     * headline of a note that holds several moments (a dinner before a concert) and drop places and people.
     */
    val ANSWER_RULES: List<String> = listOf(
        "Use only the Archive records. If they do not hold the answer, say so plainly in one sentence.",
        "Answer the whole question with every relevant fact the records give: what happened, where (name the " +
            "place or venue), who was there, when, and amounts. If the question asks what else happened or what " +
            "was done, mention every activity the records describe, not only the main one.",
        "Keep the order and timing of events exactly as the records state it (what came before, during or " +
            "after something); never move an event to another moment.",
        "Keep it short: one sentence for a simple fact, a few sentences or a short list when there is more to " +
            "tell. No preamble and no repeating the question.",
        "Cite each record you use with its code exactly as written, like [MEM·014].",
        LIST_RULE,
        NAME_RULE,
        DATE_RULE,
        "Earlier turns of the conversation only show what a follow-up question refers to; they may be " +
            "incomplete, so take the facts again from the Archive."
    )

    /** The system turn for Ask: [ROLE] then [ANSWER_RULES]; the user turn carries only data ([buildPrompt]). */
    fun systemPrompt(): String = buildString {
        appendLine(ROLE)
        appendLine()
        appendLine("How to answer:")
        ANSWER_RULES.forEach { appendLine("- $it") }
    }.trimEnd()

    /**
     * Character budget for the system and user turns together. Gemma runs with a 4 096-token context that must
     * also hold the answer ([HybridRecallPipeline.ANSWER_MAX_TOKENS]) and, for visual questions, an image. Dutch
     * and English run at about 3.5 to 4 characters a token; 3 keeps a margin for OCR noise and numbers.
     */
    const val PROMPT_CHAR_BUDGET = 9_600

    /**
     * Repeated right above the final question: on the phone, Gemma E2B followed the system turn's facts rules but
     * still mirrored a question's "what did we do" with "We ate ...". Small models weigh the last lines most.
     */
    const val CLOSING_REMINDER =
        "Reply to the user in the second person (you), never in the first person (I, we), in the language of the question."

    /** Smallest per-record text excerpt the budget shrinks to before it drops whole records from the end. */
    private const val MIN_EXCERPT_CHARS = 300

    /**
     * The user turn: today, the question, earlier turns, hints, the Archive, and the question again at the end
     * (small models answer better when they know the question before reading and see it again right before
     * answering). Long records are cut to query-centred excerpts; when everything still exceeds
     * [PROMPT_CHAR_BUDGET] minus the system turn, excerpts shrink and finally the lowest-ranked records go.
     */
    fun buildPrompt(
        question: String,
        today: LocalDate,
        candidates: List<MemoryRecord>,
        dateHints: List<String> = emptyList(),
        history: List<ConversationTurn> = emptyList(),
        /** Local time of the question, read through `KistClock` by the caller; null leaves it out. */
        now: LocalTime? = null,
        /** Code of the record whose image is attached to this multimodal request (e.g. `MEM·014`), or null. */
        attachedImageCode: String? = null,
        /** The attached photo itself, named by its number when its record has several files. */
        attachedPhoto: MemoryFile? = null,
        /** The photo or file the question is about, by the id of a record with several ([MatchedFile]). */
        matchedFiles: Map<Long, MemoryFile> = emptyMap(),
        /** Code of the record each linked memory belongs with, by the linked memory's id. */
        linkedTo: Map<Long, String> = emptyMap(),
        /** What long records are excerpted around: for a follow-up, its words plus those of the question it continues. */
        passageQuery: String = question,
        charBudget: Int = PROMPT_CHAR_BUDGET - systemPrompt().length
    ): String {
        val head = buildString {
            appendLine(todayLine(today, now))
            if (attachedImageCode != null) {
                val record = candidates.firstOrNull { it.raw.code == attachedImageCode }
                val which = if (record != null && attachedPhoto != null && record.files.size > 1) "${photoName(record, attachedPhoto)} of " else ""
                appendLine("Attached image: shows ${which}record [$attachedImageCode]. Inspect it for visual details not in the text and cite [$attachedImageCode] when using it.")
            }
            appendLine("Question: $question")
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
        }
        val tail = "\n$CLOSING_REMINDER\nQuestion: $question"
        val recordBudget = charBudget - head.length - tail.length
        var rawCap = MAX_RAW_CHARS_PER_RECORD
        var ocrCap = MAX_OCR_CHARS_PER_RECORD
        var kept = candidates
        var archive = renderArchive(kept, today, passageQuery, linkedTo, matchedFiles, rawCap, ocrCap)
        while (archive.length > recordBudget && kept.size > 1) {
            if (rawCap > MIN_EXCERPT_CHARS || ocrCap > MIN_EXCERPT_CHARS) {
                rawCap = maxOf(MIN_EXCERPT_CHARS, rawCap * 3 / 4)
                ocrCap = maxOf(MIN_EXCERPT_CHARS, ocrCap * 3 / 4)
            } else {
                kept = kept.dropLast(1)
            }
            archive = renderArchive(kept, today, passageQuery, linkedTo, matchedFiles, rawCap, ocrCap)
        }
        return head + archive + tail
    }

    private fun renderArchive(
        records: List<MemoryRecord>,
        today: LocalDate,
        query: String,
        linkedTo: Map<Long, String>,
        matchedFiles: Map<Long, MemoryFile>,
        rawCap: Int,
        ocrCap: Int
    ): String = buildString { records.forEach { appendRecord(it, today, query, linkedTo[it.raw.id], matchedFiles[it.raw.id], rawCap, ocrCap) } }

    private fun StringBuilder.appendRecord(
        rec: MemoryRecord,
        today: LocalDate,
        query: String,
        linkedTo: String?,
        matched: MemoryFile?,
        rawCap: Int,
        ocrCap: Int
    ) {
        append("[${rec.raw.code}] (${rec.raw.capturedDate} ${rec.raw.capturedTime}")
        PlaceLabels.display(rec)?.let { append(" · $it") }
        appendLine(" · ${rec.space.name}):")
        linkedTo?.let { appendLine("$LINKED_LABEL [$it]") }
        val rawExcerpt = PassageExtractor.extract(
            text = rec.raw.text,
            query = query,
            maxChars = rawCap,
            flattenNewlines = false
        )
        appendLine("Raw: $rawExcerpt")
        datesFor(rec, today).take(MAX_DATES_PER_RECORD).takeIf { it.isNotEmpty() }?.let { dates ->
            appendLine("$DATES_LABEL ${dates.joinToString(", ") { describeDate(it) }}")
        }
        rec.raw.mediaName?.let { appendLine("File: $it") }
        val ocr = rec.derived.ocrText?.takeIf { it.isNotBlank() }
        ocr?.let {
            val ocrExcerpt = PassageExtractor.extract(
                text = it,
                query = query,
                maxChars = ocrCap,
                flattenNewlines = true
            )
            appendLine("OCR: $ocrExcerpt")
        }
        // Only receipts carry real facts (store, total, date, serials parsed from the OCR).
        rec.derived.structuredFacts
            ?.takeIf { rec.mediaType == MediaType.RECEIPT && it.isNotBlank() }
            ?.let { appendLine("Receipt facts: $it") }
        if (rec.derived.status == EnrichmentStatus.LLM_INDEXED && !summaryIsRedundant(rec, rawExcerpt, ocr)) {
            rec.derived.summary?.takeIf { it.isNotBlank() }?.let { appendLine("AI summary: $it") }
        }
        // The summary covers all files in a few words; what the question is about may be in one photo only.
        matched?.takeIf { it.isImage }?.reading?.caption?.takeIf { it.isNotBlank() }?.let { caption ->
            appendLine("AI description of ${photoName(rec, matched)}: ${caption.trim().take(MAX_CAPTION_CHARS)}")
        }
    }

    /** `photo 3 of 5`, counted as the memory page does: photos only. */
    private fun photoName(rec: MemoryRecord, photo: MemoryFile): String {
        val photos = rec.files.filter { it.isImage }
        return "photo ${photos.indexOfFirst { it.id == photo.id } + 1} of ${photos.size}"
    }

    private const val MAX_CAPTION_CHARS = 400

    /** Raw text at least this long, shown whole, already says more than its summary. */
    private const val SELF_EXPLANATORY_RAW_CHARS = 160

    /**
     * A plain note shown in full needs no summary: the summary only repeats its headline, and a small model then
     * answers from that headline and skips the rest of the note. Photos, files and short notes keep it.
     */
    private fun summaryIsRedundant(rec: MemoryRecord, rawExcerpt: String, ocr: String?): Boolean =
        ocr == null && rec.raw.mediaName == null &&
            rawExcerpt.length >= SELF_EXPLANATORY_RAW_CHARS && rawExcerpt == rec.raw.text.trim()
}
