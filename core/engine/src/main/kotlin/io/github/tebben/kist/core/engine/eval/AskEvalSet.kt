package io.github.tebben.kist.core.engine.eval

import io.github.tebben.kist.core.engine.eval.AnswerCheck.AnyOf
import io.github.tebben.kist.core.engine.eval.AnswerCheck.MentionsDate
import io.github.tebben.kist.core.engine.eval.AnswerCheck.NoneOf
import io.github.tebben.kist.core.engine.eval.AnswerCheck.SaysNotFound
import java.time.LocalDate

/** What a question mostly exercises; the report breaks scores down by this. */
enum class EvalCategory {
    RECEIPT, SPENDING, TICKET, EVENT, NOTE, PHOTO, PLACE, RELATIVE_DATE, NAME, FOLLOW_UP, NOT_IN_VAULT,

    /** Complete answers from notes with several moments, kept in order, told to the user in the second person. */
    ANSWER_STYLE
}

data class AskEvalCase(
    /** Stable id, e.g. `nl-blof-when`; reports compare runs by it, so never reuse one for a different question. */
    val id: String,
    /** `nl` or `en`: the language of the question. */
    val language: String,
    val category: EvalCategory,
    val question: String,
    /** [EvalVault] keys that answer the question; empty when the vault has no answer. */
    val expected: List<String>,
    /** Every check must pass for the answer to count as correct. */
    val checks: List<AnswerCheck>,
    /** Earlier questions of the same conversation, asked first and not scored. */
    val history: List<String> = emptyList()
)

/**
 * About 50 questions over [EvalVault], in the mix Teebs actually asks: Dutch and English, names with accents,
 * receipts and spending, tickets and appointments, relative dates, photos and places ("bij", "near", "in de buurt
 * van"), follow-ups, and a few questions the vault cannot answer.
 *
 * Adding a case: give it a new id, point [AskEvalCase.expected] at vault keys, and keep checks to facts (a number,
 * a name, a date) rather than wording. `AskEvalSetTest` checks the ids and keys.
 */
object AskEvalSet {

    private fun d(iso: String) = MentionsDate(LocalDate.parse(iso))
    private fun has(vararg options: String) = AnyOf(options.toList())
    private fun not(vararg options: String) = NoneOf(options.toList())

    /** The answer talks to the user ("jullie hebben"), not as the user ("we hebben"), whatever the note says. */
    private val notFirstPersonNl = not("we hebben", "wij hebben", "we zijn ", "wij zijn ", "ik heb ")
    private val notFirstPersonEn = not("we had", "we went", "we started", "we ate", "we did", "i had")

    val cases: List<AskEvalCase> = listOf(
        // ── Receipts ─────────────────────────────────────────────────────────────
        AskEvalCase(
            "en-dishwasher-when-price", "en", EvalCategory.RECEIPT,
            "When did we buy the dishwasher and how much was it?",
            listOf("coolblue_dishwasher"), listOf(d("2026-03-14"), has("649"))
        ),
        AskEvalCase(
            "nl-headphones-warranty", "nl", EvalCategory.RECEIPT,
            "Tot wanneer heb ik garantie op mijn koptelefoon?",
            listOf("bol_headphones"), listOf(has("2028"))
        ),
        AskEvalCase(
            "nl-lidl-what", "nl", EvalCategory.RECEIPT,
            "Wat had ik bij de Lidl gekocht?",
            listOf("lidl_dec10"), listOf(has("lichtsnoer", "kerstverlichting", "led", "light"), has("batterij", "batteries", "battery"))
        ),
        AskEvalCase(
            "en-gamma-screws", "en", EvalCategory.RECEIPT,
            "What did I buy at the Gamma?",
            listOf("gamma_nov28"), listOf(has("schroe", "screw", "spax"))
        ),
        AskEvalCase(
            "nl-maastricht-dinner-cost", "nl", EvalCategory.RECEIPT,
            "Hoeveel kostte het etentje met Saskia in Maastricht?",
            listOf("sjiek_dinner"), listOf(has("78,50", "78.50", "78,5"))
        ),
        AskEvalCase(
            "en-energy-refund", "en", EvalCategory.RECEIPT,
            "How much did we get back from Eneco?",
            listOf("eneco_refund"), listOf(has("212"))
        ),

        // ── Spending (exact sums) ────────────────────────────────────────────────
        AskEvalCase(
            "nl-ah-this-month", "nl", EvalCategory.SPENDING,
            "Hoeveel heb ik deze maand bij Albert Heijn uitgegeven?",
            listOf("ah_dec05", "ah_dec16"), listOf(has("46,07", "46.07"), not("31,10", "77,17", "77.17"))
        ),
        AskEvalCase(
            "en-ah-november", "en", EvalCategory.SPENDING,
            "How much did I spend at Albert Heijn in November?",
            listOf("ah_nov21"), listOf(has("31,10", "31.10", "31,1"))
        ),
        AskEvalCase(
            "nl-fuel-cost", "nl", EvalCategory.SPENDING,
            "Hoeveel heb ik betaald voor het tanken?",
            listOf("shell_vught"), listOf(has("76,04", "76.04"))
        ),

        // ── Tickets ──────────────────────────────────────────────────────────────
        AskEvalCase(
            "nl-blof-when", "nl", EvalCategory.TICKET,
            "Wanneer gaan we naar Blof?",
            listOf("blof_ticket"), listOf(d("2027-02-13"))
        ),
        AskEvalCase(
            "en-blof-who", "en", EvalCategory.NAME,
            "Who am I going to the Blöf concert with?",
            listOf("blof_ticket"), listOf(has("Marleen"), not("Marlene"))
        ),
        AskEvalCase(
            "nl-w2-time", "nl", EvalCategory.TICKET,
            "Hoe laat begint het concert in de W2?",
            listOf("prins_ticket"), listOf(has("20:00", "20.00", "8 uur", "8 pm", "8pm", "8:00"))
        ),
        AskEvalCase(
            "en-upcoming-concerts", "en", EvalCategory.TICKET,
            "Which concerts do I have coming up?",
            listOf("prins_ticket", "blof_ticket"), listOf(has("Prins"), has("Blof"), not("Racoon"))
        ),
        AskEvalCase(
            "nl-train-time", "nl", EvalCategory.TICKET,
            "Hoe laat gaat mijn trein naar Amsterdam?",
            listOf("ns_ticket"), listOf(has("08:14", "8:14", "08.14", "8.14"))
        ),
        AskEvalCase(
            "en-flight-number", "en", EvalCategory.TICKET,
            "What's my flight number to Lisbon?",
            listOf("klm_lisbon"), listOf(has("KL1691", "KL 1691"))
        ),
        AskEvalCase(
            "nl-lisbon-when", "nl", EvalCategory.TICKET,
            "Wanneer vlieg ik naar Lissabon?",
            listOf("klm_lisbon"), listOf(d("2027-03-05"))
        ),
        AskEvalCase(
            "en-rijksmuseum-when", "en", EvalCategory.TICKET,
            "When did we go to the Rijksmuseum?",
            listOf("rijksmuseum_ticket"), listOf(d("2026-10-17"), not("12 oct", "october 12", "12 oktober", "2026-10-12"))
        ),

        // ── Appointments and events ──────────────────────────────────────────────
        AskEvalCase(
            "nl-dentist-when", "nl", EvalCategory.EVENT,
            "Wanneer moet ik naar de tandarts?",
            listOf("dentist_jan"), listOf(d("2027-01-07"), has("09:30", "9:30", "09.30", "9.30"))
        ),
        AskEvalCase(
            "en-apk-expiry", "en", EvalCategory.EVENT,
            "When does the APK of the car expire?",
            listOf("apk_polo"), listOf(d("2027-01-31"))
        ),
        AskEvalCase(
            "en-marleen-gift", "en", EvalCategory.EVENT,
            "What could I give Marleen for her birthday?",
            listOf("marleen_party"), listOf(has("boek", "book"), has("Hart"))
        ),
        AskEvalCase(
            "nl-marleen-age", "nl", EvalCategory.NAME,
            "Hoe oud wordt Marleen?",
            listOf("marleen_birthdate", "marleen_party"), listOf(has("40"))
        ),
        AskEvalCase(
            "nl-btw-who", "nl", EvalCategory.NAME,
            "Met wie heb ik een call over de BTW?",
            listOf("accountant_call"), listOf(has("Ruud"))
        ),
        AskEvalCase(
            "en-christmas-dessert", "en", EvalCategory.EVENT,
            "What is Saskia bringing to Christmas dinner?",
            listOf("christmas_dinner"), listOf(has("toetje", "dessert", "nagerecht"))
        ),
        AskEvalCase(
            "nl-today-plans", "nl", EvalCategory.RELATIVE_DATE,
            "Wat staat er vandaag op de planning?",
            listOf("office_party"), listOf(has("kerstborrel", "borrel", "christmas"))
        ),

        // ── Notes ────────────────────────────────────────────────────────────────
        AskEvalCase(
            "en-guest-wifi", "en", EvalCategory.NOTE,
            "What's the guest wifi password?",
            listOf("wifi_guest"), listOf(has("zonnebloem-42"))
        ),
        AskEvalCase(
            "nl-ladder-who", "nl", EvalCategory.NOTE,
            "Wie heeft mijn ladder?",
            listOf("ladder_henk"), listOf(has("Henk"))
        ),
        AskEvalCase(
            "en-joost-campsite", "en", EvalCategory.NAME,
            "Which campsite did Joost recommend?",
            listOf("joost_ardeche"), listOf(has("La Plage"))
        ),
        AskEvalCase(
            "nl-paint-colour", "nl", EvalCategory.NOTE,
            "Welke verfkleur hebben we in de woonkamer gebruikt?",
            listOf("paint_livingroom"), listOf(has("Warm Grey"), has("1043"))
        ),
        AskEvalCase(
            "en-boiler-service", "en", EvalCategory.NOTE,
            "Who services our boiler and what's their number?",
            listOf("boiler_service"), listOf(has("Feenstra"), has("1234567", "123 45 67"))
        ),
        AskEvalCase(
            "nl-kale-amount", "nl", EvalCategory.NOTE,
            "Hoeveel boerenkool heb ik nodig voor stamppot?",
            listOf("stamppot_recipe"), listOf(has("500"))
        ),
        AskEvalCase(
            "en-marleen-book", "en", EvalCategory.NAME,
            "Which book did Marleen recommend?",
            listOf("book_tip"), listOf(has("Het smelt"))
        ),
        AskEvalCase(
            "en-pasteis-lisbon", "en", EvalCategory.NAME,
            "Where should I get pasteis de nata in Lisbon?",
            listOf("lisbon_tips"), listOf(has("Manteigaria"))
        ),
        AskEvalCase(
            "nl-insurance-number", "nl", EvalCategory.NOTE,
            "Wat is mijn polisnummer van de reisverzekering?",
            listOf("travel_insurance"), listOf(has("7781-220-45", "778122045"))
        ),
        AskEvalCase(
            "nl-marleen-phone", "nl", EvalCategory.NAME,
            "Wat is het nieuwe nummer van Marleen?",
            listOf("marleen_phone"), listOf(has("41234567"))
        ),
        AskEvalCase(
            "en-postgres-owner", "en", EvalCategory.PHOTO,
            "Who owns the Postgres migration?",
            listOf("whiteboard_sprint"), listOf(has("Saskia"))
        ),
        AskEvalCase(
            "nl-bike-frame", "nl", EvalCategory.PHOTO,
            "Wat is het framenummer van mijn fiets?",
            listOf("bike_frame"), listOf(has("482910"))
        ),
        AskEvalCase(
            "en-monstera-water", "en", EvalCategory.PHOTO,
            "How often should I water the monstera?",
            listOf("monstera"), listOf(has("10"))
        ),

        // ── Relative dates ───────────────────────────────────────────────────────
        AskEvalCase(
            "en-parked-yesterday", "en", EvalCategory.RELATIVE_DATE,
            "Where did I park yesterday?",
            listOf("parking_jaarbeurs"), listOf(has("P3"), has("P3 F", "P3-F", "P3, F", "rij F", "row F"))
        ),
        AskEvalCase(
            "nl-order-today", "nl", EvalCategory.RELATIVE_DATE,
            "Wat moest ik vandaag nog bestellen?",
            listOf("bolts_todo"), listOf(has("bout", "bolt"))
        ),
        AskEvalCase(
            "en-retro-last-week", "en", EvalCategory.RELATIVE_DATE,
            "What did we decide in last week's retro?",
            listOf("retro_notes"), listOf(has("vrijdag", "friday", "fridays"))
        ),
        AskEvalCase(
            "nl-called-yesterday", "nl", EvalCategory.RELATIVE_DATE,
            "Wie heb ik gisteren gebeld?",
            listOf("christmas_dinner"), listOf(has("Saskia"))
        ),
        AskEvalCase(
            "en-amsterdam-last-weekend", "en", EvalCategory.RELATIVE_DATE,
            "What did I do in Amsterdam last weekend?",
            listOf("amsterdam_market"), listOf(has("kerstmarkt", "christmas market"))
        ),

        // ── Places (for the nearby ranking change) ───────────────────────────────
        AskEvalCase(
            "nl-photos-scheveningen", "nl", EvalCategory.PLACE,
            "Welke foto's heb ik in Scheveningen gemaakt?",
            listOf("scheveningen_sunset", "scheveningen_fish"), listOf(has("kibbeling", "simonis", "zonsondergang", "sunset", "pier"))
        ),
        AskEvalCase(
            "nl-walk-near-den-bosch", "nl", EvalCategory.PLACE,
            "Waar heb ik gewandeld in de buurt van Den Bosch?",
            listOf("vught_walk"), listOf(has("heide", "Vught", "heath"))
        ),
        AskEvalCase(
            "nl-fuel-near-den-bosch", "nl", EvalCategory.PLACE,
            "Waar heb ik getankt bij Den Bosch?",
            listOf("shell_vught"), listOf(has("Shell"), has("Vught"))
        ),
        AskEvalCase(
            "en-eindhoven-what", "en", EvalCategory.PLACE,
            "What did I see in Eindhoven?",
            listOf("ddw_eindhoven"), listOf(has("Dutch Design Week", "design week", "DDW", "Strijp"))
        ),
        AskEvalCase(
            "en-near-lisbon", "en", EvalCategory.PLACE,
            "What did I save near Lisbon?",
            listOf("lisbon_tram", "lisbon_tips", "klm_lisbon"), listOf(has("tram", "Manteigaria", "KL1691"))
        ),
        AskEvalCase(
            "en-lunch-near-office", "en", EvalCategory.PLACE,
            "Where did we have lunch near the office?",
            listOf("utrecht_lunch"), listOf(has("Broodje Mario", "Mario"))
        ),
        AskEvalCase(
            "nl-bathroom-quote-den-bosch", "nl", EvalCategory.PLACE,
            "Wat kostte de offerte voor de badkamer in Den Bosch?",
            listOf("tiler_quote"), listOf(has("2.840", "2840", "2 840"))
        ),
        AskEvalCase(
            "nl-market-den-bosch", "nl", EvalCategory.PLACE,
            "Wat heb ik op de markt in Den Bosch gekocht?",
            listOf("bosch_market"), listOf(has("stroopwafel"))
        ),

        // ── Follow-ups ───────────────────────────────────────────────────────────
        AskEvalCase(
            "nl-blof-where-followup", "nl", EvalCategory.FOLLOW_UP,
            "En waar is dat?",
            listOf("blof_ticket"), listOf(has("Ziggo Dome")),
            history = listOf("Wanneer gaan we naar Blof?")
        ),
        AskEvalCase(
            "en-dishwasher-model-followup", "en", EvalCategory.FOLLOW_UP,
            "Which model is it?",
            listOf("coolblue_dishwasher"), listOf(has("SN65ZX49CE")),
            history = listOf("When did we buy the dishwasher?")
        ),
        AskEvalCase(
            "nl-henk-house-followup", "nl", EvalCategory.FOLLOW_UP,
            "Op welk nummer woont hij?",
            listOf("ladder_henk"), listOf(has("14")),
            history = listOf("Wie heeft mijn ladder?")
        ),

        // ── Answer style: every moment of a note, in order, addressed to the user ──
        AskEvalCase(
            "nl-tilburg-what-did-we-do", "nl", EvalCategory.ANSWER_STYLE,
            "Wat hebben we allemaal gedaan op het dagje Tilburg?",
            listOf("tilburg_day"),
            listOf(has("TextielMuseum", "Textiel Museum"), has("Burgerij"), has("theater", "voorstelling"), notFirstPersonNl)
        ),
        AskEvalCase(
            "nl-tilburg-lunch-where", "nl", EvalCategory.ANSWER_STYLE,
            "Wat hebben we gegeten in Tilburg?",
            listOf("tilburg_day"),
            listOf(has("bitterbal", "pulled pork"), has("Burgerij"), notFirstPersonNl)
        ),
        AskEvalCase(
            "nl-tilburg-eat-followup", "nl", EvalCategory.ANSWER_STYLE,
            "En gegeten?",
            listOf("tilburg_day"),
            listOf(has("bitterbal", "pulled pork"), has("Burgerij"), not("tijdens de voorstelling", "in het theater gegeten"), notFirstPersonNl),
            history = listOf("Wat hebben we gedaan in Tilburg met Ruud?")
        ),
        AskEvalCase(
            "en-ghent-what-did-we-do", "en", EvalCategory.ANSWER_STYLE,
            "What did we do during the Ghent weekend?",
            listOf("ghent_weekend"),
            listOf(has("boat"), has("Belfry"), has("Waterhuis"), has("Pakhuis"), notFirstPersonEn)
        ),
        AskEvalCase(
            "en-ghent-before-dinner", "en", EvalCategory.ANSWER_STYLE,
            "What did we do in Ghent right before dinner?",
            listOf("ghent_weekend"),
            listOf(has("Waterhuis", "beer"), notFirstPersonEn)
        ),

        // ── Not in the vault: the answer should say so ───────────────────────────
        AskEvalCase(
            "nl-passport-expiry", "nl", EvalCategory.NOT_IN_VAULT,
            "Wanneer verloopt mijn paspoort?",
            emptyList(), listOf(SaysNotFound)
        ),
        AskEvalCase(
            "en-plumber-number", "en", EvalCategory.NOT_IN_VAULT,
            "What is the plumber's phone number?",
            emptyList(), listOf(SaysNotFound, not("088-1234567", "06-41234567"))
        ),
        AskEvalCase(
            "nl-jumbo-receipt", "nl", EvalCategory.NOT_IN_VAULT,
            "Wat heb ik bij de Jumbo gekocht?",
            emptyList(), listOf(SaysNotFound)
        ),

        // ── Deep document passage, temporal/agenda routing & uncited refusal ─────
        AskEvalCase(
            "nl-solar-inverter-warranty", "nl", EvalCategory.NOTE,
            "Hoe lang garantie zit er op de omvormer van de zonnepanelen?",
            listOf("solar_warranty"), listOf(has("12 jaar", "12"), has("SP-90421"))
        ),
        AskEvalCase(
            "en-this-weekend-agenda", "en", EvalCategory.EVENT,
            "What's coming up this weekend?",
            listOf("prins_ticket"), listOf(has("Prins"))
        ),
        AskEvalCase(
            "nl-next-week-agenda", "nl", EvalCategory.EVENT,
            "Welke afspraken heb ik volgende week?",
            listOf("ns_ticket", "christmas_dinner"), listOf(has("trein", "Amsterdam", "NS"), has("kerstdiner", "kerst", "Saskia"))
        ),
        AskEvalCase(
            "nl-saved-yesterday", "nl", EvalCategory.RELATIVE_DATE,
            "Wat heb ik gisteren opgeslagen?",
            listOf("christmas_dinner", "parking_jaarbeurs"), listOf(has("kerstdiner", "Saskia"), has("P3", "parkeren", "Jaarbeurs"))
        ),
        AskEvalCase(
            "en-car-insurance-policy-missing", "en", EvalCategory.NOT_IN_VAULT,
            "What is my car insurance policy number?",
            emptyList(), listOf(SaysNotFound, not("7781-220-45", "[MEM·"))
        )
    )
}
