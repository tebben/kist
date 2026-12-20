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
    // Those names are part of what the place questions test: Den Bosch is "'s-Hertogenbosch", the Museumplein is
    // "Leidsebuurt-Noordoost" rather than Amsterdam, central Lisbon is "Baixa", and Rosmalen's Gamma is "Molenhoek".
    val DEN_BOSCH = Spot(51.6886, 5.3036, "'s-Hertogenbosch")
    val HOME_SPOT = Spot(51.6978, 5.3037, "'s-Hertogenbosch")
    val VUGHT = Spot(51.6533, 5.2900, "Vught")
    val VUGHTSE_HEIDE = Spot(51.6352, 5.2760, "Vught")
    val ROSMALEN = Spot(51.7160, 5.3650, "Molenhoek")
    val UTRECHT = Spot(52.0894, 5.1100, "Utrecht")
    val OFFICE_SPOT = Spot(52.0907, 5.1214, "Utrecht")
    val JAARBEURS = Spot(52.0880, 5.1060, "Utrecht")
    val AMSTERDAM = Spot(52.3580, 4.8810, "Leidsebuurt-Noordoost")
    val SCHEVENINGEN = Spot(52.1149, 4.2789, "Scheveningen")
    val MAASTRICHT = Spot(50.8489, 5.6880, "Maastricht")
    val EINDHOVEN = Spot(51.4480, 5.4570, "Eindhoven")
    val TILBURG = Spot(51.5600, 5.0910, "Tilburg")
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
            ocrText = "ALBERT HEIJN\nWinkel 1453 's-Hertogenbosch\nPINDAKAAS 3,19\nKIPFILET 7,49\nKOFFIEBONEN 9,99\nWASMIDDEL 10,43\nTOTAAL 31,10\nPIN 31,10\n21-11-2026",
            summary = "Albert Heijn receipt: peanut butter, chicken, coffee beans and detergent.",
            tags = listOf("#bon", "#boodschappen", "#albert-heijn"), spot = DEN_BOSCH
        ),
        Memory(
            key = "ah_dec05", captured = at("2026-12-05", "11:20"), kind = MemoryKind.IMAGE, mediaType = MediaType.RECEIPT,
            space = Space.FINANCE, text = "Boodschappen voor stamppot zaterdag",
            ocrText = "ALBERT HEIJN\nWinkel 1453 's-Hertogenbosch\nBOERENKOOL 2,49\nROOKWORST 3,29\nAARDAPPELEN 3,99\nKAAS JONG BELEGEN 8,79\nWIJN 8,89\nTOTAAL 27,45\nPIN 27,45\n05-12-2026",
            summary = "Albert Heijn receipt with kale, smoked sausage, potatoes, cheese and wine.",
            tags = listOf("#bon", "#boodschappen", "#albert-heijn"), spot = DEN_BOSCH
        ),
        Memory(
            key = "ah_dec16", captured = at("2026-12-16", "18:05"), kind = MemoryKind.IMAGE, mediaType = MediaType.RECEIPT,
            space = Space.FINANCE, text = "Snel wat boodschappen na werk",
            ocrText = "ALBERT HEIJN\nWinkel 1453 's-Hertogenbosch\nHAVERMELK 2,19\nZUURDESEMBROOD 3,95\nEIEREN 3,49\nTOMATEN 2,29\nPASTA 1,89\nKERSTSTOL 4,81\nTOTAAL 18,62\nPIN 18,62\n16-12-2026",
            summary = "Albert Heijn receipt: oat milk, sourdough, eggs, tomatoes, pasta and a Christmas stollen.",
            tags = listOf("#bon", "#boodschappen", "#albert-heijn"), spot = DEN_BOSCH
        ),
        Memory(
            key = "lidl_dec10", captured = at("2026-12-10", "17:30"), kind = MemoryKind.IMAGE, mediaType = MediaType.RECEIPT,
            space = Space.FINANCE, text = "Kerstverlichting voor het balkon",
            ocrText = "LIDL\nVredenburg Utrecht\nLED LICHTSNOER 9,99\nAA BATTERIJEN 8ST 4,49\nTOTAAL 14,48\nBETAALD PIN 14,48\n10.12.2026",
            summary = "Lidl receipt for an LED light string and AA batteries.",
            tags = listOf("#bon", "#lidl", "#kerst"), spot = UTRECHT
        ),
        Memory(
            key = "gamma_nov28", captured = at("2026-11-28", "14:12"), kind = MemoryKind.IMAGE, mediaType = MediaType.RECEIPT,
            space = Space.HOME, text = "Schroeven en pluggen voor de plank in de schuur",
            ocrText = "GAMMA Rosmalen\nSPAX SCHROEF 4X40 6,49\nPLUGGEN 6MM 3,29\nTOTAAL 9,78\nPIN 9,78\n28-11-2026",
            summary = "GAMMA receipt for screws and wall plugs.",
            tags = listOf("#bon", "#gamma", "#klussen"), spot = ROSMALEN
        ),
        Memory(
            key = "shell_vught", captured = at("2026-12-12", "09:05"), kind = MemoryKind.IMAGE, mediaType = MediaType.RECEIPT,
            space = Space.FINANCE, text = "Getankt",
            ocrText = "SHELL Vught A2\nEURO95 38,21 L\nPRIJS/L 1,990\nTOTAAL 76,04\nPIN 76,04\n12-12-2026",
            summary = "Shell fuel receipt: 38 litres of Euro95.",
            tags = listOf("#bon", "#tanken", "#auto"), spot = VUGHT
        ),
        Memory(
            key = "sjiek_dinner", captured = at("2026-11-07", "21:40"), kind = MemoryKind.IMAGE, mediaType = MediaType.RECEIPT,
            space = Space.TRAVEL, text = "Diner met Saskia, zuurvlees was top",
            ocrText = "Café Sjiek\nSt. Pieterstraat 13 Maastricht\n2x ZUURVLEES 39,00\n2x BIER 11,00\nVLAAI 2x 13,00\nKOFFIE 2x 7,00\nTOTAAL 78,50\n07-11-2026",
            summary = "Restaurant bill from Café Sjiek in Maastricht: two zuurvlees, beer, vlaai and coffee.",
            tags = listOf("#bon", "#uiteten", "#maastricht"), spot = MAASTRICHT
        ),
        Memory(
            key = "coolblue_dishwasher", captured = at("2026-03-14", "14:30"), kind = MemoryKind.FILE, mediaType = MediaType.RECEIPT,
            space = Space.FINANCE, text = "Factuur nieuwe vaatwasser", fileName = "Coolblue-factuur-2026-118734.pdf",
            ocrText = "Coolblue B.V.\nFactuur 2026-118734\nSiemens SN65ZX49CE vaatwasser 1 x € 649,00\nBezorging en installatie € 0,00\nTotaal € 649,00\nFactuurdatum 14-03-2026\nGarantie: 2 jaar",
            summary = "Coolblue invoice for a Siemens SN65ZX49CE dishwasher, delivered and installed.",
            tags = listOf("#factuur", "#vaatwasser", "#garantie")
        ),
        Memory(
            key = "bol_headphones", captured = at("2026-10-02", "21:15"), kind = MemoryKind.FILE, mediaType = MediaType.RECEIPT,
            space = Space.FINANCE, text = "Nieuwe koptelefoon, 2 jaar garantie", fileName = "bol-bestelling-4821993.pdf",
            ocrText = "bol.com\nBestelling 4821993\nSony WH-1000XM5 zwart € 329,00\nTotaal € 329,00\nBesteldatum 02-10-2026",
            summary = "bol.com order for Sony WH-1000XM5 noise cancelling headphones.",
            tags = listOf("#factuur", "#koptelefoon", "#garantie")
        ),

        // ── Tickets ──────────────────────────────────────────────────────────────
        Memory(
            key = "blof_ticket", captured = at("2026-09-02", "12:03"), kind = MemoryKind.FILE, mediaType = MediaType.TICKET,
            space = Space.TRAVEL, text = "Kaartjes Blöf met Marleen!", fileName = "Ticketmaster-BLOF-Ziggo-Dome.pdf",
            ocrText = "Ticketmaster\nBLØF - Live in Ziggo Dome\nZa 13 feb 2027 20:00\nZiggo Dome, De Passage 100, Amsterdam\n2x Staanplaats € 59,50",
            summary = "E-ticket for two standing places at the Blöf concert in the Ziggo Dome, Amsterdam.",
            tags = listOf("#ticket", "#concert", "#blof"), eventDates = listOf(event("2027-02-13T20:00"))
        ),
        Memory(
            key = "prins_ticket", captured = at("2026-12-11", "12:18"), kind = MemoryKind.FILE, mediaType = MediaType.TICKET,
            space = Space.TRAVEL, text = "Concert Michael Prins in de W2, goeie reden om de kerstborrel te skippen",
            fileName = "Stager-Tickets-Willem-Twee-Michael-Prins.pdf",
            ocrText = "Willem Twee Poppodium\nMichael Prins Live\nZo 20 dec 2026 Aanvang 20:00\nPrijs € 24,50\nBoschdijkstraat 100, 's-Hertogenbosch",
            summary = "E-ticket for Michael Prins live at Willem Twee Poppodium in Den Bosch.",
            tags = listOf("#ticket", "#concert", "#w2"), eventDates = listOf(event("2026-12-20T20:00"))
        ),
        Memory(
            key = "racoon_photo", captured = at("2026-04-11", "22:31"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.TRAVEL, text = "Racoon in 013, wat een concert",
            summary = "Photo of a band on stage under blue lights in a packed concert hall.",
            tags = listOf("#concert", "#013"), spot = TILBURG
        ),
        Memory(
            key = "ns_ticket", captured = at("2026-12-15", "20:44"), kind = MemoryKind.FILE, mediaType = MediaType.TICKET,
            space = Space.TRAVEL, text = "Trein naar Amsterdam voor de klantdag", fileName = "NS-e-ticket-22122026.pdf",
            ocrText = "NS e-ticket\nEnkele reis 's-Hertogenbosch → Amsterdam Centraal\nDi 22 dec 2026\nVertrek 08:14 spoor 3\n2e klas € 19,80",
            summary = "NS train e-ticket from Den Bosch to Amsterdam Centraal.",
            tags = listOf("#ticket", "#trein", "#ns"), eventDates = listOf(event("2026-12-22T08:14"))
        ),
        Memory(
            key = "klm_lisbon", captured = at("2026-11-30", "22:10"), kind = MemoryKind.FILE, mediaType = MediaType.TICKET,
            space = Space.TRAVEL, text = "Vlucht Lissabon geboekt", fileName = "KLM-booking-QX7RT2.pdf",
            ocrText = "KLM Royal Dutch Airlines\nBooking code QX7RT2\nKL1691 Amsterdam (AMS) → Lisbon (LIS)\nFri 05 Mar 2027 06:55 - 08:55\nPassengers: 2",
            summary = "KLM booking confirmation for flight KL1691 from Amsterdam to Lisbon for two passengers.",
            tags = listOf("#ticket", "#vlucht", "#lissabon"), eventDates = listOf(event("2027-03-05T06:55"))
        ),
        Memory(
            key = "rijksmuseum_ticket", captured = at("2026-10-12", "19:20"), kind = MemoryKind.FILE, mediaType = MediaType.TICKET,
            space = Space.TRAVEL, text = "Rijksmuseum met mam", fileName = "Rijksmuseum-tickets.pdf",
            ocrText = "Rijksmuseum Amsterdam\nToegangsbewijs 2 volwassenen\nZaterdag 17 oktober 2026 tijdslot 11:00\nMuseumstraat 1",
            summary = "Two adult entry tickets for the Rijksmuseum in Amsterdam.",
            tags = listOf("#ticket", "#museum"), eventDates = listOf(event("2026-10-17T11:00"))
        ),

        // ── Appointments and plans ───────────────────────────────────────────────
        Memory(
            key = "dentist_jan", captured = at("2026-12-08", "08:52"), kind = MemoryKind.FACT, space = Space.HOME,
            text = "Tandarts afspraak verzet naar do 7 jan om 09:30, Tandartspraktijk Orthen",
            tags = listOf("#afspraak", "#tandarts"), eventDates = listOf(event("2027-01-07T09:30"))
        ),
        Memory(
            key = "dentist_june", captured = at("2026-06-12", "10:15"), kind = MemoryKind.FACT, space = Space.HOME,
            text = "Tandarts controle: geen gaatjes! Volgende keer over een half jaar",
            tags = listOf("#tandarts")
        ),
        Memory(
            key = "apk_polo", captured = at("2026-12-01", "19:02"), kind = MemoryKind.FACT, space = Space.HOME,
            text = "APK van de Polo verloopt op 31-01-2027, afspraak maken bij Garage Van Lieshout",
            tags = listOf("#auto", "#apk"), eventDates = listOf(event("2027-01-31"))
        ),
        Memory(
            key = "marleen_party", captured = at("2026-12-14", "13:26"), kind = MemoryKind.FACT,
            text = "Marleen geeft een feestje voor haar 40e op za 9 jan in Café de Kluis. Cadeau-idee: boek van Maarten 't Hart",
            tags = listOf("#verjaardag", "#marleen"), eventDates = listOf(event("2027-01-09"))
        ),
        Memory(
            key = "marleen_birthdate", captured = at("2025-03-02", "21:00"), kind = MemoryKind.FACT,
            text = "Marleen is geboren op 1987-01-09",
            tags = listOf("#verjaardag", "#marleen")
        ),
        Memory(
            key = "marleen_phone", captured = at("2026-11-19", "16:47"), kind = MemoryKind.FACT,
            text = "Marleen heeft een nieuw nummer: 06-41234567",
            tags = listOf("#contact", "#marleen")
        ),
        Memory(
            key = "accountant_call", captured = at("2026-12-15", "11:30"), kind = MemoryKind.FACT, space = Space.WORK,
            text = "Call met accountant Ruud de Vries over de BTW-aangifte Q4, ma 25 jan 10:00",
            tags = listOf("#btw", "#accountant"), eventDates = listOf(event("2027-01-25T10:00"))
        ),
        Memory(
            key = "christmas_dinner", captured = at("2026-12-17", "19:40"), kind = MemoryKind.FACT,
            text = "Saskia gebeld: kerstdiner bij ons op 25 december, zij neemt het toetje mee",
            tags = listOf("#kerst", "#saskia"), eventDates = listOf(event("2026-12-25"))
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
            key = "ladder_henk", captured = at("2026-11-15", "10:05"), kind = MemoryKind.FACT, space = Space.HOME,
            text = "Ladder uitgeleend aan buurman Henk (nummer 14), terugvragen voor de kerst",
            tags = listOf("#uitgeleend", "#henk")
        ),
        Memory(
            key = "joost_ardeche", captured = at("2026-08-20", "22:14"), kind = MemoryKind.FACT, space = Space.TRAVEL,
            text = "Joost tipte camping La Plage in de Ardèche, vlak bij Vallon-Pont-d'Arc. Kano huren bij Kayak Rivière",
            tags = listOf("#vakantie", "#tip", "#frankrijk")
        ),
        Memory(
            key = "paint_livingroom", captured = at("2026-06-10", "16:20"), kind = MemoryKind.FACT, space = Space.HOME,
            text = "Verf woonkamer: Flexa Creations kleur Warm Grey 1043-Y, mat, 2,5 liter voor de muur achter de bank",
            tags = listOf("#verf", "#woonkamer", "#klussen")
        ),
        Memory(
            key = "boiler_service", captured = at("2026-04-12", "13:00"), kind = MemoryKind.FACT, space = Space.HOME,
            text = "CV-ketel Intergas Kombi Kompakt HRE 28/24. Onderhoud door Feenstra, servicenummer 088-1234567. Laatste beurt 2026-04-12",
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
            text = "Boekentip van Marleen: Het smelt van Lize Spit",
            tags = listOf("#boek", "#tip", "#marleen")
        ),
        Memory(
            key = "lisbon_tips", captured = at("2026-12-02", "20:30"), kind = MemoryKind.FACT, space = Space.TRAVEL,
            text = "Tips Lissabon van Saskia: pastéis de nata bij Manteigaria, tram 28 vroeg pakken, uitzicht bij Miradouro da Senhora do Monte",
            tags = listOf("#lissabon", "#tip", "#saskia")
        ),
        Memory(
            key = "travel_insurance", captured = at("2026-11-30", "22:25"), kind = MemoryKind.FACT, space = Space.FINANCE,
            text = "Reisverzekering via Centraal Beheer, polisnummer 7781-220-45, werelddekking, inclusief annulering",
            tags = listOf("#verzekering", "#reizen")
        ),
        Memory(
            key = "bolts_todo", captured = at("2026-12-18", "09:12"), kind = MemoryKind.FACT, space = Space.HOME,
            text = "Bestellen: M6 RVS bouten voor de fietsendrager",
            tags = listOf("#todo", "#fiets")
        ),
        Memory(
            key = "retro_notes", captured = at("2026-12-10", "15:45"), kind = MemoryKind.FACT, space = Space.WORK,
            text = "Retro: we stoppen met deployen op vrijdag. Ruud regelt feature flags, Saskia kijkt naar de flaky tests",
            tags = listOf("#retro", "#werk")
        ),
        Memory(
            key = "eneco_refund", captured = at("2026-11-03", "08:40"), kind = MemoryKind.IMAGE, mediaType = MediaType.SCREENSHOT,
            space = Space.FINANCE, text = "Jaarafrekening energie",
            ocrText = "Eneco\nJaarafrekening 2025-2026\nU krijgt terug: € 212,37\nNieuw termijnbedrag: € 145 per maand",
            summary = "Screenshot of the Eneco annual energy bill showing a refund and a new monthly payment.",
            tags = listOf("#energie", "#eneco")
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
            ocrText = "WGZ482910K",
            summary = "Close-up of a stamped bicycle frame number under the bottom bracket of a Gazelle bike.",
            tags = listOf("#fiets", "#framenummer"), spot = HOME_SPOT
        ),
        Memory(
            key = "parking_jaarbeurs", captured = at("2026-12-17", "08:31"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.WORK, text = "Geparkeerd: P3 rij F",
            summary = "Photo of a parking garage pillar marked P3 F in the Jaarbeurs P+R.",
            tags = listOf("#parkeren"), spot = JAARBEURS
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
            ocrText = "Migratie naar Postgres 17 - eind januari - owner: Saskia\nNieuwe login flow - Ruud",
            summary = "Whiteboard with the sprint plan: Postgres 17 migration owned by Saskia, new login flow by Ruud.",
            tags = listOf("#werk", "#planning"), spot = OFFICE_SPOT
        ),
        Memory(
            key = "tiler_quote", captured = at("2026-11-25", "12:40"), kind = MemoryKind.FILE, mediaType = MediaType.DOCUMENT,
            space = Space.HOME, text = "Offerte tegelzetter badkamer", fileName = "Offerte-Tegelwerken-Van-Dijk.pdf",
            ocrText = "Tegelwerken Van Dijk\nHinthamerstraat 45, 's-Hertogenbosch\nOfferte badkamer vloer en wand 12 m²\nTotaal incl. btw € 2.840,00\nGeldig tot 15-01-2027",
            summary = "Quote from Tegelwerken Van Dijk in Den Bosch to tile the bathroom floor and walls.",
            tags = listOf("#offerte", "#badkamer", "#verbouwing")
        ),
        Memory(
            key = "lisbon_tram", captured = at("2025-05-18", "10:22"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.TRAVEL, text = "Tram 28 in Alfama",
            summary = "A yellow vintage tram on a steep narrow street with tiled houses.",
            tags = listOf("#lissabon", "#tram"), spot = LISBON
        ),
        Memory(
            key = "utrecht_lunch", captured = at("2026-12-04", "12:35"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.WORK, text = "Lunch met het team bij Broodje Mario",
            summary = "Four people eating sandwiches at a long table in a busy lunch room.",
            tags = listOf("#lunch", "#team"), spot = UTRECHT
        ),
        Memory(
            key = "ddw_eindhoven", captured = at("2026-10-24", "15:18"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.TRAVEL, text = "Dutch Design Week, mooie lichtinstallatie in Strijp-S",
            summary = "A dark hall with a large installation of hanging light strips.",
            tags = listOf("#ddw", "#design"), spot = EINDHOVEN
        ),
        Memory(
            key = "vught_walk", captured = at("2026-11-29", "11:02"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.TRAVEL, text = "Wandeling met Saskia, heide in de mist",
            summary = "Misty heathland with a sandy path and a few pine trees.",
            tags = listOf("#wandelen", "#natuur"), spot = VUGHTSE_HEIDE
        ),
        Memory(
            key = "monstera", captured = at("2026-12-13", "10:30"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.HOME, text = "Monstera heeft een nieuw blad! Water geven elke 10 dagen",
            summary = "A monstera plant with a new unfurling leaf next to a window.",
            tags = listOf("#plant", "#thuis"), spot = HOME_SPOT
        ),
        Memory(
            key = "amsterdam_market", captured = at("2026-12-12", "16:20"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.TRAVEL, text = "Kerstmarkt op het Museumplein met Marleen, glühwein",
            summary = "Christmas market stalls with string lights and an ice rink at dusk.",
            tags = listOf("#kerstmarkt", "#marleen"), spot = AMSTERDAM
        ),
        Memory(
            key = "bosch_market", captured = at("2026-11-14", "13:10"), kind = MemoryKind.PHOTO, mediaType = MediaType.PHOTO,
            space = Space.TRAVEL, text = "Weekmarkt op de Markt, verse stroopwafels",
            summary = "Market stalls on a town square in front of a statue, a stroopwafel stand in front.",
            tags = listOf("#markt", "#eten"), spot = DEN_BOSCH
        ),

        // ── Notes with several moments (complete answers, order of events) ────────
        Memory(
            key = "tilburg_day", captured = at("2026-11-07", "23:40"), kind = MemoryKind.FACT, space = Space.TRAVEL,
            text = "Dagje Tilburg met Ruud. 's Ochtends naar het TextielMuseum, mooie weefmachines. Daarna geluncht bij " +
                "Burgerij in de Spoorzone, we hadden bitterballen en een broodje pulled pork. 's Avonds naar een " +
                "voorstelling van Theater Tilburg, eerste helft wat traag maar het slot was sterk.",
            summary = "Day trip to Tilburg with a museum visit and a theatre show.",
            tags = listOf("#tilburg", "#uitje"), spot = TILBURG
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

    /** Memory for [key]; throws on a typo so a broken question fails loudly. */
    fun memory(key: String): Memory = memories.firstOrNull { it.key == key } ?: error("No eval memory '$key'")
}
