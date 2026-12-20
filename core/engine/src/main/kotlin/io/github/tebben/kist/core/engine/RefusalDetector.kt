package io.github.tebben.kist.core.engine

/**
 * Conservative detector for explicit Dutch and English "I don't know / not found in archive" replies.
 * Deliberately excludes bare negation words (`no`, `not`, `niet`, `geen`) so factual answers containing
 * negations (e.g. "Het concert is niet in Utrecht maar in Den Bosch") still keep citation guarantees.
 */
object RefusalDetector {

    private val whitespaceRegex = Regex("""\s+""")

    private val REFUSAL_PATTERN = Regex(
        """(?i)\b(?:""" +
            // English explicit refusals
            """i\s+don't\s+know|don't\s+know|do\s+not\s+know|""" +
            """couldn't\s+find|could\s+not\s+find|cannot\s+find|can't\s+find|unable\s+to\s+find|""" +
            """not\s+found|not\s+mentioned|""" +
            """no\s+matching|no\s+information|no\s+records?|no\s+memor(?:y|ies)|no\s+mention|no\s+data|""" +
            """not\s+in\s+(?:your|the)\s+(?:archive|memories|provided)|""" +
            """(?:don't|do\s+not)\s+have\s+(?:any\s+)?information|""" +
            // Dutch explicit refusals
            """weet\s+ik\s+niet|ik\s+weet\s+(?:het\s+)?niet|""" +
            """niet\s+gevonden|niets\s+gevonden|niks\s+gevonden|""" +
            """(?:kan|kon)\s+(?:ik\s+)?(?:het\s+|dit\s+|dat\s+)?niet\s+vinden|""" +
            """kan\s+geen|kon\s+geen|""" +
            """staat\s+niet|staan\s+niet|komt\s+niet\s+voor|""" +
            """wordt\s+niet\s+genoemd|niet\s+genoemd|niet\s+vermeld|""" +
            """geen\s+herinnering(?:en)?|geen\s+informatie|geen\s+gegevens|geen\s+vermelding|""" +
            """geen\s+notitie(?:s)?|geen\s+resultaten|geen\s+overeenkomende|""" +
            """niet\s+in\s+(?:je|het)\s+archief|niet\s+in\s+(?:je|de)\s+herinneringen|""" +
            """onbekend""" +
            """)\b"""
    )

    fun isRefusal(answer: String): Boolean {
        val normalized = answer
            .replace('’', '\'')
            .replace('‘', '\'')
            .let { whitespaceRegex.replace(it, " ") }
            .trim()
        if (normalized.isEmpty()) return false
        return REFUSAL_PATTERN.containsMatchIn(normalized)
    }
}
