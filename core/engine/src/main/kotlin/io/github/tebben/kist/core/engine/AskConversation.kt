package io.github.tebben.kist.core.engine

/** One finished question/answer pair of the active Ask conversation, as passed back into the pipeline. */
data class ConversationTurn(
    val question: String,
    val answer: String,
    /** Memories the answer cited; a follow-up starts from these. */
    val citedMemoryIds: List<Long> = emptyList()
)

/**
 * Multi-turn helpers for Ask: decides whether a question leans on the previous turn ("and what time?",
 * "en waar was dat?") and builds the search query and prompt history for it. Pure heuristics, so a
 * follow-up costs no extra model call: retrieval gets the previous question's words and its cited
 * memories, and Gemma sees the recent turns to resolve the reference while answering.
 */
object AskConversation {

    /** Turns passed into the answer prompt. */
    const val MAX_PROMPT_TURNS = 3

    /** Per-turn answer budget in the prompt; keeps three turns well under 2k characters. */
    const val MAX_ANSWER_CHARS = 360
    const val MAX_QUESTION_CHARS = 160

    private val LEADING_CONNECTOR = Regex(
        """^(and|but|also|so|then|what about|how about|and what|en|maar|ook|dus|en wat|wat dan|hoe zit het met)\b""",
        RegexOption.IGNORE_CASE
    )

    /** Pronouns and place words that point back at something said before. */
    private val BACK_REFERENCE = Regex(
        """\b(it|its|that|this|those|these|there|then|they|them|their|he|him|his|she|her|one|same|""" +
            """het|dat|dit|die|deze|daar|toen|hij|hem|zij|ze|haar|hun|zelfde|ervan|erover|daarvan)\b""",
        RegexOption.IGNORE_CASE
    )
    private val WORD = Regex("""[\p{L}\p{N}]+""")

    /** True when [question] probably continues the previous turn rather than starting a new topic. */
    fun isFollowUp(question: String, history: List<ConversationTurn>): Boolean {
        if (history.isEmpty()) return false
        val q = question.trim()
        if (LEADING_CONNECTOR.containsMatchIn(q)) return true
        val words = WORD.findAll(q).count()
        return words <= 4 || BACK_REFERENCE.containsMatchIn(q)
    }

    /** Search query for [question]: a follow-up borrows the previous question's words. */
    fun retrievalQuery(question: String, history: List<ConversationTurn>): String =
        if (isFollowUp(question, history)) "${question.trim()} ${history.last().question.trim()}" else question.trim()

    /** Memories to put first for a follow-up: the ones the previous answer cited. */
    fun carriedMemoryIds(question: String, history: List<ConversationTurn>): List<Long> =
        if (isFollowUp(question, history)) history.last().citedMemoryIds else emptyList()

    /** Last [MAX_PROMPT_TURNS] turns, each trimmed to its budget, oldest first. */
    fun promptTurns(history: List<ConversationTurn>): List<ConversationTurn> =
        history.takeLast(MAX_PROMPT_TURNS).map { turn ->
            turn.copy(
                question = turn.question.trim().take(MAX_QUESTION_CHARS),
                answer = clip(turn.answer.trim().replace('\n', ' '), MAX_ANSWER_CHARS)
            )
        }

    private fun clip(text: String, max: Int): String =
        if (text.length <= max) text else text.take(max - 1).trimEnd() + "…"

    private val STAMP = Regex("""\s*\[MEM·\d+]""")

    /**
     * Text of the memory made when the person saves an answer: the question, the answer without its inline
     * `[MEM·XXX]` stamps, and a sources line, so the saved memory reads on its own and still points back.
     */
    fun answerMemoryText(question: String, answer: String, sources: List<Pair<String, String>>): String = buildString {
        appendLine("Q: ${question.trim()}")
        append("A: ${STAMP.replace(answer, "").trim()}")
        if (sources.isNotEmpty()) {
            appendLine()
            append("Sources: ")
            append(sources.distinctBy { it.first }.joinToString("; ") { (code, title) -> "$code ${title.trim().take(60)}" })
        }
    }
}
