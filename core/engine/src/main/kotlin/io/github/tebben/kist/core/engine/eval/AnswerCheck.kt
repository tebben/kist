package io.github.tebben.kist.core.engine.eval

import java.text.Normalizer
import java.time.LocalDate

/**
 * One check on an Ask answer. Text is compared case- and accent-folded ([fold]), so "Volker" matches "Völker" and
 * "MANTEIGARIA" matches "Manteigaria". Checks are deliberately loose about wording and strict about facts: an
 * answer passes when it names the right thing in any phrasing, in Dutch or English.
 */
sealed interface AnswerCheck {
    /** Short label for the report, e.g. `has "649"`. */
    val label: String

    fun passes(answer: String): Boolean

    /** At least one of [options] appears in the answer. */
    data class AnyOf(val options: List<String>) : AnswerCheck {
        override val label: String get() = options.joinToString(" | ", prefix = "has \"", postfix = "\"")
        override fun passes(answer: String): Boolean {
            val folded = fold(answer)
            return options.any { fold(it) in folded }
        }
    }

    /** None of [options] appears (a wrong store, a hallucinated date). */
    data class NoneOf(val options: List<String>) : AnswerCheck {
        override val label: String get() = options.joinToString(" | ", prefix = "not \"", postfix = "\"")
        override fun passes(answer: String): Boolean {
            val folded = fold(answer)
            return options.none { fold(it) in folded }
        }
    }

    /**
     * The answer names [date] in any usual way: `2027-02-13`, `13-02-2027`, `13 februari`, `13 feb`, `February 13th`,
     * `13th of February`. The year is not required, the day and month are.
     */
    data class MentionsDate(val date: LocalDate) : AnswerCheck {
        override val label: String get() = "date $date"
        override fun passes(answer: String): Boolean = dateRegex(date).containsMatchIn(fold(answer))
    }

    /** The answer says it could not find this, instead of inventing something. */
    data object SaysNotFound : AnswerCheck {
        override val label: String get() = "says not found"
        private val phrases = listOf(
            "geen ", "niet ", "niets", "nergens", "onbekend", "weet ik niet",
            "no ", "not ", "nothing", "don't", "do not", "doesn't", "couldn't", "could not", "cannot", "can't",
            "unable", "unknown"
        )
        override fun passes(answer: String): Boolean {
            val folded = " " + fold(answer) + " "
            return phrases.any { it in folded }
        }
    }

    companion object {
        private val combiningMarks = Regex("""\p{Mn}+""")

        /** Lowercase, accents and Ø/ß spelled plainly, all whitespace a single space. */
        fun fold(text: String): String =
            Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
                .replace(combiningMarks, "")
                .replace('ø', 'o')
                .replace("ß", "ss")
                .replace(Regex("""\s+"""), " ")

        private val nlMonths = listOf(
            "januari", "februari", "maart", "april", "mei", "juni",
            "juli", "augustus", "september", "oktober", "november", "december"
        )
        private val enMonths = listOf(
            "january", "february", "march", "april", "may", "june",
            "july", "august", "september", "october", "november", "december"
        )

        internal fun dateRegex(date: LocalDate): Regex {
            val d = date.dayOfMonth
            val m = date.monthValue
            val names = setOf(nlMonths[m - 1], enMonths[m - 1], nlMonths[m - 1].take(3), enMonths[m - 1].take(3))
                .sortedByDescending { it.length }
                .joinToString("|") { Regex.escape(it) }
            val day = "0?$d(?:st|nd|rd|th|e|ste|de)?"
            val patterns = listOf(
                """\b${date.year}-%02d-%02d\b""".format(m, d),
                """\b0?$d[-/.]0?$m(?:[-/.]\d{2,4})?\b""",
                """\b$day\s+(?:of\s+)?(?:$names)\.?\b""",
                """\b(?:$names)\.?\s+$day\b"""
            )
            return Regex(patterns.joinToString("|") { "(?:$it)" })
        }
    }
}
