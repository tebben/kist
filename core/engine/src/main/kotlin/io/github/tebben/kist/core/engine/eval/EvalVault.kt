package io.github.tebben.kist.core.engine.eval

import io.github.tebben.kist.core.engine.ReceiptFactExtractor
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * The fixed vault the Ask eval runs against: about 50 memories in mixed Dutch and English (receipts, tickets,
 * appointments, notes, photo captions, places), written the way the enrichment pipeline would have stored them.
 *
 * Everything is pinned to [TODAY] / [NOW], so "gisteren", "last weekend" and "deze maand" mean the same thing on
 * every run and two runs can be compared. On the phone it is loaded into its own database (`kist_eval.db`), never
 * into the user's vault. Locations are real coordinates: places get their names from the bundled offline index on
 * the phone, the same way a captured photo would.
 */
object EvalVault {

    /** Friday 2026-12-18, 20:15: the "now" every question is asked at. */
    val TODAY: LocalDate = LocalDate.of(2026, 12, 18)
    val NOW: LocalTime = LocalTime.of(20, 15)

    enum class Space(val code: String, val title: String, val description: String, val colorHex: Long) {
        INBOX("INBOX", "Inbox", "", 0xFF8A8A8A),
        WORK("WORK", "Work", "Projects, meetings & colleagues", 0xFF6B7CFF),
        HOME("HOME", "Home", "House, maintenance & recipes", 0xFF36B37E),
        FINANCE("FINANCE", "Finance", "Receipts, invoices & warranties", 0xFFE6A23C),
        TRAVEL("TRAVEL", "Travel", "Tickets, trips & places", 0xFF4AA8FF)
    }

    data class Spot(val latitude: Double, val longitude: Double, val town: String)

    data class KnownPlace(val name: String, val spot: Spot, val radiusMeters: Int)

    data class Memory(
        /** Stable name used by the questions; the database id changes with insert order. */
        val key: String,
        val captured: LocalDateTime,
        val kind: MemoryKind,
        val text: String,
        val mediaType: MediaType? = null,
        val space: Space = Space.INBOX,
        val fileName: String? = null,
        val ocrText: String? = null,
        /** The AI caption or summary as the enrichment would have written it. */
        val summary: String? = null,
        val tags: List<String> = emptyList(),
        val eventDates: List<EventDate> = emptyList(),
        val spot: Spot? = null
    ) {
        /** What enrichment stores for a receipt (store · total · date); `null` for everything else. */
        val structuredFacts: String?
            get() = if (mediaType == MediaType.RECEIPT && ocrText != null) {
                ReceiptFactExtractor.buildReceiptStructuredFacts(ocrText, captured.toLocalDate().toString())
            } else {
                null
            }
    }

    // Real coordinates; [Spot.town] is the name the bundled GeoNames index gives them (checked in AskEvalSetTest).
    // Those names are part of what the place questions test: Den Haag is "The Hague", the Museumplein is
    // "Leidsebuurt-Noordoost" rather than Amsterdam, central Lisbon is "Baixa", and the Meijendel dunes are "De Kieviet".
    val DEN_HAAG = Spot(52.0760, 4.3080, "The Hague")
    val HOME_SPOT = Spot(52.0790, 4.3000, "The Hague")
    val HAAGSE_MARKT = Spot(52.0640, 4.2990, "The Hague")
    val RIJSWIJK = Spot(52.0300, 4.3300, "Rijswijk")
    val MEIJENDEL = Spot(52.1310, 4.3480, "De Kieviet")
    val YPENBURG = Spot(52.0420, 4.3700, "Ypenburg")
    val LEIDEN = Spot(52.1590, 4.4920, "Leiden")
    val OFFICE_SPOT = Spot(52.1660, 4.4810, "Leiden")
    val BIO_SCIENCE_PARK = Spot(52.1680, 4.4720, "Oegstgeest")
    val AMSTERDAM = Spot(52.3580, 4.8810, "Leidsebuurt-Noordoost")
    val SCHEVENINGEN = Spot(52.1149, 4.2789, "Scheveningen")
    val MAASTRICHT = Spot(50.8489, 5.6880, "Maastricht")
    val ROTTERDAM = Spot(51.9225, 4.4792, "Rotterdam")
    val NIJMEGEN = Spot(51.8450, 5.8640, "Nijmegen")
    val HAARLEM = Spot(52.3810, 4.6370, "Haarlem")
    val LISBON = Spot(38.7139, -9.1394, "Baixa")

    val knownPlaces: List<KnownPlace> = listOf(
        KnownPlace("Home", HOME_SPOT, 150),
        KnownPlace("Office", OFFICE_SPOT, 200)
    )

    private fun at(date: String, time: String): LocalDateTime = LocalDateTime.of(LocalDate.parse(date), LocalTime.parse(time))
    private fun event(token: String): EventDate =
        if ('T' in token) EventDate(LocalDate.parse(token.substringBefore('T')), LocalTime.parse(token.substringAfter('T')))
        else EventDate(LocalDate.parse(token))

    val memories: List<Memory> = listOf(
        // ── Receipts ─────────────────────────────────────────────────────────────
        Memory(
            key = "ah_nov21", captured = at("2026-11-21", "10:40"), kind = MemoryKind.IMAGE, mediaType = MediaType.RECEIPT,
            space = Space.FINANCE, text = "Boodschappen",
            ocrText = "ALBERT HEIJN\nWinkel 1453 's-Gravenhage\nPINDAKAAS 3,19\nKIPFILET 7,49\nKOFFIEBONEN 9,99\nWASMIDDEL 10,43\nTOTAAL 31,10\nPIN 31,10\n21-11-2026",
            summary = "Albert Heijn receipt: peanut butter, chicken, coffee beans and detergent.",
            tags = listOf("#bon", "#boodschappen", "#albert-heijn"), spot = DEN_HAAG
        ),
        Memory(
            key = "ah_dec05", captured = at("2026-12-05", "11:20"), kind = MemoryKind.IMAGE, mediaType = MediaType.RECEIPT,
            space = Space.FINANCE, text = "Boodschappen voor stamppot zaterdag",
            ocrText = "ALBERT HEIJN\nWinkel 1453 's-Gravenhage\nBOERENKOOL 2,49\nROOKWORST 3,29\nAARDAPPELEN 3,99\nKAAS JONG BELEGEN 8,79\nWIJN 8,89\nTOTAAL 27,45\nPIN 27,45\n05-12-2026",
            summary = "Albert Heijn receipt with kale, smoked sausage, potatoes, cheese and wine.",
            tags = listOf("#bon", "#boodschappen", "#albert-heijn"), spot = DEN_HAAG
        ),
        Memory(
            key = "ah_dec16", captured = at("2026-12-16", "18:05"), kind = MemoryKind.IMAGE, mediaType = MediaType.RECEIPT,
            space = Space.FINANCE, text = "Snel wat boodschappen na werk",
            ocrText = "ALBERT HEIJN\nWinkel 1453 's-Gravenhage\nHAVERMELK 2,19\nZUURDESEMBROOD 3,95\nEIEREN 3,49\nTOMATEN 2,29\nPASTA 1,89\nKERSTSTOL 4,81\nTOTAAL 18,62\nPIN 18,62\n16-12-2026",
            summary = "Albert Heijn receipt: oat milk, sourdough, eggs, tomatoes, pasta and a Christmas stollen.",
            tags = listOf("#bon", "#boodschappen", "#albert-heijn"), spot = DEN_HAAG
        ),
        Memory(
            key = "lidl_dec10", captured = at("2026-12-10", "17:30"), kind = MemoryKind.IMAGE, mediaType = MediaType.RECEIPT,
            space = Space.FINANCE, text = "Kerstverlichting voor het balkon",
            ocrText = "LIDL\nHaarlemmerstraat Leiden\nLED LICHTSNOER 9,99\nAA BATTERIJEN 8ST 4,49\nTOTAAL 14,48\nBETAALD PIN 14,48\n10.12.2026",
            summary = "Lidl receipt for an LED light string and AA batteries.",
            tags = listOf("#bon", "#lidl", "#kerst"), spot = LEIDEN
        ),
        Memory(
            key = "gamma_nov28", captured = at("2026-11-28", "14:12"), kind = MemoryKind.IMAGE, mediaType = MediaType.RECEIPT,
            space = Space.HOME, text = "Schroeven en pluggen voor de plank in de schuur",
            ocrText = "GAMMA Ypenburg\nSPAX SCHROEF 4X40 6,49\nPLUGGEN 6MM 3,29\nTOTAAL 9,78\nPIN 9,78\n28-11-2026",
            summary = "GAMMA receipt for screws and wall plugs.",
            tags = listOf("#bon", "#gamma", "#klussen"), spot = YPENBURG
        ),
        Memory(
            key = "shell_rijswijk", captured = at("2026-12-12", "09:05"), kind = MemoryKind.IMAGE, mediaType = MediaType.RECEIPT,
            space = Space.FINANCE, text = "Getankt",
            ocrText = "SHELL Rijswijk A4\nEURO95 38,21 L\nPRIJS/L 1,990\nTOTAAL 76,04\nPIN 76,04\n12-12-2026",
            summary = "Shell fuel receipt: 38 litres of Euro95.",
            tags = listOf("#bon", "#tanken", "#auto"), spot = RIJSWIJK
        ),
        Memory(
            key = "maastricht_dinner", captured = at("2026-11-07", "21:40"), kind = MemoryKind.IMAGE, mediaType = MediaType.RECEIPT,
            space = Space.TRAVEL, text = "Diner met Lotte, zuurvlees was top",
            ocrText = "Brasserie De Kromme Steeg\nKleine Gracht 9 Maastricht\n2x ZUURVLEES 39,00\n2x BIER 11,00\nVLAAI 2x 13,00\nKOFFIE 2x 7,00\nTOTAAL 78,50\n07-11-2026",
            summary = "Restaurant bill from Brasserie De Kromme Steeg in Maastricht: two zuurvlees, beer, vlaai and coffee.",
            tags = listOf("#bon", "#uiteten", "#maastricht"), spot = MAASTRICHT
        ),
        Memory(
            key = "coolblue_dishwasher", captured = at("2026-03-14", "14:30"), kind = MemoryKind.FILE, mediaType = MediaType.RECEIPT,
            space = Space.FINANCE, text = "Factuur nieuwe vaatwasser", fileName = "Coolblue-factuur-2026-205516.pdf",
            ocrText = "Coolblue B.V.\nFactuur 2026-205516\nAEG SX74HY21CE vaatwasser 1 x € 649,00\nBezorging en installatie € 0,00\nTotaal € 649,00\nFactuurdatum 14-03-2026\nGarantie: 2 jaar",
            summary = "Coolblue invoice for a AEG SX74HY21CE dishwasher, delivered and installed.",
            tags = listOf("#factuur", "#vaatwasser", "#garantie")
        ),
        Memory(
            key = "bol_headphones", captured = at("2026-10-02", "21:15"), kind = MemoryKind.FILE, mediaType = MediaType.RECEIPT,
            space = Space.FINANCE, text = "Nieuwe koptelefoon, 2 jaar garantie", fileName = "bol-bestelling-7350218.pdf",
            ocrText = "bol.com\nBestelling 7350218\nBose QuietComfort 45 zwart € 279,00\nTotaal € 279,00\nBesteldatum 02-10-2026",
            summary = "bol.com order for Bose QuietComfort 45 noise cancelling headphones.",
            tags = listOf("#factuur", "#koptelefoon", "#garantie")
        ),

        // ── Tickets ──────────────────────────────────────────────────────────────
        Memory(
            key = "volker_ticket", captured = at("2026-09-02", "12:03"), kind = MemoryKind.FILE, mediaType = MediaType.TICKET,
            space = Space.TRAVEL, text = "Kaartjes Völker met Marieke!", fileName = "Ticketmaster-VOLKER-Ziggo-Dome.pdf",
            ocrText = "Ticketmaster\nVÖLKER - Live in Ziggo Dome\nZa 20 feb 2027 20:00\nZiggo Dome, De Passage 100, Amsterdam\n2x Staanplaats € 59,50",
            summary = "E-ticket for two standing places at the Völker concert in the Ziggo Dome, Amsterdam.",
            tags = listOf("#ticket", "#concert", "#volker"), eventDates = listOf(event("2027-02-20T20:00"))
        ),
        Memory(
            key = "paard_ticket", captured = at("2026-12-11", "12:18"), kind = MemoryKind.FILE, mediaType = MediaType.TICKET,
            space = Space.TRAVEL, text = "Concert Lucas Meijer in Paard, goeie reden om de kerstborrel te skippen",
            fileName = "Stager-Tickets-Paard-Lucas-Meijer.pdf",
            ocrText = "Paard\nLucas Meijer Live\nZo 20 dec 2026 Aanvang 20:00\nPrijs € 24,50\nPrinsegracht 12, 's-Gravenhage",
            summary = "E-ticket for Lucas Meijer live at Paard in Den Haag.",
            tags = listOf("#ticket", "#concert", "#paard"), eventDates = listOf(event("2026-12-20T20:00"))
        ),
        Memory(
            key = "nijmegen_concert", captured = at("2026-04-11", "22:31"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.TRAVEL, text = "De Vlinders in Doornroosje, wat een concert",
            summary = "Photo of a band on stage under blue lights in a packed concert hall.",
            tags = listOf("#concert", "#doornroosje"), spot = NIJMEGEN
        ),
        Memory(
            key = "ns_ticket", captured = at("2026-12-15", "20:44"), kind = MemoryKind.FILE, mediaType = MediaType.TICKET,
            space = Space.TRAVEL, text = "Trein naar Amsterdam voor de klantdag", fileName = "NS-e-ticket-22122026.pdf",
            ocrText = "NS e-ticket\nEnkele reis Den Haag Centraal → Amsterdam Centraal\nDi 22 dec 2026\nVertrek 08:14 spoor 3\n2e klas € 19,80",
            summary = "NS train e-ticket from Den Haag Centraal to Amsterdam Centraal.",
            tags = listOf("#ticket", "#trein", "#ns"), eventDates = listOf(event("2026-12-22T08:14"))
        ),
        Memory(
            key = "klm_lisbon", captured = at("2026-11-30", "22:10"), kind = MemoryKind.FILE, mediaType = MediaType.TICKET,
            space = Space.TRAVEL, text = "Vlucht Lissabon geboekt", fileName = "KLM-booking-ZP4KW9.pdf",
            ocrText = "KLM Royal Dutch Airlines\nBooking code ZP4KW9\nKL1695 Amsterdam (AMS) → Lisbon (LIS)\nFri 12 Mar 2027 07:10 - 09:10\nPassengers: 2",
            summary = "KLM booking confirmation for flight KL1695 from Amsterdam to Lisbon for two passengers.",
            tags = listOf("#ticket", "#vlucht", "#lissabon"), eventDates = listOf(event("2027-03-12T07:10"))
        ),
        Memory(
            key = "museum_ticket", captured = at("2026-10-19", "19:20"), kind = MemoryKind.FILE, mediaType = MediaType.TICKET,
            space = Space.TRAVEL, text = "Mauritshuis met oma", fileName = "Mauritshuis-tickets.pdf",
            ocrText = "Mauritshuis Den Haag\nToegangsbewijs 2 volwassenen\nZaterdag 24 oktober 2026 tijdslot 11:00\nPlein 29",
            summary = "Two adult entry tickets for the Mauritshuis in Den Haag.",
            tags = listOf("#ticket", "#museum"), eventDates = listOf(event("2026-10-24T11:00"))
        ),

        // ── Appointments and plans ───────────────────────────────────────────────
        Memory(
            key = "dentist_jan", captured = at("2026-12-08", "08:52"), kind = MemoryKind.FACT, space = Space.HOME,
            text = "Tandarts afspraak verzet naar do 7 jan om 09:30, Tandartspraktijk Duinzicht",
            tags = listOf("#afspraak", "#tandarts"), eventDates = listOf(event("2027-01-07T09:30"))
        ),
        Memory(
            key = "dentist_june", captured = at("2026-06-12", "10:15"), kind = MemoryKind.FACT, space = Space.HOME,
            text = "Tandarts controle: geen gaatjes! Volgende keer over een half jaar",
            tags = listOf("#tandarts")
        ),
        Memory(
            key = "apk_car", captured = at("2026-12-01", "19:02"), kind = MemoryKind.FACT, space = Space.HOME,
            text = "APK van de Yaris verloopt op 26-02-2027, afspraak maken bij Garage Hoek",
            tags = listOf("#auto", "#apk"), eventDates = listOf(event("2027-02-26"))
        ),
        Memory(
            key = "partner_party", captured = at("2026-12-14", "13:26"), kind = MemoryKind.FACT,
            text = "Marieke geeft een feestje voor haar 40e op za 16 jan in Café De Fuik. Cadeau-idee: boek van Hella Haasse",
            tags = listOf("#verjaardag", "#marieke"), eventDates = listOf(event("2027-01-16"))
        ),
        Memory(
            key = "partner_birthdate", captured = at("2025-03-02", "21:00"), kind = MemoryKind.FACT,
            text = "Marieke is geboren op 1987-01-16",
            tags = listOf("#verjaardag", "#marieke")
        ),
        Memory(
            key = "partner_phone", captured = at("2026-11-19", "16:47"), kind = MemoryKind.FACT,
            text = "Marieke heeft een nieuw nummer: 06-12345678",
            tags = listOf("#contact", "#marieke")
        ),
        Memory(
            key = "accountant_call", captured = at("2026-12-15", "11:30"), kind = MemoryKind.FACT, space = Space.WORK,
            text = "Call met accountant Sander Visser over de BTW-aangifte Q4, ma 25 jan 10:00",
            tags = listOf("#btw", "#accountant"), eventDates = listOf(event("2027-01-25T10:00"))
        ),
        Memory(
            key = "christmas_dinner", captured = at("2026-12-17", "19:40"), kind = MemoryKind.FACT,
            text = "Lotte gebeld: kerstdiner bij ons op 25 december, zij neemt het toetje mee",
            tags = listOf("#kerst", "#lotte"), eventDates = listOf(event("2026-12-25"))
        ),
        Memory(
            key = "office_party", captured = at("2026-12-02", "09:30"), kind = MemoryKind.FACT, space = Space.WORK,
            text = "Kerstborrel op kantoor vrijdag 18 december vanaf 17:00, iedereen neemt een cadeautje van max 10 euro mee",
            tags = listOf("#kantoor", "#kerst"), eventDates = listOf(event("2026-12-18T17:00"))
        ),

        // ── Notes ────────────────────────────────────────────────────────────────
        Memory(
            key = "wifi_guest", captured = at("2026-09-14", "15:03"), kind = MemoryKind.FACT, space = Space.HOME,
            text = "Wifi voor gasten: netwerk KistGast, wachtwoord zonnebloem-42",
            tags = listOf("#wifi", "#thuis")
        ),
        Memory(
            key = "ladder_neighbour", captured = at("2026-11-15", "10:05"), kind = MemoryKind.FACT, space = Space.HOME,
            text = "Ladder uitgeleend aan buurman Kees (nummer 9), terugvragen voor de kerst",
            tags = listOf("#uitgeleend", "#kees")
        ),
        Memory(
            key = "friend_ardeche", captured = at("2026-08-20", "22:14"), kind = MemoryKind.FACT, space = Space.TRAVEL,
            text = "Bram tipte camping La Plage in de Ardèche, vlak bij Vallon-Pont-d'Arc. Kano huren bij Kayak Rivière",
            tags = listOf("#vakantie", "#tip", "#frankrijk")
        ),
        Memory(
            key = "paint_livingroom", captured = at("2026-06-10", "16:20"), kind = MemoryKind.FACT, space = Space.HOME,
            text = "Verf woonkamer: Histor Perfect Finish kleur Zachtgroen 6012, mat, 2,5 liter voor de muur achter de bank",
            tags = listOf("#verf", "#woonkamer", "#klussen")
        ),
        Memory(
            key = "boiler_service", captured = at("2026-04-12", "13:00"), kind = MemoryKind.FACT, space = Space.HOME,
            text = "CV-ketel Remeha Avanta 28c. Onderhoud door Installatiebedrijf Kok, servicenummer 088-7654321. Laatste beurt 2026-04-12",
            tags = listOf("#cv-ketel", "#onderhoud")
        ),
        Memory(
            key = "stamppot_recipe", captured = at("2026-12-05", "17:45"), kind = MemoryKind.FACT, mediaType = MediaType.RECIPE,
            space = Space.HOME,
            text = "Boerenkoolstamppot (4 personen)\n- 1 kg kruimige aardappels\n- 500 g boerenkool\n- 1 rookworst\n- scheut warme melk\n- klont boter\n- mosterd naar smaak",
            tags = listOf("#recept", "#stamppot")
        ),
        Memory(
            key = "book_tip", captured = at("2026-07-04", "11:11"), kind = MemoryKind.FACT,
            text = "Boekentip van Marieke: Joe Speedboot van Tommy Wieringa",
            tags = listOf("#boek", "#tip", "#marieke")
        ),
        Memory(
            key = "lisbon_tips", captured = at("2026-12-02", "20:30"), kind = MemoryKind.FACT, space = Space.TRAVEL,
            text = "Tips Lissabon van Lotte: pastéis de nata bij Manteigaria, tram 28 vroeg pakken, uitzicht bij Miradouro da Senhora do Monte",
            tags = listOf("#lissabon", "#tip", "#lotte")
        ),
        Memory(
            key = "travel_insurance", captured = at("2026-11-30", "22:25"), kind = MemoryKind.FACT, space = Space.FINANCE,
            text = "Reisverzekering via Unigarant, polisnummer 4402-318-77, werelddekking, inclusief annulering",
            tags = listOf("#verzekering", "#reizen")
        ),
        Memory(
            key = "bolts_todo", captured = at("2026-12-18", "09:12"), kind = MemoryKind.FACT, space = Space.HOME,
            text = "Bestellen: M6 RVS bouten voor de fietsendrager",
            tags = listOf("#todo", "#fiets")
        ),
        Memory(
            key = "retro_notes", captured = at("2026-12-10", "15:45"), kind = MemoryKind.FACT, space = Space.WORK,
            text = "Retro: we stoppen met deployen op vrijdag. Sander regelt feature flags, Lotte kijkt naar de flaky tests",
            tags = listOf("#retro", "#werk")
        ),
        Memory(
            key = "energy_refund", captured = at("2026-11-03", "08:40"), kind = MemoryKind.IMAGE, mediaType = MediaType.SCREENSHOT,
            space = Space.FINANCE, text = "Jaarafrekening energie",
            ocrText = "Vattenfall\nJaarafrekening 2025-2026\nU krijgt terug: € 184,60\nNieuw termijnbedrag: € 132 per maand",
            summary = "Screenshot of the Vattenfall annual energy bill showing a refund and a new monthly payment.",
            tags = listOf("#energie", "#vattenfall")
        ),
        Memory(
            key = "ah_bonus_note", captured = at("2026-12-07", "08:05"), kind = MemoryKind.FACT,
            text = "Albert Heijn bonus deze week: 2e halve prijs op koffiebonen",
            tags = listOf("#albert-heijn", "#aanbieding")
        ),

        // ── Photos with captions and places ─────────────────────────────────────
        Memory(
            key = "bike_frame", captured = at("2026-05-03", "14:50"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.HOME, text = "Framenummer fiets",
            ocrText = "BTV771305K",
            summary = "Close-up of a stamped bicycle frame number under the bottom bracket of a Batavus bike.",
            tags = listOf("#fiets", "#framenummer"), spot = HOME_SPOT
        ),
        Memory(
            key = "parking_office", captured = at("2026-12-17", "08:31"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.WORK, text = "Geparkeerd: P3 rij F",
            summary = "Photo of a parking garage pillar marked P3 F in the Bio Science Park garage.",
            tags = listOf("#parkeren"), spot = BIO_SCIENCE_PARK
        ),
        Memory(
            key = "scheveningen_sunset", captured = at("2026-08-09", "21:12"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.TRAVEL, text = "",
            summary = "Sunset over the pier with the Ferris wheel, people walking on the beach.",
            tags = listOf("#strand", "#zonsondergang"), spot = SCHEVENINGEN
        ),
        Memory(
            key = "scheveningen_fish", captured = at("2026-08-09", "18:40"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.TRAVEL, text = "Kibbeling bij Simonis op de boulevard",
            summary = "A paper tray of fried fish with garlic sauce on a table near the beach.",
            tags = listOf("#eten", "#strand"), spot = SCHEVENINGEN
        ),
        Memory(
            key = "whiteboard_sprint", captured = at("2026-12-09", "16:05"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.WORK, text = "Sprint planning",
            ocrText = "Migratie naar Postgres 17 - eind januari - owner: Lotte\nNieuwe login flow - Sander",
            summary = "Whiteboard with the sprint plan: Postgres 17 migration owned by Lotte, new login flow by Sander.",
            tags = listOf("#werk", "#planning"), spot = OFFICE_SPOT
        ),
        Memory(
            key = "tiler_quote", captured = at("2026-11-25", "12:40"), kind = MemoryKind.FILE, mediaType = MediaType.DOCUMENT,
            space = Space.HOME, text = "Offerte tegelzetter badkamer", fileName = "Offerte-Tegelwerken-Van-Leeuwen.pdf",
            ocrText = "Tegelwerken Van Leeuwen\nFahrenheitstraat 220, 's-Gravenhage\nOfferte badkamer vloer en wand 12 m²\nTotaal incl. btw € 2.840,00\nGeldig tot 15-01-2027",
            summary = "Quote from Tegelwerken Van Leeuwen in Den Haag to tile the bathroom floor and walls.",
            tags = listOf("#offerte", "#badkamer", "#verbouwing")
        ),
        Memory(
            key = "lisbon_tram", captured = at("2025-05-18", "10:22"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.TRAVEL, text = "Tram 28 in Alfama",
            summary = "A yellow vintage tram on a steep narrow street with tiled houses.",
            tags = listOf("#lissabon", "#tram"), spot = LISBON
        ),
        Memory(
            key = "office_lunch", captured = at("2026-12-04", "12:35"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.WORK, text = "Lunch met het team bij Broodje Mario",
            summary = "Four people eating sandwiches at a long table in a busy lunch room.",
            tags = listOf("#lunch", "#team"), spot = LEIDEN
        ),
        Memory(
            key = "rotterdam_depot", captured = at("2026-10-24", "15:18"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.TRAVEL, text = "Depot Boijmans, uitzicht vanaf het dak over Rotterdam",
            summary = "A mirrored round building with a rooftop garden and the city skyline behind it.",
            tags = listOf("#museum", "#rotterdam"), spot = ROTTERDAM
        ),
        Memory(
            key = "dunes_walk", captured = at("2026-11-29", "11:02"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.TRAVEL, text = "Wandeling met Lotte, duinen van Meijendel in de mist",
            summary = "Misty dunes with a sandy path and a few pine trees.",
            tags = listOf("#wandelen", "#natuur"), spot = MEIJENDEL
        ),
        Memory(
            key = "monstera", captured = at("2026-12-13", "10:30"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.HOME, text = "Monstera heeft een nieuw blad! Water geven elke 10 dagen",
            summary = "A monstera plant with a new unfurling leaf next to a window.",
            tags = listOf("#plant", "#thuis"), spot = HOME_SPOT
        ),
        Memory(
            key = "amsterdam_market", captured = at("2026-12-12", "16:20"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.TRAVEL, text = "Kerstmarkt op het Museumplein met Marieke, glühwein",
            summary = "Christmas market stalls with string lights and an ice rink at dusk.",
            tags = listOf("#kerstmarkt", "#marieke"), spot = AMSTERDAM
        ),
        Memory(
            key = "haagse_market", captured = at("2026-11-14", "13:10"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.TRAVEL, text = "Haagse Markt, verse stroopwafels",
            summary = "Long rows of market stalls under awnings, a stroopwafel stand in front.",
            tags = listOf("#markt", "#eten"), spot = HAAGSE_MARKT
        ),

        // ── Notes with several moments (complete answers, order of events) ────────
        Memory(
            key = "haarlem_day", captured = at("2026-11-07", "23:40"), kind = MemoryKind.FACT, space = Space.TRAVEL,
            text = "Dagje Haarlem met Sander. 's Ochtends naar het Teylers Museum, mooie fossielen. Daarna geluncht bij " +
                "Brouwerij Jopen in de Jopenkerk, we hadden bitterballen en een broodje pulled pork. 's Avonds naar een " +
                "voorstelling in de Stadsschouwburg Haarlem, eerste helft wat traag maar het slot was sterk.",
            summary = "Day trip to Haarlem with a museum visit and a theatre show.",
            tags = listOf("#haarlem", "#uitje"), spot = HAARLEM
        ),
        Memory(
            key = "ghent_weekend", captured = at("2026-09-20", "22:15"), kind = MemoryKind.FACT, space = Space.TRAVEL,
            text = "Ghent weekend: we started with a boat tour on the Leie, then climbed the Belfry. Before dinner we " +
                "had beers at Het Waterhuis aan de Bierkant, and dinner itself was stoofvlees at Pakhuis.",
            summary = "Weekend in Ghent with a boat tour and the Belfry.",
            tags = listOf("#gent", "#weekend")
        ),

        // ── Long multi-page document (passage chunking) ──────────────────────────
        Memory(
            key = "solar_warranty", captured = at("2026-08-15", "11:10"), kind = MemoryKind.FILE, mediaType = MediaType.DOCUMENT,
            space = Space.HOME, text = "Garantievoorwaarden zonnepanelen", fileName = "ZonTech-garantie-voorwaarden.pdf",
            ocrText = "ZonTech Energy B.V. - Algemene leverings- en installatievoorwaarden voor zonnepanelen op hellende en platte daken. ".repeat(10) +
                "\n\nMontagevoorschriften en jaarlijks onderhoud van panelen, bekabeling en bevestigingsmateriaal op het dak dienen conform NEN-normen te worden uitgevoerd. ".repeat(7) +
                "\n\nArtikel 7 - Garantie omvormer\nDe fabrieksgarantie op de ZonTech omvormer (modelcode SP-90421) bedraagt 12 jaar vanaf de installatiedatum." +
                "\n\nOverige slotbepalingen, geschillenregeling en privacyverklaring voor Nederlandse klanten.",
            summary = "ZonTech warranty terms PDF for the rooftop solar panel installation.",
            tags = listOf("#document", "#zonnepanelen", "#garantie")
        )
    )

    /** Pairs the user linked by hand (ADR 0028); the `LINKED` questions need the second memory to find the answer. */
    val links: List<Pair<String, String>> = listOf(
        "klm_lisbon" to "travel_insurance",
        "christmas_dinner" to "stamppot_recipe",
        "partner_party" to "partner_phone"
    )

    /**
     * Pairs that belong together, labelled by hand before Kist could suggest links (ADR 0028). [EvalLinks] scores the
     * suggestions against these; the labels are one opinion on a small set, so read the pairs, not only the numbers.
     */
    val related: Set<Set<String>> = setOf(
        setOf("klm_lisbon", "lisbon_tips"), setOf("klm_lisbon", "travel_insurance"), setOf("klm_lisbon", "lisbon_tram"),
        setOf("lisbon_tips", "lisbon_tram"), setOf("ah_dec05", "stamppot_recipe"),
        setOf("partner_party", "partner_birthdate"), setOf("partner_party", "book_tip"), setOf("partner_party", "partner_phone"),
        setOf("scheveningen_sunset", "scheveningen_fish"), setOf("dentist_jan", "dentist_june"),
        setOf("ah_bonus_note", "ah_nov21"), setOf("ah_bonus_note", "ah_dec05"), setOf("ah_bonus_note", "ah_dec16"),
        setOf("retro_notes", "whiteboard_sprint"), setOf("office_party", "paard_ticket")
    )

    /** Memory for [key]; throws on a typo so a broken question fails loudly. */
    fun memory(key: String): Memory = memories.firstOrNull { it.key == key } ?: error("No eval memory '$key'")
}
