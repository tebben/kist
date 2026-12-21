package io.github.tebben.kist.core.engine.eval

import io.github.tebben.kist.core.engine.eval.AnswerCheck.AnyOf
import io.github.tebben.kist.core.engine.eval.AnswerCheck.MentionsDate
import io.github.tebben.kist.core.engine.eval.AnswerCheck.NoneOf
import io.github.tebben.kist.core.engine.eval.AnswerCheck.SaysNotFound
import java.time.LocalDate

/** What a question mostly exercises; the report breaks scores down by this. */
enum class EvalCategory {
    RECEIPT, SPENDING, TICKET, EVENT, NOTE, PHOTO, PLACE, RELATIVE_DATE, NAME, FOLLOW_UP, NOT_IN_VAULT,

    /** The answer is in a memory the user linked to the one the question names ([EvalVault.links]). */
    LINKED,

    /** Complete answers from notes with several moments, kept in order, told to the user in the second person. */
    ANSWER_STYLE
}

data class AskEvalCase(
    /** Stable id, e.g. `nl-volker-when`; reports compare runs by it, so never reuse one for a different question. */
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
 * About 50 questions over [EvalVault], in the mix a real user asks: Dutch and English, names with accents,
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
            "nl-maastricht-dinner-cost-lotte", "nl", EvalCategory.RECEIPT,
            "Hoeveel kostte het etentje met Lotte in Maastricht?",
            listOf("maastricht_dinner"), listOf(has("78,50", "78.50", "78,5"))
        ),
        AskEvalCase(
            "en-energy-refund-vattenfall", "en", EvalCategory.RECEIPT,
            "How much did we get back from Vattenfall?",
            listOf("energy_refund"), listOf(has("184"))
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
            listOf("shell_rijswijk"), listOf(has("76,04", "76.04"))
        ),

        // ── Tickets ──────────────────────────────────────────────────────────────
        AskEvalCase(
            "nl-volker-when", "nl", EvalCategory.TICKET,
            "Wanneer gaan we naar Volker?",
            listOf("volker_ticket"), listOf(d("2027-02-20"))
        ),
        AskEvalCase(
            "en-volker-who", "en", EvalCategory.NAME,
            "Who am I going to the Völker concert with?",
            listOf("volker_ticket"), listOf(has("Marieke"), not("Marike"))
        ),
        AskEvalCase(
            "nl-paard-time", "nl", EvalCategory.TICKET,
            "Hoe laat begint het concert in Paard?",
            listOf("paard_ticket"), listOf(has("20:00", "20.00", "8 uur", "8 pm", "8pm", "8:00"))
        ),
        AskEvalCase(
            "en-upcoming-concerts-v2", "en", EvalCategory.TICKET,
            "Which concerts do I have coming up?",
            listOf("paard_ticket", "volker_ticket"), listOf(has("Meijer"), has("Volker"), not("Vlinders"))
        ),
        AskEvalCase(
            "nl-train-time-den-haag", "nl", EvalCategory.TICKET,
            "Hoe laat gaat mijn trein naar Amsterdam?",
            listOf("ns_ticket"), listOf(has("08:14", "8:14", "08.14", "8.14"))
        ),
        AskEvalCase(
            "en-flight-number-v2", "en", EvalCategory.TICKET,
            "What's my flight number to Lisbon?",
            listOf("klm_lisbon"), listOf(has("KL1695", "KL 1695"))
        ),
        AskEvalCase(
            "nl-lisbon-when-v2", "nl", EvalCategory.TICKET,
            "Wanneer vlieg ik naar Lissabon?",
            listOf("klm_lisbon"), listOf(d("2027-03-12"))
        ),
        AskEvalCase(
            "en-mauritshuis-when", "en", EvalCategory.TICKET,
            "When did we go to the Mauritshuis?",
            listOf("museum_ticket"), listOf(d("2026-10-24"), not("19 oct", "october 19", "19 oktober", "2026-10-19"))
        ),

        // ── Appointments and events ──────────────────────────────────────────────
        AskEvalCase(
            "nl-dentist-when", "nl", EvalCategory.EVENT,
            "Wanneer moet ik naar de tandarts?",
            listOf("dentist_jan"), listOf(d("2027-01-07"), has("09:30", "9:30", "09.30", "9.30"))
        ),
        AskEvalCase(
            "en-apk-expiry-v2", "en", EvalCategory.EVENT,
            "When does the APK of the car expire?",
            listOf("apk_car"), listOf(d("2027-02-26"))
        ),
        AskEvalCase(
            "en-marieke-gift", "en", EvalCategory.EVENT,
            "What could I give Marieke for her birthday?",
            listOf("partner_party"), listOf(has("boek", "book"), has("Haasse"))
        ),
        AskEvalCase(
            "nl-marieke-age", "nl", EvalCategory.NAME,
            "Hoe oud wordt Marieke?",
            listOf("partner_birthdate", "partner_party"), listOf(has("40"))
        ),
        AskEvalCase(
            "nl-btw-who-v2", "nl", EvalCategory.NAME,
            "Met wie heb ik een call over de BTW?",
            listOf("accountant_call"), listOf(has("Sander"))
        ),
        AskEvalCase(
            "en-christmas-dessert-lotte", "en", EvalCategory.EVENT,
            "What is Lotte bringing to Christmas dinner?",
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
            "nl-ladder-who-v2", "nl", EvalCategory.NOTE,
            "Wie heeft mijn ladder?",
            listOf("ladder_neighbour"), listOf(has("Kees"))
        ),
        AskEvalCase(
            "en-bram-campsite", "en", EvalCategory.NAME,
            "Which campsite did Bram recommend?",
            listOf("friend_ardeche"), listOf(has("La Plage"))
        ),
        AskEvalCase(
            "nl-paint-colour-v2", "nl", EvalCategory.NOTE,
            "Welke verfkleur hebben we in de woonkamer gebruikt?",
            listOf("paint_livingroom"), listOf(has("Zachtgroen"), has("6012"))
        ),
        AskEvalCase(
            "en-boiler-service-v2", "en", EvalCategory.NOTE,
            "Who services our boiler and what's their number?",
            listOf("boiler_service"), listOf(has("Kok"), has("7654321", "765 43 21"))
        ),
        AskEvalCase(
            "nl-kale-amount", "nl", EvalCategory.NOTE,
            "Hoeveel boerenkool heb ik nodig voor stamppot?",
            listOf("stamppot_recipe"), listOf(has("500"))
        ),
        AskEvalCase(
            "en-marieke-book", "en", EvalCategory.NAME,
            "Which book did Marieke recommend?",
            listOf("book_tip"), listOf(has("Het smelt"))
        ),
        AskEvalCase(
            "en-pasteis-lisbon", "en", EvalCategory.NAME,
            "Where should I get pasteis de nata in Lisbon?",
            listOf("lisbon_tips"), listOf(has("Manteigaria"))
        ),
        AskEvalCase(
            "nl-insurance-number-v2", "nl", EvalCategory.NOTE,
            "Wat is mijn polisnummer van de reisverzekering?",
            listOf("travel_insurance"), listOf(has("4402-318-77", "440231877"))
        ),
        AskEvalCase(
            "nl-marieke-phone", "nl", EvalCategory.NAME,
            "Wat is het nieuwe nummer van Marieke?",
            listOf("partner_phone"), listOf(has("12345678"))
        ),
        AskEvalCase(
            "en-postgres-owner-lotte", "en", EvalCategory.PHOTO,
            "Who owns the Postgres migration?",
            listOf("whiteboard_sprint"), listOf(has("Lotte"))
        ),
        AskEvalCase(
            "nl-bike-frame-v2", "nl", EvalCategory.PHOTO,
            "Wat is het framenummer van mijn fiets?",
            listOf("bike_frame"), listOf(has("771305"))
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
            listOf("parking_office"), listOf(has("P3"), has("P3 F", "P3-F", "P3, F", "rij F", "row F"))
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
            "nl-called-yesterday-lotte", "nl", EvalCategory.RELATIVE_DATE,
            "Wie heb ik gisteren gebeld?",
            listOf("christmas_dinner"), listOf(has("Lotte"))
        ),
        AskEvalCase(
            "en-amsterdam-last-weekend", "en", EvalCategory.RELATIVE_DATE,
            "What did I do in Amsterdam last weekend?",
            listOf("amsterdam_market"), listOf(has("kerstmarkt", "christmas market"))
        ),
        AskEvalCase(
            "en-on-5-december", "en", EvalCategory.RELATIVE_DATE,
            "What did I do on 5 December?",
            listOf("ah_dec05", "stamppot_recipe"), listOf(has("Albert Heijn", "AH", "stamppot"))
        ),
        AskEvalCase(
            "nl-last-saturday", "nl", EvalCategory.RELATIVE_DATE,
            "Wat heb ik afgelopen zaterdag gedaan?",
            listOf("amsterdam_market", "shell_rijswijk"), listOf(has("kerstmarkt", "getankt", "Shell"))
        ),

        // ── Places (for the nearby ranking change) ───────────────────────────────
        AskEvalCase(
            "nl-photos-scheveningen", "nl", EvalCategory.PLACE,
            "Welke foto's heb ik in Scheveningen gemaakt?",
            listOf("scheveningen_sunset", "scheveningen_fish"), listOf(has("kibbeling", "simonis", "zonsondergang", "sunset", "pier"))
        ),
        AskEvalCase(
            "nl-walk-near-den-haag", "nl", EvalCategory.PLACE,
            "Waar heb ik gewandeld in de buurt van Den Haag?",
            listOf("dunes_walk"), listOf(has("Meijendel", "duin", "dune"))
        ),
        AskEvalCase(
            "nl-fuel-near-den-haag", "nl", EvalCategory.PLACE,
            "Waar heb ik getankt bij Den Haag?",
            listOf("shell_rijswijk"), listOf(has("Shell"), has("Rijswijk"))
        ),
        AskEvalCase(
            "en-rotterdam-what", "en", EvalCategory.PLACE,
            "What did I see in Rotterdam?",
            listOf("rotterdam_depot"), listOf(has("Depot", "Boijmans"))
        ),
        AskEvalCase(
            "en-near-lisbon-v2", "en", EvalCategory.PLACE,
            "What did I save near Lisbon?",
            listOf("lisbon_tram", "lisbon_tips", "klm_lisbon"), listOf(has("tram", "Manteigaria", "KL1695"))
        ),
        AskEvalCase(
            "en-lunch-near-office-v2", "en", EvalCategory.PLACE,
            "Where did we have lunch near the office?",
            listOf("office_lunch"), listOf(has("Broodje Mario", "Mario"))
        ),
        AskEvalCase(
            "nl-bathroom-quote-den-haag", "nl", EvalCategory.PLACE,
            "Wat kostte de offerte voor de badkamer in Den Haag?",
            listOf("tiler_quote"), listOf(has("2.840", "2840", "2 840"))
        ),
        AskEvalCase(
            "nl-market-den-haag", "nl", EvalCategory.PLACE,
            "Wat heb ik op de markt in Den Haag gekocht?",
            listOf("haagse_market"), listOf(has("stroopwafel"))
        ),

        // ── Follow-ups ───────────────────────────────────────────────────────────
        AskEvalCase(
            "nl-volker-where-followup", "nl", EvalCategory.FOLLOW_UP,
            "En waar is dat?",
            listOf("volker_ticket"), listOf(has("Ziggo Dome")),
            history = listOf("Wanneer gaan we naar Volker?")
        ),
        AskEvalCase(
            "en-dishwasher-model-followup-v2", "en", EvalCategory.FOLLOW_UP,
            "Which model is it?",
            listOf("coolblue_dishwasher"), listOf(has("SX74HY21CE")),
            history = listOf("When did we buy the dishwasher?")
        ),
        AskEvalCase(
            "nl-kees-house-followup", "nl", EvalCategory.FOLLOW_UP,
            "Op welk nummer woont hij?",
            listOf("ladder_neighbour"), listOf(has("9"), not("14")),
            history = listOf("Wie heeft mijn ladder?")
        ),
        AskEvalCase(
            "nl-ah-december-followup", "nl", EvalCategory.FOLLOW_UP,
            "En in december?",
            listOf("ah_dec05", "ah_dec16"), listOf(has("46,07", "46.07"), not("31,10", "77,17", "77.17")),
            history = listOf("Hoeveel heb ik in november bij Albert Heijn uitgegeven?")
        ),
        AskEvalCase(
            "nl-next-week-followup", "nl", EvalCategory.FOLLOW_UP,
            "En volgende week?",
            listOf("ns_ticket", "christmas_dinner"), listOf(has("trein", "Amsterdam", "NS"), has("kerstdiner", "kerst", "Lotte")),
            history = listOf("Wat staat er deze week op de planning?")
        ),

        // ── Answer style: every moment of a note, in order, addressed to the user ──
        AskEvalCase(
            "nl-haarlem-what-did-we-do", "nl", EvalCategory.ANSWER_STYLE,
            "Wat hebben we allemaal gedaan op het dagje Haarlem?",
            listOf("haarlem_day"),
            listOf(has("Teylers"), has("Jopen"), has("theater", "voorstelling"), notFirstPersonNl)
        ),
        AskEvalCase(
            "nl-haarlem-lunch-where", "nl", EvalCategory.ANSWER_STYLE,
            "Wat hebben we gegeten in Haarlem?",
            listOf("haarlem_day"),
            listOf(has("bitterbal", "pulled pork"), has("Jopen"), notFirstPersonNl)
        ),
        AskEvalCase(
            "nl-haarlem-eat-followup", "nl", EvalCategory.ANSWER_STYLE,
            "En gegeten?",
            listOf("haarlem_day"),
            listOf(has("bitterbal", "pulled pork"), has("Jopen"), not("tijdens de voorstelling", "in het theater gegeten"), notFirstPersonNl),
            history = listOf("Wat hebben we gedaan in Haarlem met Sander?")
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
            emptyList(), listOf(SaysNotFound, not("088-7654321", "06-12345678"))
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
            "en-this-weekend-agenda-v2", "en", EvalCategory.EVENT,
            "What's coming up this weekend?",
            listOf("paard_ticket"), listOf(has("Meijer"))
        ),
        AskEvalCase(
            "nl-next-week-agenda-v2", "nl", EvalCategory.EVENT,
            "Welke afspraken heb ik volgende week?",
            listOf("ns_ticket", "christmas_dinner"), listOf(has("trein", "Amsterdam", "NS"), has("kerstdiner", "kerst", "Lotte"))
        ),
        AskEvalCase(
            "nl-saved-yesterday-v2", "nl", EvalCategory.RELATIVE_DATE,
            "Wat heb ik gisteren opgeslagen?",
            listOf("christmas_dinner", "parking_office"), listOf(has("kerstdiner", "Lotte"), has("P3", "parkeren", "Bio Science Park"))
        ),
        AskEvalCase(
            "en-car-insurance-policy-missing", "en", EvalCategory.NOT_IN_VAULT,
            "What is my car insurance policy number?",
            emptyList(), listOf(SaysNotFound, not("4402-318-77", "[MEM·"))
        ),

        // ── Answer in a linked memory (ADR 0028) ─────────────────────────────────
        AskEvalCase(
            "en-lisbon-flight-cancel-linked", "en", EvalCategory.LINKED,
            "If we cancel the Lisbon flight, are we insured and with whom?",
            listOf("travel_insurance"), listOf(has("Unigarant"))
        ),
        AskEvalCase(
            "nl-kerstdiner-shopping-linked", "nl", EvalCategory.LINKED,
            "Wat moet ik in huis halen voor het kerstdiner met Lotte?",
            listOf("stamppot_recipe"), listOf(has("aardappel"), has("boerenkool"), has("rookworst"))
        ),
        AskEvalCase(
            "en-fuik-party-number-linked", "en", EvalCategory.LINKED,
            "Which number do I call about the party at Café De Fuik?",
            listOf("partner_phone"), listOf(has("06-12345678", "0612345678", "06 12345678"))
        )
    )
}
