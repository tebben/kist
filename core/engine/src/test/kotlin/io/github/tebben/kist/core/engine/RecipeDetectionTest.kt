package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.RawMemory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecipeDetectionTest {

    // ---------- Positives ----------

    private val dutchLasagneNote = """
        Lasagne van oma
        Ingrediënten (4 personen)
        - 500 g rundergehakt
        - 1 ui
        - 2 tenen knoflook
        - 400 g tomatenblokjes
        - 250 ml bechamelsaus
        - 12 lasagnebladen
        Bereiding
        Verwarm de oven voor op 180 °C. Fruit de ui en knoflook, bak het gehakt rul.
        Schep laagjes in de ovenschaal en bak 40 minuten.
    """.trimIndent()

    private val englishPancakes = """
        Fluffy pancakes
        Serves 4
        Ingredients
        200 g plain flour
        1 tsp baking powder
        2 tbsp sugar
        300 ml milk
        1 egg
        Method
        Whisk the flour, baking powder and sugar. Stir in the milk and egg.
        Fry in a hot pan for 2 minutes each side and serve warm.
    """.trimIndent()

    /** No headers at all: quantities, an oven temperature and cooking verbs carry it. */
    private val dutchCakeWithoutHeaders = """
        Appeltaart
        250 gr bloem
        150 gr boter
        100 gr suiker
        1 el kaneel
        Meng bloem, boter en suiker tot een deeg. Bak 60 min op 170 graden.
    """.trimIndent()

    /** American units and fractions. */
    private val americanCookies = """
        Chocolate chip cookies
        2 1/4 cups all-purpose flour
        1 tsp baking soda
        ½ cup sugar
        1 cup butter, softened
        2 cups chocolate chips
        Preheat oven to 375°F. Bake 9 to 11 minutes.
    """.trimIndent()

    private val germanRecipe = """
        Kartoffelsuppe
        Zutaten für 4 Personen
        1 kg Kartoffeln
        2 Zwiebeln
        1 l Gemüsebrühe
        200 ml Sahne
        Zubereitung
        Kartoffeln schneiden, in der Brühe 20 Minuten kochen und würzen.
    """.trimIndent()

    private val frenchRecipe = """
        Quiche lorraine
        Ingrédients
        200 g de lardons
        3 oeufs
        20 cl de crème
        Préparation
        Préchauffez le four à 180°C. Mélangez les oeufs et la crème, faites cuire 35 minutes.
    """.trimIndent()

    /** A cookbook page photographed: OCR text with ingredient lines and a temperature. */
    private val cookbookPageOcr = """
        RISOTTO MET PADDENSTOELEN
        voor 2 personen
        300 g risottorijst
        1 l kippenbouillon
        250 g kastanjechampignons
        50 g parmezaan
        Snijd de champignons. Roer de rijst steeds door
        en laat 18 minuten sudderen.
    """.trimIndent()

    private val sharedRecipeLink = "Romige pasta met zalm | Allerhande\nhttps://www.ah.nl/allerhande/recept/R-R1194316/romige-pasta-met-zalm"

    private val sharedEnglishRecipeLink = "https://www.bbcgoodfood.com/recipes/easy-pancakes"

    // ---------- Negatives ----------

    private val shoppingList = """
        Boodschappen
        500 g gehakt
        1 l melk
        1 kg aardappelen
        2 uien
        brood
        kaas
    """.trimIndent()

    private val englishShoppingList = """
        Groceries
        2 lbs chicken
        1 cup rice
        500 g pasta
        milk, eggs, bread
    """.trimIndent()

    /** Supermarket receipt: food with quantities, but prices, a total and BTW. */
    private val supermarketReceipt = """
        ALBERT HEIJN 1234
        Kassabon
        BANANEN 1 KG            2,49
        GEHAKT 500 G            4,99
        VOLLE MELK 1 L          1,29
        BLOEM 1 KG              1,15
        TOTAAL                  9,92
        PIN                     9,92
        BTW 9%                  0,82
        16-12-2026 18:22
    """.trimIndent()

    /** Online grocery order: lists the same food as a recipe, plus prices and a total. */
    private val groceryOrderScreenshot = """
        Picnic
        Je bestelling
        Bloem 1 kg              € 1,15
        Roomboter 250 g         € 2,79
        Suiker 1 kg             € 1,39
        Eieren 10 stuks         € 3,19
        Totaal                  € 8,52
    """.trimIndent()

    private val concertETicket = """
        E-TICKET
        Ziggo Dome Amsterdam
        Deuren open 18:30
        Ingang C
        Vak 104  Rij 12  Stoel 7
        Totaal incl. BTW 83,75
    """.trimIndent()

    private val prescriptionNote = """
        Recept ophalen bij de apotheek
        Amoxicilline 500 mg
        3x per dag 1 tablet
    """.trimIndent()

    private val weatherScreenshot = """
        Utrecht
        18°C
        Zonnig
        Morgen 21°
    """.trimIndent()

    /** Back of a pancake-mix pack: an ingredient list and gram lines, but a nutrition table. */
    private val productLabelOcr = """
        Ingrediënten: tarwebloem, suiker, magere melkpoeder, rijsmiddel, zout.
        Voedingswaarde per 100 g
        Energie 1480 kJ / 350 kcal
        Vet 2,5 g
        Koolhydraten 70 g
        waarvan suikers 9 g
        Eiwitten 10 g
        Zout 1,2 g
    """.trimIndent()

    private val foodChat = """
        Sanne
        Zullen we vanavond pizza bakken?
        Ik heb nog 500 g bloem en 1 blik tomaten
        Top, ik neem kaas mee
    """.trimIndent()

    private val orderEmail = """
        Order confirmation
        Method
        Payment by card
        2 kg dog food
        1 l shampoo
        500 g coffee beans
    """.trimIndent()

    private val plainNote = "Bel de garage voor de APK, auto moet voor 2027-01-15 gekeurd zijn."

    private fun camera(ocr: String) =
        ImageSignals(widthPx = 3072, heightPx = 4080, hasCameraExif = true, isPng = false, ocrText = ocr)

    private fun pixelScreenshot(ocr: String) =
        ImageSignals(widthPx = 1344, heightPx = 2992, hasCameraExif = false, isPng = true, ocrText = ocr)

    // ---------- Notes ----------

    @Test
    fun `Dutch recipe note is a recipe`() {
        assertEquals(MediaType.RECIPE, MediaTypeDetector.detectNote(dutchLasagneNote))
    }

    @Test
    fun `English recipe note is a recipe`() {
        assertEquals(MediaType.RECIPE, MediaTypeDetector.detectNote(englishPancakes))
    }

    @Test
    fun `recipe without headers is found by quantities, oven and verbs`() {
        assertEquals(MediaType.RECIPE, MediaTypeDetector.detectNote(dutchCakeWithoutHeaders))
    }

    @Test
    fun `American cups and fractions are a recipe`() {
        val evidence = RecipeEvidence.from(americanCookies)
        assertTrue(evidence.ingredientLines >= 4)
        assertTrue(evidence.hasOvenTemperature)
        assertEquals(MediaType.RECIPE, MediaTypeDetector.detectNote(americanCookies))
    }

    @Test
    fun `German and French recipes are recipes`() {
        assertEquals(MediaType.RECIPE, MediaTypeDetector.detectNote(germanRecipe))
        assertEquals(MediaType.RECIPE, MediaTypeDetector.detectNote(frenchRecipe))
    }

    @Test
    fun `shared recipe links are recipes`() {
        assertEquals(MediaType.RECIPE, MediaTypeDetector.detectNote(sharedRecipeLink))
        assertEquals(MediaType.RECIPE, MediaTypeDetector.detectNote(sharedEnglishRecipeLink))
    }

    @Test
    fun `shopping lists stay plain notes`() {
        assertNull(MediaTypeDetector.detectNote(shoppingList))
        assertNull(MediaTypeDetector.detectNote(englishShoppingList))
    }

    @Test
    fun `pasted receipt stays a plain note`() {
        assertNull(MediaTypeDetector.detectNote(supermarketReceipt))
    }

    @Test
    fun `prescription mentioning recept is not a recipe`() {
        assertNull(MediaTypeDetector.detectNote(prescriptionNote))
    }

    @Test
    fun `plain notes stay plain`() {
        assertNull(MediaTypeDetector.detectNote(plainNote))
        assertNull(MediaTypeDetector.detectNote("Recept voor lasagne opzoeken"))
        assertNull(MediaTypeDetector.detectNote(""))
    }

    // ---------- Images and files ----------

    @Test
    fun `photo of a cookbook page is a recipe`() {
        assertEquals(MediaType.RECIPE, MediaTypeDetector.detect(camera(cookbookPageOcr)))
    }

    @Test
    fun `screenshot of a recipe site is a recipe`() {
        assertEquals(MediaType.RECIPE, MediaTypeDetector.detect(pixelScreenshot(englishPancakes)))
    }

    @Test
    fun `recipe PDF or Markdown file is a recipe`() {
        assertEquals(MediaType.RECIPE, MediaTypeDetector.detectFile(dutchLasagneNote))
        assertEquals(MediaType.RECIPE, MediaTypeDetector.detectFile(germanRecipe))
    }

    @Test
    fun `supermarket receipt photo stays a receipt`() {
        assertFalse(RecipeEvidence.from(supermarketReceipt).isRecipe)
        assertEquals(MediaType.RECEIPT, MediaTypeDetector.detect(camera(supermarketReceipt)))
    }

    @Test
    fun `grocery order with prices is never a recipe`() {
        // Priced lines never count as ingredients; the screenshot receipt rules (tax line or receipt word) decide
        // between receipt and screenshot as before.
        assertEquals(0, RecipeEvidence.from(groceryOrderScreenshot).ingredientLines)
        assertEquals(MediaType.SCREENSHOT, MediaTypeDetector.detect(pixelScreenshot(groceryOrderScreenshot)))
        assertNull(MediaTypeDetector.detectNote(groceryOrderScreenshot))
    }

    @Test
    fun `ticket stays a ticket`() {
        assertEquals(MediaType.TICKET, MediaTypeDetector.detectFile(concertETicket))
        assertNull(MediaTypeDetector.detectNote(concertETicket))
    }

    @Test
    fun `photo of a shopping list is not a recipe`() {
        assertEquals(MediaType.PHOTO, MediaTypeDetector.detect(camera(shoppingList)))
    }

    @Test
    fun `food packaging label with a nutrition table is not a recipe`() {
        val evidence = RecipeEvidence.from(productLabelOcr)
        assertTrue(evidence.hasNutritionTable)
        assertFalse(evidence.isRecipe)
        assertEquals(MediaType.DOCUMENT, MediaTypeDetector.detect(camera(productLabelOcr)))
    }

    @Test
    fun `chat about cooking is not a recipe`() {
        assertEquals(MediaType.SCREENSHOT, MediaTypeDetector.detect(pixelScreenshot(foodChat)))
        assertNull(MediaTypeDetector.detectNote(foodChat))
    }

    @Test
    fun `order email with a Method line and units is not a recipe`() {
        assertNull(MediaTypeDetector.detectNote(orderEmail))
    }

    @Test
    fun `ingredient header with servings counts, inline ingredient list does not`() {
        assertTrue(RecipeEvidence.from("Ingrediënten (4 personen)").hasIngredientsHeader)
        assertTrue(RecipeEvidence.from("## Ingredients").hasIngredientsHeader)
        assertTrue(RecipeEvidence.from("Zutaten für 4 Personen:").hasIngredientsHeader)
        assertFalse(RecipeEvidence.from("Ingrediënten: tarwebloem, suiker, zout").hasIngredientsHeader)
    }

    @Test
    fun `weather screenshot with temperatures stays a screenshot`() {
        assertEquals(MediaType.SCREENSHOT, MediaTypeDetector.detect(pixelScreenshot(weatherScreenshot)))
    }

    // ---------- Evidence details ----------

    @Test
    fun `ingredient lines need a kitchen unit and no price`() {
        val evidence = RecipeEvidence.from("200 g bloem\nbloem 200 g\nBloem: 200 g\n2 el olie\n2 eieren\nBLOEM 1 KG 1,15\n4 grote uien")
        assertEquals(4, evidence.ingredientLines)
    }

    @Test
    fun `uppercase accented cooking verbs and recipe word match case-insensitively`() {
        val evidence = RecipeEvidence.from("RECEPT\nÉPLUCHEZ les pommes, RÜHREN, MÉLANGEZ, SAUTÉ et AÑADE.")
        assertTrue(evidence.hasRecipeWord)
        assertEquals(5, evidence.cookingVerbs)
    }

    @Test
    fun `oven temperature forms`() {
        listOf("180°C", "180 °C", "bak op 200 graden", "350°F", "Gas mark 4", "Verwarm de oven voor", "Preheat the oven")
            .forEach { assertTrue(it, RecipeEvidence.from(it).hasOvenTemperature) }
        assertFalse(RecipeEvidence.from("Bus 180 vertrekt om 18:00").hasOvenTemperature)
    }

    @Test
    fun `servings forms`() {
        listOf("4 personen", "Serves 6", "Servings: 4", "Yields: 2", "voor 2 pers.", "für 4 Personen", "6 porties", "pour 4 personnes")
            .forEach { assertTrue(it, RecipeEvidence.from(it).hasServings) }
    }

    // ---------- Model and prompts ----------

    @Test
    fun `notes can be a recipe but no other media type`() {
        assertEquals(MediaType.RECIPE, MediaType.resolve(MemoryKind.FACT, MediaType.RECIPE))
        assertNull(MediaType.resolve(MemoryKind.FACT, MediaType.RECEIPT))
        assertNull(MediaType.resolve(MemoryKind.FACT, null))
        assertEquals(listOf(MediaType.RECIPE), MediaType.choicesFor(MemoryKind.FACT))
        assertTrue(MediaType.RECIPE in MediaType.choicesFor(MemoryKind.FILE))
        assertTrue(MediaType.RECIPE in MediaType.choicesFor(MemoryKind.IMAGE))
        assertEquals("#recipe", MediaType.RECIPE.tag)
    }

    @Test
    fun `keeping a note plain overrides a detected recipe`() {
        val raw = RawMemory(
            id = 1, code = "MEM·001", kind = MemoryKind.FACT, rawText = dutchLasagneNote, mediaRelPath = null,
            capturedAtIso = "2026-12-16T20:00:00", capturedDate = "2026-12-16", capturedTime = "20:00",
            exifLocation = null
        )
        assertEquals(MediaType.RECIPE, MediaType.effective(raw, MediaType.RECIPE))
        assertNull(MediaType.effective(raw.copy(userKeepsNote = true), MediaType.RECIPE))
        assertEquals(MediaType.RECIPE, MediaType.effective(raw.copy(userMediaType = MediaType.RECIPE), null))
    }

    @Test
    fun `recipes get their own caption prompt and summary rule`() {
        val caption = LlmEnrichmentPrompts.captionPrompt(MediaType.RECIPE, "200 g bloem")
        assertTrue(caption!!.startsWith(LlmEnrichmentPrompts.RECIPE_CAPTION_PROMPT))
        val prompt = LlmEnrichmentPrompts.buildEnrichmentPrompt(
            LlmEnrichmentInput(
                kind = MemoryKind.FACT, rawText = englishPancakes, capturedDate = "2026-12-16", ocrText = null,
                structuredFacts = null, exifLocation = null, imagePath = null, candidateSpaces = emptyList(),
                mediaType = MediaType.RECIPE
            ),
            caption = null
        )
        assertTrue(prompt.contains(LlmEnrichmentPrompts.RECIPE_SUMMARY_RULE))
        assertTrue(prompt.contains("Memory (recipe, 2026-12-16)"))
    }
}
