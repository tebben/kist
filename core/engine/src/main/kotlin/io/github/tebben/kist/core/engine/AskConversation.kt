package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MemoryRecord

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

    private val WORD = Regex("""[\p{L}\p{N}]+""")

    /** Turns a follow-up is read against; an older one has rarely anything to do with it. */
    private const val MAX_FOLDED_TURNS = 3

    /** A question of at most this many words rarely says everything by itself ("Which model?"). */
    private const val SHORT_WORDS = 4

    private val questionWords = setOf(
        "who", "whose", "what", "where", "when", "which", "how", "why", "wie", "wiens", "wat", "waar", "wanneer", "welke", "welk", "hoe",
        "hoeveel", "waarom"
    )
    private val possessives = setOf("my", "our", "mijn", "onze", "ons")

    /** Words that always point back, or do so unless something nearer explains them. */
    private val pronouns = setOf(
        "it", "its", "they", "them", "their", "he", "him", "his", "she", "her", "same",
        "hij", "hem", "zij", "ze", "haar", "hun", "zelfde", "ervan", "erover", "daarvan", "daar"
    )
    private val people = setOf("they", "them", "their", "he", "him", "his", "she", "her", "hij", "hem", "zij", "ze", "haar", "hun")
    private val demonstratives = setOf("that", "this", "those", "these", "dat", "dit", "die", "deze")
    private val clauseSubjects = setOf("i", "you", "we", "he", "she", "they", "ik", "je", "jij", "wij", "hij", "ze", "zij", "jullie")
    private val articles = setOf("the", "a", "an", "de", "het", "een")
    private val timeWords = setOf(
        "week", "weekend", "month", "year", "morning", "afternoon", "evening", "summer", "winter", "spring", "autumn", "time",
        "maand", "jaar", "ochtend", "middag", "avond", "zomer", "herfst", "lente", "keer"
    ) + PeriodParser.monthNames.keys + EventResolver.weekdayNames
    private val conjunctions = setOf("and", "but", "or", "en", "maar", "of")
    private val beVerbs = setOf("is", "are", "was", "were")

    /** Dutch "het" is an article unless one of these follows; "het" as the last word is always "it". */
    private val afterHetPronoun = setOf(
        "is", "was", "kost", "kostte", "heeft", "had", "begint", "begon", "duurt", "duurde", "ging", "gaat", "werd", "wordt", "nog", "ook",
        "weer", "daar", "precies", "eigenlijk", "in", "op", "met", "voor", "om"
    )
    private val haveForms = setOf("heb", "hebben", "heeft", "had", "hadden")
    private val oneSelectors = setOf("which", "that", "this", "last", "first", "other")

    /** True when [question] probably continues the previous turn rather than starting a new topic. */
    fun isFollowUp(question: String, history: List<ConversationTurn>): Boolean {
        if (history.isEmpty()) return false
        val q = question.trim()
        if (LEADING_CONNECTOR.containsMatchIn(q)) return true
        val original = WORD.findAll(q).map { it.value }.toList()
        val words = original.map { it.lowercase() }
        if (words.indices.any { pointsBack(it, words, original) }) return true
        return words.size <= SHORT_WORDS && !standsAlone(q, words, original)
    }

    /** "Wie heeft mijn ladder?" is short but asks everything: a question word plus what, whose or when. */
    private fun standsAlone(question: String, words: List<String>, original: List<String>): Boolean =
        words.any { it in questionWords } &&
            (words.any { it in possessives } || original.indices.any { isName(it, original) } || PeriodParser.names(question))

    /** A capitalised word that is not the first one or the English "I". */
    private fun isName(index: Int, original: List<String>): Boolean =
        index > 0 && original[index].length > 1 && original[index].first().isUpperCase()

    /**
     * Whether the word at [i] refers to an earlier turn. Many of these words also have a job inside a question that
     * is complete by itself: "het nieuwe nummer" (article), "the note that I wrote" (relative clause), "this week",
     * or "the dishwasher and how much was it" (explained earlier in the same question).
     */
    private fun pointsBack(i: Int, words: List<String>, original: List<String>): Boolean {
        val word = words[i]
        val next = words.getOrNull(i + 1)
        val previous = words.getOrNull(i - 1)
        val explainedHere = words.subList(0, i).indexOfLast { it in conjunctions } >= SHORT_WORDS ||
            (word in people && (1 until i).any { isName(it, original) })
        if (explainedHere) return false
        return when (word) {
            in pronouns -> true
            in demonstratives -> next !in clauseSubjects && next !in timeWords && words.getOrNull(i - 2) !in articles
            "het" -> next == null || next in afterHetPronoun || isParticipleAt(i + 1, words)
            "there" -> next == null || (previous !in beVerbs && next !in beVerbs)
            "then", "toen" -> next !in clauseSubjects
            "one" -> previous in oneSelectors
            else -> false
        }
    }

    /** "Wanneer hebben we het gekocht?": a closing participle after a form of "hebben" makes "het" the object. */
    private fun isParticipleAt(i: Int, words: List<String>): Boolean =
        i == words.lastIndex && words[i].startsWith("ge") && words.subList(0, i).any { it in haveForms }

    /**
     * [question] with what it leaves out: a follow-up gets the words of the question it continues, which may be a
     * follow-up itself. What the follow-up replaces is not repeated: after "How much did I spend at Albert Heijn in
     * November?", "And in December?" drops November and "And at Lidl?" asks the same about Lidl.
     */
    fun fullQuestion(question: String, history: List<ConversationTurn>): String {
        val q = question.trim()
        val turns = history.takeLast(MAX_FOLDED_TURNS)
        if (!isFollowUp(q, turns)) return q
        return "$q ${replacedIn(q, fullQuestion(turns.last().question, turns.dropLast(1)))}".trim()
    }

    /** Search query for [question]: a follow-up borrows the previous question's words. */
    fun retrievalQuery(question: String, history: List<ConversationTurn>): String = fullQuestion(question, history)

    /**
     * The question the date, agenda and spending helpers read. A follow-up that only swaps a detail ("En in
     * december?") asks the previous question again, so they get the full one. A follow-up that asks something of its
     * own ("En waar is dat?") must not repeat the previous question's agenda or total.
     */
    fun routingQuestion(question: String, history: List<ConversationTurn>): String {
        val q = question.trim()
        if (!isFollowUp(q, history)) return q
        val core = withoutConnector(q)
        if (!isElliptical(core)) return q
        return fullQuestion(q, history).replaceFirst(q, core).trim()
    }

    /** Memories to put first for a follow-up: the ones the previous answer cited, unless it asks about others. */
    fun carriedMemoryIds(question: String, history: List<ConversationTurn>): List<Long> {
        if (!isFollowUp(question, history)) return emptyList()
        val previous = fullQuestion(history.last().question, history.dropLast(1))
        return if (replacedIn(question.trim(), previous) == previous) history.last().citedMemoryIds else emptyList()
    }

    /** [previous] without the period and the store or person that the follow-up [q] puts in their place. */
    private fun replacedIn(q: String, previous: String): String {
        var out = previous
        if (PeriodParser.names(q) && PeriodParser.names(out)) out = PeriodParser.strip(out)
        val name = SpendingAnalyzer.storeNameIn(q)?.let(q::substring) ?: bareName(q)
        if (name != null) SpendingAnalyzer.storeNameIn(out)?.let { out = out.replaceRange(it, name) }
        return out
    }

    /** `Jumbo` for "En de Jumbo?": a follow-up that is nothing but a name. */
    private fun bareName(q: String): String? {
        val core = withoutConnector(q)
        // "Time?" starts with a capital because it is a sentence, "And Jumbo?" because it is a name.
        if (core == q) return null
        val words = WORD.findAll(core).map { it.value }.toList().dropWhile { it.lowercase() in articles }
        return words.takeIf { it.isNotEmpty() && it.size <= SHORT_WORDS && it.first().first().isUpperCase() }
            ?.takeIf { it.none { w -> w.lowercase() in questionWords } && !PeriodParser.names(q) }
            ?.joinToString(" ")
    }

    private fun withoutConnector(q: String): String {
        var out = q
        while (true) {
            val next = LEADING_CONNECTOR.replaceFirst(out, "").trimStart(' ', ',')
            if (next == out) return out
            out = next
        }
    }

    /** No question of its own; "how much" only repeats what a spending question already asked. */
    private fun isElliptical(core: String): Boolean {
        val words = WORD.findAll(core.lowercase()).map { it.value }.toList()
        return words.withIndex().none { (i, word) ->
            word in questionWords && word != "hoeveel" && !(word == "how" && words.getOrNull(i + 1) == "much")
        }
    }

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
        appendLine()
        append("Sources: ")
        if (sources.isEmpty()) {
            append(NO_SOURCES)
        } else {
            append(sources.distinctBy { it.first }.joinToString("; ") { (code, title) -> "$code ${title.trim().take(60)}" })
        }
    }

    private const val NO_SOURCES = "none"
    private val SAVED_ANSWER = Regex("""^Q: .+\nA: [\s\S]*\nSources: (?:MEM·\d+|$NO_SOURCES\s*$)""")
    private val SOURCE_CODE = Regex("""MEM·(\d+)""")

    /**
     * An Ask answer saved as a memory ([answerMemoryText]) and not edited since. The model wrote it, so it is no
     * evidence for another answer: a mistake in it would come back as a fact. Once the user edits it, it is theirs.
     */
    fun isSavedAnswer(record: MemoryRecord): Boolean =
        record.raw.editedText == null && SAVED_ANSWER.containsMatchIn(record.raw.text)

    /** Ids of the memories a saved answer was built on. */
    fun sourceIds(record: MemoryRecord): List<Long> =
        SOURCE_CODE.findAll(record.raw.text.substringAfterLast("\nSources: ", "")).mapNotNull { it.groupValues[1].toLongOrNull() }.toList()

    /**
     * [records] without saved answers, whose sources search finds by themselves. A saved answer stays when all its
     * sources were deleted, because it is then the only thing left that holds the fact.
     */
    suspend fun withoutSavedAnswers(records: List<MemoryRecord>, searchSource: MemorySearchSource): List<MemoryRecord> {
        val saved = records.filter(::isSavedAnswer)
        if (saved.isEmpty()) return records
        val sources = saved.associate { it.raw.id to sourceIds(it) }
        val existing = searchSource.getRecordsByIds(sources.values.flatten().distinct()).map { it.raw.id }.toSet()
        val dropped = saved.filter { rec -> sources.getValue(rec.raw.id).let { ids -> ids.isEmpty() || ids.any { it in existing } } }
            .map { it.raw.id }.toSet()
        return records.filter { it.raw.id !in dropped }
    }
}
