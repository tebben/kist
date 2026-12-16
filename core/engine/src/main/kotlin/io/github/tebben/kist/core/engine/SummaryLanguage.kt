package io.github.tebben.kist.core.engine

/**
 * Which language the AI pass writes captions, summaries and tags in (Local Engine → Enrichment Queue).
 * Only derived text follows it: the note, OCR and document text are always stored and indexed verbatim.
 */
enum class SummaryLanguage {
    /** Default: small on-device models (Gemma 4 E2B) write their most reliable text in English. */
    ENGLISH,

    /** Follow the memory: the user's note if it has a clear language, else OCR/document text, else English. */
    AUTO,
    DUTCH;

    companion object {
        val DEFAULT = ENGLISH

        fun fromName(name: String?): SummaryLanguage = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** A concrete language the model is told to write in. */
enum class WritingLanguage(val promptName: String) {
    ENGLISH("English"),
    DUTCH("Dutch (Nederlands)");

    /** One prompt line; "even when…" keeps Gemma from drifting into the source's language. */
    val instruction: String
        get() = "Write in $promptName, even when the memory is in another language. " +
            "Keep names, numbers, dates and codes exactly as written."
}

object SummaryLanguagePolicy {

    /**
     * Resolves [setting] for one memory. For [SummaryLanguage.AUTO] the typed note decides when its language
     * is clear; a short or mixed note falls through to [sourceText] (OCR or document text). A photo without
     * any text falls back to English.
     */
    fun resolve(setting: SummaryLanguage, note: String?, sourceText: String?): WritingLanguage = when (setting) {
        SummaryLanguage.ENGLISH -> WritingLanguage.ENGLISH
        SummaryLanguage.DUTCH -> WritingLanguage.DUTCH
        SummaryLanguage.AUTO ->
            note?.let(LanguageGuess::detect)
                ?: sourceText?.let(LanguageGuess::detect)
                ?: WritingLanguage.ENGLISH
    }
}

/**
 * Tiny Dutch-vs-English guesser for [SummaryLanguage.AUTO]. Kist only has to tell these two apart, and
 * ML Kit language ID is a closed Google SDK (banned by the FOSS invariant), so a word-list score is enough:
 * common function words plus receipt/document vocabulary, with Dutch spelling (`ij`, `aa`, `uu`) as a weak
 * signal. Returns `null` when the text is too short or too mixed to call.
 */
object LanguageGuess {

    /** Minimum score for a verdict; one clear function word plus one more hint. */
    const val MIN_SCORE = 2.0

    /** The winner must beat the other language by this factor, so mixed notes stay undecided. */
    const val MIN_RATIO = 1.5

    private const val SPELLING_WEIGHT = 0.5

    /** Look at this much text at most; a long document's first part says enough. */
    private const val MAX_CHARS = 2_000

    private val dutchWords = setOf(
        "de", "het", "een", "en", "van", "ik", "je", "jij", "wij", "we", "ze", "zij", "hij", "dat", "die", "dit",
        "deze", "niet", "geen", "op", "te", "met", "voor", "zijn", "er", "maar", "om", "aan", "ook", "als", "bij",
        "nog", "naar", "wat", "uit", "wel", "heb", "hebben", "heeft", "had", "ben", "bent", "wordt", "worden",
        "werd", "kan", "kunnen", "moet", "moeten", "zal", "zou", "mijn", "onze", "ons", "jouw", "hun", "haar",
        "hem", "over", "tot", "door", "na", "nu", "dan", "toen", "hier", "daar", "waar", "hoe", "waarom", "welke",
        "gaat", "gaan", "ging", "morgen", "gisteren", "vandaag", "week", "jaar", "maand", "dag", "uur", "samen",
        "totaal", "bedrag", "betaald", "btw", "factuur", "datum", "bon", "kassabon", "korting", "prijs", "aantal",
        "omschrijving", "bedankt", "afrekenen", "wisselgeld", "pinnen", "klant", "geachte", "betreft", "vriendelijke",
        "groet", "groeten"
    )

    private val englishWords = setOf(
        "the", "a", "an", "and", "of", "to", "it", "that", "for", "on", "with", "as", "at", "by", "this", "from",
        "are", "be", "been", "my", "our", "your", "their", "have", "has", "had", "not", "no", "or", "but", "i",
        "you", "he", "she", "they", "we", "will", "would", "can", "could", "should", "must", "there", "here",
        "what", "which", "who", "when", "where", "why", "how", "about", "into", "after", "before", "today",
        "tomorrow", "yesterday", "week", "year", "month", "day", "hour", "together", "just", "got", "get",
        "total", "amount", "paid", "vat", "invoice", "date", "receipt", "price", "subtotal", "tax", "change",
        "qty", "description", "thank", "thanks", "customer", "dear", "regarding", "regards", "sincerely"
    )

    private val dutchSpelling = Regex("ij|aa|uu")
    private val wordSplit = Regex("""[^\p{L}]+""")

    fun detect(text: String): WritingLanguage? {
        var dutch = 0.0
        var english = 0.0
        text.take(MAX_CHARS).lowercase().split(wordSplit).forEach { word ->
            if (word.isEmpty()) return@forEach
            val nl = word in dutchWords
            val en = word in englishWords
            when {
                nl && en -> Unit // "week", "had", "we": says nothing
                nl -> dutch += 1.0
                en -> english += 1.0
                word.length >= 4 && dutchSpelling.containsMatchIn(word) -> dutch += SPELLING_WEIGHT
            }
        }
        return when {
            dutch >= MIN_SCORE && dutch >= english * MIN_RATIO -> WritingLanguage.DUTCH
            english >= MIN_SCORE && english >= dutch * MIN_RATIO -> WritingLanguage.ENGLISH
            else -> null
        }
    }
}
