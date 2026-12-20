package io.github.tebben.kist.core.engine

/** A language Gemma can be told to write in: [englishName] goes in the prompt, [nativeName] on the key. */
data class LanguageOption(val code: String, val englishName: String, val nativeName: String)

/**
 * Languages offered in the picker. Gemma 4 is trained on 140+ languages; this list keeps the ones it writes
 * well and that are common in Europe, plus the largest world languages. Add a line to offer another one.
 */
object SummaryLanguages {
    val ENGLISH = LanguageOption("en", "English", "English")

    val ALL: List<LanguageOption> = listOf(
        ENGLISH,
        LanguageOption("nl", "Dutch", "Nederlands"),
        LanguageOption("de", "German", "Deutsch"),
        LanguageOption("fr", "French", "Français"),
        LanguageOption("es", "Spanish", "Español"),
        LanguageOption("it", "Italian", "Italiano"),
        LanguageOption("pt", "Portuguese", "Português"),
        LanguageOption("da", "Danish", "Dansk"),
        LanguageOption("sv", "Swedish", "Svenska"),
        LanguageOption("nb", "Norwegian", "Norsk"),
        LanguageOption("fi", "Finnish", "Suomi"),
        LanguageOption("pl", "Polish", "Polski"),
        LanguageOption("cs", "Czech", "Čeština"),
        LanguageOption("tr", "Turkish", "Türkçe"),
        LanguageOption("el", "Greek", "Ελληνικά"),
        LanguageOption("uk", "Ukrainian", "Українська"),
        LanguageOption("ru", "Russian", "Русский"),
        LanguageOption("ar", "Arabic", "العربية"),
        LanguageOption("hi", "Hindi", "हिन्दी"),
        LanguageOption("id", "Indonesian", "Bahasa Indonesia"),
        LanguageOption("zh", "Chinese", "中文"),
        LanguageOption("ja", "Japanese", "日本語"),
        LanguageOption("ko", "Korean", "한국어")
    )

    fun byCode(code: String?): LanguageOption? = ALL.firstOrNull { it.code == code }
}

/**
 * Which language the AI pass writes captions, summaries and tags in (Local Engine → Enrichment Queue).
 * Only derived text follows it: the note, OCR and document text are always stored and indexed verbatim.
 */
sealed interface SummaryLanguage {

    /** Value kept in preferences: `auto` or a language code. */
    val storedValue: String

    /** Follow the memory: the note's language, else the text in the image or document, else English. */
    data object Auto : SummaryLanguage {
        override val storedValue: String = AUTO_VALUE
    }

    data class Fixed(val option: LanguageOption) : SummaryLanguage {
        override val storedValue: String get() = option.code
    }

    companion object {
        const val AUTO_VALUE = "auto"

        /** Small on-device models (Gemma 4 E2B) write their most reliable text in English. */
        val DEFAULT: SummaryLanguage = Fixed(SummaryLanguages.ENGLISH)

        fun fromStored(value: String?): SummaryLanguage = when (value) {
            AUTO_VALUE -> Auto
            else -> SummaryLanguages.byCode(value)?.let(::Fixed) ?: DEFAULT
        }
    }
}

/** Turns the setting into one concrete language for a memory. */
object SummaryLanguagePolicy {

    /**
     * A fixed language is used as is. **Auto** asks [LanguageDetector]: the note decides when it has a clear
     * language (mixed Dutch/English goes to whichever grammar dominates), else the OCR or document text, else
     * English. Kist picks the language itself because Gemma E2B does not follow "the note's language" reliably.
     */
    fun resolve(language: SummaryLanguage, note: String?, sourceText: String?): LanguageOption = when (language) {
        is SummaryLanguage.Fixed -> language.option
        SummaryLanguage.Auto ->
            listOfNotNull(note, sourceText).firstNotNullOfOrNull { text ->
                SummaryLanguages.byCode(LanguageDetector.detect(text))
            } ?: SummaryLanguages.ENGLISH
    }
}

/** Prompt lines that name the resolved language; repeated at the top and bottom so a small model keeps it. */
object SummaryLanguagePrompts {

    private const val KEEP_VERBATIM = "Keep names, numbers, dates and codes exactly as written."

    /** First line of the SUMMARY / TAGS / SPACE prompt. */
    fun summaryHeader(language: LanguageOption): String =
        "Write the SUMMARY and TAGS in ${language.englishName}."

    /** Last line of the SUMMARY / TAGS / SPACE prompt. */
    fun summaryInstruction(language: LanguageOption): String =
        "Language: write SUMMARY and TAGS in ${language.englishName}, even when the memory is in another " +
            "language. Keep the labels SUMMARY, TAGS and SPACE in English. Copy names exactly as written."

    /** First line of the single-pass CAPTION / TAGS / SPACE image prompt. */
    fun imageHeader(language: LanguageOption): String =
        "Write the CAPTION and TAGS in ${language.englishName}."

    /** Last line of the single-pass image prompt. */
    fun imageInstruction(language: LanguageOption): String =
        "Language: write CAPTION and TAGS in ${language.englishName}, even when the image is in another " +
            "language. Keep the labels CAPTION, TAGS and SPACE in English. $KEEP_VERBATIM"

    /** Appended for the single retry when the first CAPTION came back in another language. */
    fun imageRetryInstruction(language: LanguageOption): String =
        "IMPORTANT: your CAPTION was not in ${language.englishName}. Write the CAPTION and TAGS in " +
            "${language.englishName}."

    /** Appended for the single retry when the first SUMMARY came back in another language. */
    fun retryInstruction(language: LanguageOption): String =
        "IMPORTANT: your SUMMARY was not in ${language.englishName}. Write the SUMMARY and TAGS in " +
            "${language.englishName}."
}
