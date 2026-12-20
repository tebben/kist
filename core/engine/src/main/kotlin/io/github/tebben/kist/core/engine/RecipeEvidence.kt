package io.github.tebben.kist.core.engine

import java.util.regex.Pattern

/**
 * Structure and keyword evidence that text is a cooking or baking recipe, used by [MediaTypeDetector] on notes,
 * OCR text, and file text. Multilingual (NL / EN / DE / FR / IT / ES).
 *
 * Supermarket receipts and shopping lists also list food with quantities, so a recipe needs more than
 * ingredient lines: a section header, an oven temperature, a servings line, or several cooking verbs. Lines that
 * end in a price never count as ingredient lines.
 *
 * @property ingredientLines lines that start with a quantity and a kitchen unit (`200 g bloem`, `2 el olie`,
 *   `1 tbsp olive oil`, `½ cup sugar`, `2 tenen knoflook`) or end in one (`bloem 200 g`), without a price.
 * @property hasIngredientsHeader `Ingrediënten`, `Ingredients`, `Zutaten`, `Ingrédients`, `Ingredienti`, ...
 * @property hasMethodHeader `Bereiding`, `Bereidingswijze`, `Method`, `Instructions`, `Directions`,
 *   `Zubereitung`, `Préparation`, `Preparazione`, ...
 * @property hasOvenTemperature `180°C`, `180 graden`, `350°F`, `Gas mark 4`, or a preheat phrase.
 * @property hasServings `4 personen`, `serves 4`, `Servings: 4`, `für 4 Personen`, `4 porties`, ...
 * @property cookingVerbs distinct imperative cooking verbs (`snijd`, `bak`, `roer`, `chop`, `stir`, `simmer`, ...).
 * @property hasRecipeWord `recept`, `recipe`, `Rezept`, `recette`, `ricetta`, `receta`.
 * @property hasRecipeLink a link whose path names a recipe page (`/recept/`, `/recipes/`, `/rezept/`, ...).
 * @property hasNutritionTable a nutrition table (`Voedingswaarde`, `Nutrition facts`, `kJ`, carbohydrates), as on
 *   food packaging, whose ingredient list and gram lines would otherwise read like a recipe.
 */
data class RecipeEvidence(
    val ingredientLines: Int,
    val hasIngredientsHeader: Boolean,
    val hasMethodHeader: Boolean,
    val hasOvenTemperature: Boolean,
    val hasServings: Boolean,
    val cookingVerbs: Int,
    val hasRecipeWord: Boolean,
    val hasRecipeLink: Boolean,
    val hasNutritionTable: Boolean = false
) {
    /**
     * Cooking cues beside the ingredient list: a method header followed by a cooking verb (a bare `Method` line
     * also heads payment details), an oven temperature, servings, two or more cooking verbs.
     */
    private val cookingCues: Int
        get() = (if (hasMethodHeader && cookingVerbs >= 1) 1 else 0) +
            (if (hasOvenTemperature) 1 else 0) +
            (if (hasServings) 1 else 0) +
            (if (cookingVerbs >= 2) 1 else 0)

    /**
     * True when the text is a recipe:
     * - a link to a recipe page (a shared recipe URL), or
     * - an ingredients header with a method header, or with two ingredient lines, or with a cooking cue, or
     * - three ingredient lines with a cooking cue or the word `recipe`, or
     * - a method header with oven, servings, or cooking verbs and the word `recipe` (a recipe without units).
     *
     * A shopping list (ingredient lines only) or a receipt (prices) stays out. Food packaging with a nutrition
     * table only counts with a method header and a cooking cue (a recipe printed on the pack).
     */
    val isRecipe: Boolean
        get() = hasRecipeLink ||
            (hasNutritionTable && hasMethodHeader && cookingCues >= 2) ||
            (!hasNutritionTable && looksLikeRecipe)

    private val looksLikeRecipe: Boolean
        get() =
            (hasIngredientsHeader && (hasMethodHeader || ingredientLines >= 2 || cookingCues >= 1)) ||
            (ingredientLines >= 3 && (cookingCues >= 1 || hasRecipeWord)) ||
            (hasRecipeWord && hasMethodHeader && cookingCues >= 2)

    companion object {
        private const val QUANTITY =
            """(?:\d+(?:[.,]\d+)?(?:\s*[-–/]\s*\d+(?:[.,]\d+)?)?\s*[½¼¾⅓⅔⅛]?|[½¼¾⅓⅔⅛])"""

        /** Kitchen units; `l` and `g` only as whole words so `4 grote` or `2 lepels` read correctly. */
        private const val UNIT =
            """(?:kg|g|gr|gram|grams|grammes?|ml|cl|dl|l|ltr|liter|liters|litre|litres|""" +
                """el|tl|eetlepels?|theelepels?|lepels?|kopjes?|snufje|snuf|scheutje|scheut|takjes?|teentjes?|tenen|teen|""" +
                """blikjes?|blik|zakjes?|bosjes?|bos|plakjes?|plakken|stuks?|handje|""" +
                """tbsp|tbs|tsp|tablespoons?|teaspoons?|cups?|oz|ounces?|lbs?|pounds?|pinch|dash|cloves?|cans?|""" +
                """sprigs?|slices?|bunch|handful|pieces?|stick|sticks|""" +
                """EL|TL|Prise|Stück|Zehen?|Bund|Dose|Päckchen|Becher|""" +
                """c\.\s*à\s*s\.?|c\.\s*à\s*c\.?|cuillères?|gousses?|pincée|""" +
                """cucchiai(?:o|ni|no)?|spicchi(?:o)?|pizzico|cucharadas?|cucharaditas?|dientes?)"""

        private val bullet = """^\s*(?:[-•*–·▢□☐✓]\s*)?"""
        private val leadingQuantityLine = Regex(
            """(?i)$bullet$QUANTITY\s*$UNIT\.?(?:\s+|$)\p{L}*"""
        )
        private val trailingQuantityLine = Regex(
            """(?i)^\s*(?:[-•*–·▢□☐✓]\s*)?\p{L}[\p{L}\s'’-]{1,40}[\:\s]\s*$QUANTITY\s*$UNIT\.?\s*$"""
        )

        /** Receipt lines end in a money amount; those never count as ingredients. */
        private val priceTail = Regex("""(?i)(?:[€$£]\s*\d|\d+[.,]\d{2}\s*(?:[€$£]|EUR|[A-D])?\s*$)""")

        /** A header on its own line, optionally with servings: `Ingrediënten (4 personen)`, `Zutaten für 4 Personen:`. */
        private const val HEADER_TAIL = """\s*(?:\(.{0,30}\)|(?:voor|for|für|pour|per)\s+.{0,24})?\s*:?\s*$"""

        private val ingredientsHeader = Regex(
            """(?im)^\s*(?:#+\s*)?(?:ingredi[eëé]nten|ingredients?|zutaten|ingr[ée]dients?|ingredienti|ingredientes|""" +
                """wat\s+heb\s+je\s+nodig|benodigdheden|you(?:'|’)?ll\s+need|what\s+you\s+need)""" + HEADER_TAIL
        )
        private val methodHeader = Regex(
            """(?im)^\s*(?:#+\s*)?(?:bereiding(?:swijze)?|werkwijze|zo\s+maak\s+je\s+het|method|instructions|directions|""" +
                """preparation|steps|how\s+to\s+make\s+it|zubereitung|anleitung|pr[ée]paration|[ée]tapes|""" +
                """preparazione|procedimento|preparaci[oó]n|elaboraci[oó]n)""" + HEADER_TAIL
        )

        /** Food packaging: a nutrition table lists grams per nutrient and is not a recipe. */
        private val nutritionTable = Regex(
            """(?i)\b(?:voedingswaarde|nutrition(?:al)?\s+(?:facts|information|values?)|nährwert|valeurs?\s+nutritionnelles?|""" +
                """valori\s+nutrizionali|koolhydraten|carbohydrates?|kohlenhydrate|glucides|\d+\s*kJ\b)"""
        )

        private val ovenTemperature = Regex(
            """(?i)(?:\b\d{2,3}\s*°\s*[CF]?(?!\p{L})|\b\d{2,3}\s*graden\b|\b\d{2,3}\s*degrees\b|\b\d{2,3}\s*grad\b|""" +
                """\bgas\s*mark\s*\d|\bthermostat\s*\d|\bheteluchtoven\b|\bvoorverwarm|\bverwarm\s+(?:de\s+)?oven|\bheat\s+(?:the\s+)?oven|\bpre-?heat|\bvorheizen|""" +
                """\bpréchauffe|\bprechauffe|\bpreriscalda|\bprecalienta)"""
        )
        private val servings = Regex(
            """(?i)(?:\b\d+\s*(?:-\s*\d+\s*)?(?:personen|persons?|people|porties|portions?|portionen|personnes|""" +
                """persone|porzioni|raciones)\b|\bserves\s+\d|\bservings?\s*[\:\s]\s*\d|\byields?\s*[\:\s]\s*\d|""" +
                """\bvoor\s+\d+\s+pers|\bfür\s+\d+\s+pers)"""
        )
        private val cookingVerbPatterns = listOf(
            // Dutch imperatives
            "snijd", "hak", "bak", "kook", "roer", "meng", "klop", "verwarm", "smoor", "stoof",
            "rooster", "schil", "giet", "breng", "laat\\s+\\S+\\s+(?:sudderen|koken|rusten|afkoelen|rijzen)",
            "kruid", "proef", "serveer", "zeef", "pureer", "blancheer", "garneer",
            // English
            "chop", "dice", "slice", "stir", "whisk", "bake", "simmer", "boil", "fry", "saute", "sauté", "roast",
            "knead", "drain", "serve", "preheat", "grill", "marinate", "fold\\s+in", "bring\\s+to\\s+(?:a|the)\\s+boil",
            // German
            "hacken", "schneiden", "rühren", "backen", "kochen", "anbraten", "würzen", "servieren",
            // French
            "mélangez", "coupez", "faites\\s+cuire", "ajoutez", "servez", "épluchez",
            // Italian / Spanish
            "mescolare", "tagliare", "cuocere", "aggiungere", "servire", "mezcla", "corta", "añade", "hornea"
        // Use Pattern flags instead of inline `(?iu)`: Android's ICU regex does not portably support inline `(?u)`,
        // while OpenJDK JVM tests still need UNICODE_CASE for accented verbs (`épluchez`, `rühren`, `mélangez`, ...).
        ).map {
            Pattern.compile("""(?<!\p{L})$it(?!\p{L})""", Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE).toRegex()
        }

        private val recipeWord = Pattern.compile(
            """(?<!\p{L})(?:recept(?:en)?|recipes?|rezepte?|recettes?|ricett[ae]|recetas?)(?!\p{L})""",
            Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE
        ).toRegex()
        private val recipeLink = Regex(
            """(?i)https?://\S*/(?:recepten?|recipes?|rezepte?|recettes?|ricett[ae]|recetas?|allerhande/recept)(?:/|-|\b)\S*"""
        )

        fun from(text: String): RecipeEvidence {
            val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val ingredientLines = lines.count { line ->
                !priceTail.containsMatchIn(line) &&
                    (leadingQuantityLine.containsMatchIn(line) || trailingQuantityLine.matches(line))
            }
            return RecipeEvidence(
                ingredientLines = ingredientLines,
                hasIngredientsHeader = ingredientsHeader.containsMatchIn(text),
                hasMethodHeader = methodHeader.containsMatchIn(text),
                hasOvenTemperature = ovenTemperature.containsMatchIn(text),
                hasServings = servings.containsMatchIn(text),
                cookingVerbs = cookingVerbPatterns.count { it.containsMatchIn(text) },
                hasRecipeWord = recipeWord.containsMatchIn(text),
                hasRecipeLink = recipeLink.containsMatchIn(text),
                hasNutritionTable = nutritionTable.containsMatchIn(text)
            )
        }
    }
}
