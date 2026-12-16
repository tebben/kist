package io.github.tebben.kist.core.model

/**
 * Turns text handed over by another app (Share Sheet extras or a text selection) into the body of a quick-save
 * note. Pure so the rules stay testable without Android.
 */
object SharedText {

    /** Longest selection kept from the text-selection toolbar; anything past it is cut on a whitespace boundary. */
    const val MAX_SELECTION_CHARS = 20_000

    /**
     * Share Sheet text: browsers send the page title as subject and the URL as text, so keep both, but only
     * once when the body already contains the subject.
     */
    fun fromShare(subject: String?, body: String?): String {
        val cleanSubject = subject?.trim().orEmpty()
        val cleanBody = body?.trim().orEmpty()
        return when {
            cleanSubject.isEmpty() -> cleanBody
            cleanBody.isEmpty() -> cleanSubject
            cleanBody.contains(cleanSubject) -> cleanBody
            else -> "$cleanSubject\n$cleanBody"
        }
    }

    /**
     * Text highlighted anywhere on Android (`ACTION_PROCESS_TEXT`): trimmed, with Windows / old Mac line breaks
     * normalised, and capped at [MAX_SELECTION_CHARS] so a select-all on a huge page stays a sane note.
     */
    fun fromSelection(selection: CharSequence?): String {
        val text = selection?.toString()
            ?.replace("\r\n", "\n")
            ?.replace('\r', '\n')
            ?.trim()
            .orEmpty()
        if (text.length <= MAX_SELECTION_CHARS) return text
        val cut = text.substring(0, MAX_SELECTION_CHARS)
        val boundary = cut.indexOfLast { it.isWhitespace() }
        return (if (boundary > MAX_SELECTION_CHARS / 2) cut.substring(0, boundary) else cut).trimEnd() + "…"
    }
}
