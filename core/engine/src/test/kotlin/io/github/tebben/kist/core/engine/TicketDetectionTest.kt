package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TicketDetectionTest {

    /** E-ticket PDF text layer: has an order number, a total, VAT, and a payment line, yet is a ticket. */
    private val concertETicketPdf = """
        Ticketmaster Nederland
        E-TICKET
        Bestelnummer 26-41188/NL1
        Ziggo Dome Amsterdam
        Arctic Monkeys - The Car Tour
        Zaterdag 14-03-2027 20:00
        Deuren open 18:30
        Ingang C
        Vak 104  Rij 12  Stoel 7
        Ticketprijs              79,50
        Servicekosten             4,25
        Totaal incl. BTW         83,75
        Betaald met iDEAL
        Dit ticket is persoonlijk. Toon de barcode bij de ingang.
    """.trimIndent()

    private val boardingPassScreenshot = """
        KLM
        Boarding pass
        Passenger JANSEN/DAAN MR
        Flight KL 1234
        Amsterdam AMS → Barcelona BCN
        Departure 10:15  2027-04-02
        Gate D7   Boarding 09:35
        Seat 14A  Economy
        Booking reference X7K2PQ
    """.trimIndent()

    private val trainTicketPdf = """
        NS International
        E-ticket
        Amsterdam Centraal → Berlin Hbf
        Vertrek 2027-05-10 08:00
        Aankomst 14:22
        Reiziger: D. Jansen
        2e klas   Rijtuig 3  Zitplaats 61
        Prijs 59,90
        Ticketnummer 4719-2288-1
    """.trimIndent()

    private val museumTicketPhoto = """
        RIJKSMUSEUM
        TOEGANGSBEWIJS
        1 VOLWASSENE   22,50
        Geldig op 2026-12-20
        Ingang Museumstraat
    """.trimIndent()

    private val belgianSupermarketReceipt = """
        DELHAIZE GENT
        KASTICKET
        VOLLE MELK               1,29 A
        STOKBROOD                2,10 A
        KOFFIE 500G              6,49 A
        TOTAAL                   9,88
        BANCONTACT               9,88
        BTW 6%                   0,56
        16-12-2026 11:04
    """.trimIndent()

    private val ikeaReceipt = """
        IKEA Delft
        KASSABON
        STOEL ADDE              12,99
        TAFEL LISABO            99,00
        TOTAAL                 111,99
        PIN                    111,99
        BTW 21%                 19,44
        02-11-2026 15:40
    """.trimIndent()

    private val germanInvoicePdf = """
        Musterfirma GmbH
        Rechnung
        Rechnungsnummer 2026-5531
        Rechnungsdatum 01.12.2026
        Drucker LaserJet M110we        129,00
        Versand                          4,90
        Gesamtbetrag                   133,90
        MwSt 19%                        21,38
        Sitz der Gesellschaft: Berlin, Amtsgericht Charlottenburg
    """.trimIndent()

    private fun camera(ocr: String) =
        ImageSignals(widthPx = 3072, heightPx = 4080, hasCameraExif = true, isPng = false, ocrText = ocr)

    private fun pixelScreenshot(ocr: String) =
        ImageSignals(widthPx = 1344, heightPx = 2992, hasCameraExif = false, isPng = true, ocrText = ocr)

    @Test
    fun `concert e-ticket PDF is a ticket, not a receipt`() {
        assertEquals(MediaType.TICKET, MediaTypeDetector.detectFile(concertETicketPdf))
    }

    @Test
    fun `screenshot of an e-ticket is a ticket`() {
        assertEquals(MediaType.TICKET, MediaTypeDetector.detect(pixelScreenshot(concertETicketPdf)))
    }

    @Test
    fun `boarding pass screenshot is a ticket`() {
        assertEquals(MediaType.TICKET, MediaTypeDetector.detect(pixelScreenshot(boardingPassScreenshot)))
    }

    @Test
    fun `train e-ticket PDF is a ticket`() {
        assertEquals(MediaType.TICKET, MediaTypeDetector.detectFile(trainTicketPdf))
    }

    @Test
    fun `photo of a paper museum ticket is a ticket`() {
        assertEquals(MediaType.TICKET, MediaTypeDetector.detect(camera(museumTicketPhoto)))
    }

    @Test
    fun `Belgian kasticket stays a receipt`() {
        assertFalse(TicketEvidence.from(belgianSupermarketReceipt).isTicket)
        assertEquals(MediaType.RECEIPT, MediaTypeDetector.detect(camera(belgianSupermarketReceipt)))
    }

    @Test
    fun `French ticket de caisse is not a ticket word`() {
        val evidence = TicketEvidence.from("CARREFOUR\nTICKET DE CAISSE\nTOTAL 12,40")
        assertFalse(evidence.hasTicketWord)
    }

    @Test
    fun `furniture receipt with a chair line stays a receipt`() {
        assertEquals(MediaType.RECEIPT, MediaTypeDetector.detect(camera(ikeaReceipt)))
    }

    @Test
    fun `German invoice naming the company seat stays a receipt`() {
        assertEquals(0, TicketEvidence.from(germanInvoicePdf).fieldGroups)
        assertEquals(MediaType.RECEIPT, MediaTypeDetector.detectFile(germanInvoicePdf))
    }

    @Test
    fun `chat about tickets stays a screenshot`() {
        val chat = "Anna\nHeb jij de tickets al?\nJa! Zaterdag om 20:00\nTop, tot dan"
        assertEquals(MediaType.SCREENSHOT, MediaTypeDetector.detect(pixelScreenshot(chat)))
    }

    @Test
    fun `ticket evidence needs a field next to the ticket word`() {
        assertFalse(TicketEvidence.from("E-TICKET").isTicket)
        assertTrue(TicketEvidence.from("E-TICKET\nIngang C").isTicket)
        assertFalse(TicketEvidence.from("Tickets\nIngang C").isTicket)
        assertTrue(TicketEvidence.from("Tickets\nIngang C\nRij 4").isTicket)
    }

    @Test
    fun `users can pick ticket for files and images`() {
        assertTrue(MediaType.TICKET in MediaType.choicesFor(MemoryKind.FILE))
        assertTrue(MediaType.TICKET in MediaType.choicesFor(MemoryKind.IMAGE))
        assertEquals("#ticket", MediaType.TICKET.tag)
    }

    @Test
    fun `tickets get their own caption prompt`() {
        val input = LlmEnrichmentInput(
            kind = MemoryKind.IMAGE, rawText = "", capturedDate = "2026-12-16", ocrText = "Gate D7",
            structuredFacts = null, exifLocation = null, imagePath = "/t.jpg", candidateSpaces = emptyList(),
            mediaType = MediaType.TICKET
        )
        val prompt = LlmEnrichmentPrompts.buildImageEnrichmentPrompt(input, MediaType.TICKET)
        assertTrue(prompt!!.contains("CAPTION: " + LlmEnrichmentPrompts.TICKET_CAPTION_PROMPT))
        assertTrue(prompt.contains("Gate D7"))
    }
}
