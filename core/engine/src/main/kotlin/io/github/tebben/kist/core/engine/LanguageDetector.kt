package io.github.tebben.kist.core.engine

/**
 * Small on-device language guesser for the **Auto** summary language. Gemma 4 E2B does not reliably follow
 * "write in the language of the note" inside an English prompt, so Kist decides the language itself and names
 * it in the prompt, the same way a fixed language is named.
 *
 * Pure Kotlin and dependency-free (ML Kit language ID is closed source, so it is ruled out):
 * - non-Latin scripts decide by script (Greek, Cyrillic with Ukrainian letters, Arabic, Devanagari, Hangul,
 *   Kana, Han);
 * - Latin-script languages are scored by short, common function words, which every sentence has.
 *
 * Mixed text is the normal case for Kist (Dutch notes with English words in them). Function words follow the
 * sentence's grammar, not its borrowed nouns, so "meeting met de client over de planning" still scores Dutch.
 * The winner needs [MIN_HITS] hits and a strict lead over the runner-up; a tie is no verdict.
 */
object LanguageDetector {

    /** Minimum function-word hits for a verdict on Latin-script text. */
    const val MIN_HITS = 2

    /** Share of letters in one non-Latin script that decides the language on its own. */
    private const val SCRIPT_SHARE = 0.3

    /** Look at this much text at most; the first part of a long document says enough. */
    private const val MAX_CHARS = 3_000

    /** Function words per language code. Words shared by several languages count for each of them. */
    private val functionWords: Map<String, Set<String>> = mapOf(
        "en" to words(
            "the a an and of to is are was were it that this for on with as at by from be been have has had not or " +
                "but i you he she they we my your our their will would can could there what which who when where how " +
                "about into after before just do does did"
        ),
        "nl" to words(
            "de het een en van ik je jij hij zij ze wij we dat die dit deze niet geen op te met voor zijn er maar " +
                "om aan ook als bij nog naar wat uit wel heb hebben heeft ben bent is was waren wordt worden werd kan " +
                "kunnen moet moeten zal zou mijn onze ons jouw hun haar hem over tot door nu dan toen hier daar waar " +
                "hoe waarom welke gaat gaan ging morgen gisteren vandaag even nog"
        ),
        "de" to words(
            "der die das und ist nicht ein eine einen einem einer ich du er sie es wir ihr mit für auf zu von den dem " +
                "des im ist sind war waren hat haben habe auch noch aber wenn dass wie was wo bei nach aus über mein " +
                "meine heute morgen gestern"
        ),
        "fr" to words(
            "le la les un une des et est sont était je tu il elle nous vous ils elles ne pas que qui pour dans sur " +
                "avec ce cette ces mon ma mes au aux du de en par mais ou plus être avoir chez aujourd hui demain hier"
        ),
        "es" to words(
            "el la los las un una unos unas y es son era fue yo tú él ella nosotros que qué no por para con en del " +
                "al lo se su sus mi mis pero como más muy está están hoy mañana ayer también"
        ),
        "it" to words(
            "il lo la gli le un una uno e è sono era io tu lui lei noi voi che non per con di del della dei delle in " +
                "nel nella su sul ma come più molto anche oggi domani ieri questo questa"
        ),
        "pt" to words(
            "o a os as um uma e é são era eu tu ele ela nós vocês que não por para com de do da dos das em no na " +
                "nos nas mas como mais muito também hoje amanhã ontem isso este esta você"
        ),
        "da" to words(
            "og i jeg du han hun det den de vi er var har havde ikke at til på med for af som en et men om fra kan " +
                "skal vil også mig dig min mit mine hvad hvor hvordan i dag i morgen jeg ikke"
        ),
        "sv" to words(
            "och i jag du han hon det den de vi är var har hade inte att till på med för av som en ett men om från " +
                "kan ska vill också mig dig min mitt mina vad var hur idag imorgon igår"
        ),
        "nb" to words(
            "og i jeg du han hun det den de vi er var har hadde ikke å til på med for av som en et men om fra kan " +
                "skal vil også meg deg min mitt mine hva hvor hvordan idag i morgen ikke"
        ),
        "fi" to words(
            "ja on ei se että hän minä sinä me te he oli olen olet ovat mutta tai kun jos kanssa myös tämä tuo mikä " +
                "missä miten nyt tänään huomenna eilen"
        ),
        "pl" to words(
            "i w na z się nie jest to że do jak ale co ja ty on ona my wy oni są był była było dla od po przez tak " +
                "też już jeszcze tylko dziś jutro wczoraj"
        ),
        "cs" to words(
            "a v na se je to že do jak ale co já ty on ona my vy oni jsou byl byla bylo pro od po přes tak také už " +
                "ještě jen dnes zítra včera není"
        ),
        "tr" to words(
            "ve bir bu da de ile için ben sen o biz siz onlar değil var yok ama çok daha gibi ne nasıl neden bugün " +
                "yarın dün şu mi mı"
        ),
        "id" to words(
            "dan yang di ke dari ini itu dengan untuk tidak ada saya kamu dia kami kita mereka akan sudah belum juga " +
                "atau tetapi karena pada hari ini besok kemarin"
        )
    )

    private val wordSplit = Regex("""[^\p{L}]+""")

    private fun words(list: String): Set<String> = list.split(' ').filter { it.isNotBlank() }.toSet()

    /** Language code from [SummaryLanguages], or `null` when the text is too short or too mixed to call. */
    fun detect(text: String): String? {
        val sample = text.take(MAX_CHARS)
        detectByScript(sample)?.let { return it }

        val hits = HashMap<String, Int>()
        sample.lowercase().split(wordSplit).forEach { word ->
            if (word.isEmpty()) return@forEach
            functionWords.forEach { (code, set) -> if (word in set) hits[code] = (hits[code] ?: 0) + 1 }
        }
        val ranked = hits.entries.sortedByDescending { it.value }
        val best = ranked.firstOrNull() ?: return null
        val runnerUp = ranked.getOrNull(1)?.value ?: 0
        return best.key.takeIf { best.value >= MIN_HITS && best.value > runnerUp }
    }

    private fun detectByScript(text: String): String? {
        var letters = 0
        val counts = HashMap<String, Int>()
        var ukrainianMarks = 0
        var kana = 0
        text.forEach { ch ->
            if (!ch.isLetter()) return@forEach
            letters++
            val script = when (Character.UnicodeScript.of(ch.code)) {
                Character.UnicodeScript.GREEK -> "el"
                Character.UnicodeScript.CYRILLIC -> {
                    if (ch in "іїєґІЇЄҐ") ukrainianMarks++
                    "cyrillic"
                }
                Character.UnicodeScript.ARABIC -> "ar"
                Character.UnicodeScript.DEVANAGARI -> "hi"
                Character.UnicodeScript.HANGUL -> "ko"
                Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> {
                    kana++
                    "cjk"
                }
                Character.UnicodeScript.HAN -> "cjk"
                else -> null
            }
            script?.let { counts[it] = (counts[it] ?: 0) + 1 }
        }
        if (letters == 0) return null
        val (script, count) = counts.maxByOrNull { it.value } ?: return null
        if (count < letters * SCRIPT_SHARE) return null
        return when (script) {
            "cyrillic" -> if (ukrainianMarks > 0) "uk" else "ru"
            "cjk" -> if (kana > 0) "ja" else "zh"
            else -> script
        }
    }
}
