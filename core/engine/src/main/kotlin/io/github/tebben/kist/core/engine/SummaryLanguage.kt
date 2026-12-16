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

/**
 * Prompt lines for a [SummaryLanguage]. Auto is left to the model, which reads every language, instead
 * of an on-device language detector: no extra dependency (ML Kit language ID is closed source) and no
 * list of supported languages to keep up to date.
 */
object SummaryLanguagePrompts {

    private const val MAX_NOTE_HINT_CHARS = 200

    private const val KEEP_VERBATIM = "Keep names, numbers, dates and codes exactly as written."

    /** Caption (vision) prompt line. With Auto the caption call cannot see the note, so a short excerpt is quoted. */
    fun captionInstruction(language: SummaryLanguage, note: String?): String = when (language) {
        is SummaryLanguage.Fixed ->
            "Write in ${language.option.englishName}, even when the image is in another language. $KEEP_VERBATIM"
        SummaryLanguage.Auto -> note?.takeIf { it.isNotBlank() }?.let {
            "Write in the same language as this note from the user: \"${it.take(MAX_NOTE_HINT_CHARS)}\". $KEEP_VERBATIM"
        } ?: "Write in the language of the readable text in the image; if there is no text, write in English. " +
            KEEP_VERBATIM
    }

    /** Last lines of the SUMMARY / TAGS / SPACE prompt. */
    fun summaryInstruction(language: SummaryLanguage): String {
        val which = when (language) {
            is SummaryLanguage.Fixed ->
                "in ${language.option.englishName}, even when the memory is in another language"
            SummaryLanguage.Auto ->
                "in the language of the user's note; if there is no note, in the language of the OCR or document " +
                    "text; if there is neither, in English"
        }
        return "Language: write SUMMARY and TAGS $which. Keep the labels SUMMARY, TAGS and SPACE in English. " +
            "Copy names exactly as written."
    }
}
