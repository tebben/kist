package io.github.tebben.kist.core.engine

/**
 * Whether a sentence tells about something that was, happens again and again, or is still to come. A weekday or a date
 * without a year does not say which one is meant; the words around it do. Only the user's own words are judged.
 */
internal enum class EventTense {
    PAST,
    HABIT,

    /** Ahead, or nothing says otherwise: notes are mostly written about what is coming. */
    AHEAD;

    companion object {
        /** Words that point forward outrank the rest: "de afspraak was verzet naar zaterdag", "got tickets for Friday". */
        private val ahead = Regex(
            """(?i)\b(volgende|komende|aanstaande|aankomende|eerstvolgende|next|upcoming|coming|overmorgen|tomorrow|""" +
                """morgen(?:avond|middag|ochtend)|will|gaan we|ga ik|""" +
                """gepland|ingepland|afgesproken|verzet|verplaatst|verschoven|uitgesteld|geboekt|gereserveerd|uitgenodigd|""" +
                """planned|scheduled|rescheduled|moved|postponed|booked|reserved|invited)\b"""
        )

        /** Words that place the day itself behind the writer. */
        private val before = Regex(
            """(?i)\b(afgelopen|vorige|vorig|jongstleden|gisteren|gisteravond|eergisteren|geleden|toen|""" +
                """last (?:week|weekend|month|year|night|spring|summer|autumn|winter|(?:mon|tues|wednes|thurs|fri|satur|sun)day)|""" +
                """previous|yesterday|ago|this past)\b"""
        )

        /**
         * Past-tense verbs for things people do on a day. Arranging verbs (gekocht, bought, geregeld) are left out on
         * purpose: "kaartjes gekocht voor zaterdag" is about a Saturday to come. "De was" is laundry.
         */
        private val done = Regex(
            """(?i)(?<!\bde )(?<!\bhet )\b(was|waren|were|had|hadden|ging|gingen|went|did|deed|deden|kwam|kwamen|came|aten|ate|""" +
                """zag|zagen|saw|liep|liepen|reed|reden|vond|vonden|visited|watched|played|walked|enjoyed|celebrated|""" +
                """finished|geweest|gegeten|gedronken|gewandeld|gefietst|gehad|gezien|gedaan|gespeeld|geslapen|gelopen|""" +
                """gereden|gekookt|gevierd|genoten|ontmoet|bezocht|gesport|gezwommen|gelezen|uitgelezen|gekeken|geluncht|""" +
                """gedanst|gegaan|gesproken|gewonnen|verloren|afgemaakt|afgerond)\b(?!\s+(?:doen|ophangen|draaien|opvouwen))"""
        )

        private val habit = Regex(
            """(?i)\b(elke|elk|iedere|ieder|every|each|altijd|always|meestal|usually|wekelijks|weekly|maandelijks|monthly|""" +
                """dagelijks|daily|om de week|om de dag|(?:maan|dins|woens|donder|vrij|zater|zon)dags|""" +
                """(?:mon|tues|wednes|thurs|fri|satur|sun)days)\b"""
        )

        private val sentenceEnd = Regex("""(?<=[!?;])\s+|(?<=\p{L}{4}\.)\s+|(?<=\d{4}\.)\s+""")

        /** The sentence of [line] around [at], so "Was leuk gisteren. Zaterdag weer" keeps its two halves apart. */
        fun sentenceAt(line: String, at: Int): String {
            var start = 0
            for (cut in sentenceEnd.findAll(line)) {
                if (cut.range.first >= at) return line.substring(start, cut.range.first)
                start = cut.range.last + 1
            }
            return line.substring(start)
        }

        fun of(sentence: String): EventTense = when {
            habit.containsMatchIn(sentence) -> HABIT
            ahead.containsMatchIn(sentence) -> AHEAD
            before.containsMatchIn(sentence) || done.containsMatchIn(sentence) -> PAST
            else -> AHEAD
        }
    }
}
