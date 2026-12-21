package io.github.tebben.kist.ui.ask


/** Plain-text view of an answer for the chip-row layout. */
object CitationText {
    private val STAMP = Regex("""\s*\[MEM·\d+]""")
    private val SPACE_BEFORE_PUNCT = Regex("""\s+([.,;:!?])""")

    /** Drops inline `[MEM·XXX]` stamps (the chips under the answer carry them) and tidies the punctuation. */
    fun withoutStamps(answer: String): String =
        SPACE_BEFORE_PUNCT.replace(STAMP.replace(answer, ""), "$1").trim()
}
