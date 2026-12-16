package io.github.tebben.kist.core.engine

/**
 * Detects questions about time ("when did I…", "what date…", "how long ago…"), in English and Dutch.
 * Ask shows a memory's capture date only for these, so ordinary answers are not cluttered with dates.
 */
object TimeQuestion {
    private val PATTERN = Regex(
        """\b(when|what (day|date|time|year|month)|which (day|date|year|month)|how long|ago|since|last time|""" +
            """date|dated|wanneer|welke (dag|datum)|hoe lang|geleden|sinds|datum)\b""",
        RegexOption.IGNORE_CASE
    )
    private val ISO_DATE = Regex("""\b\d{4}-\d{2}-\d{2}\b""")

    fun isAboutTime(question: String): Boolean = PATTERN.containsMatchIn(question)

    /** True when [text] already names a `YYYY-MM-DD` date of its own. */
    fun hasOwnDate(text: String): Boolean = ISO_DATE.containsMatchIn(text)

    /** Whether to add the capture date to an extractive answer built from [snippet]. */
    fun shouldAddCaptureDate(question: String, snippet: String): Boolean =
        isAboutTime(question) && !hasOwnDate(snippet)
}
