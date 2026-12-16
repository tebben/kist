package io.github.tebben.kist.core.engine

/**
 * Keyword and field-label evidence that text came from an event, travel, or boarding ticket, used by
 * [MediaTypeDetector] before receipt detection: an e-ticket PDF often carries an order number, a total, and
 * VAT, but it is primarily a ticket.
 *
 * @property hasStrongTicketWord an unambiguous ticket word such as `E-TICKET`, `BOARDING PASS`, `INSTAPKAART`,
 *   `TOEGANGSBEWIJS`, `EINTRITTSKARTE`, or `ADMIT ONE`.
 * @property hasTicketWord a plain `TICKET` / `TICKETS` (or a strong word); `KASSATICKET` and `TICKET DE CAISSE`
 *   are receipts and do not count.
 * @property fieldGroups how many distinct ticket field groups appear: seat, row, block or section, entrance or
 *   gate, boarding time, flight, departure or arrival, platform or carriage, passenger, doors open, booking
 *   reference, and travel class.
 */
data class TicketEvidence(
    val hasStrongTicketWord: Boolean,
    val hasTicketWord: Boolean,
    val fieldGroups: Int
) {
    /**
     * True when the text is a ticket: a strong ticket word with one ticket field, a plain ticket word with two,
     * or three ticket fields without any ticket word (a boarding pass that only says `GATE`, `SEAT`, `FLIGHT`).
     */
    val isTicket: Boolean
        get() = (hasStrongTicketWord && fieldGroups >= 1) ||
            (hasTicketWord && fieldGroups >= 2) ||
            fieldGroups >= 3

    companion object {
        private val strongTicketWordPattern = Regex(
            """(?i)(?:\bE-?TICKETS?\b|\bONLINE-?TICKETS?\b|\bMOBILE\s+TICKETS?\b|\bPRINT\s*(?:@|AT)\s*HOME\b|""" +
                """\bBOARDING\s*PASS(?:ES)?\b|\bINSTAPKAART(?:EN)?\b|\bBORDKARTE\b|\bCARTE\s+D['’]EMBARQUEMENT\b|""" +
                """\bCARTA\s+D['’]IMBARCO\b|\bTOEGANGSBEWIJS\b|\bTOEGANGSKAART(?:EN)?\b|\bENTREEBEWIJS\b|""" +
                """\bENTREEKAART(?:EN)?\b|\bEINTRITTSKARTE(?:N)?\b|\bADMIT\s+(?:ONE|TWO|\d)\b|\bTREINKAARTJE\b|""" +
                """\bVERVOERBEWIJS\b|\bFAHRKARTE\b|\bZUGTICKET\b|\bBILLET\s+(?:ÉLECTRONIQUE|ELECTRONIQUE|DE\s+TRAIN)\b|""" +
                """\bE-?BILLET\b|\bBIGLIETTO\b)"""
        )

        /** `TICKET` as its own word; receipt compounds (`KASSATICKET`, `TICKET DE CAISSE`) are excluded. */
        private val ticketWordPattern = Regex("""(?i)(?<![A-Z])TICKETS?\b(?!\s+DE\s+CAISSE)""")

        private val fieldPatterns = listOf(
            // Seat
            Regex(
                """(?i)\b(?:SEAT|SEATS|ZITPLAATS(?:EN)?|STOEL(?:NR|NUMMER)?\s*[\:#]?\s*\d|SITZPLATZ|SITZ\s*[\:#]?\s*\d|""" +
                    """PLATZ\s*[\:#]?\s*\d|SI[ÈE]GE|POSTO\s*\d|PLAATS\s*[\:#]?\s*\d)"""
            ),
            // Row
            Regex("""(?i)\b(?:ROW|REIHE|RANG[ÉE]E|FILA|RIJ\s*[\:#]?\s*\d|RANG\s*[\:#]?\s*\d)\b"""),
            // Block, section, or stand
            Regex("""(?i)\b(?:BLOCK|BLOK|VAK\s*[\:#]?\s*[A-Z0-9]|SECTION|SECTIE|TRIB[UÜ]NE|TRIBUNA|ZAAL\s*\d|SAAL\s*\d)\b"""),
            // Entrance or gate
            Regex("""(?i)\b(?:GATE|INGANG|EINGANG|ENTRANCE|ENTR[ÉE]E|PORTE|INGRESSO)\b"""),
            // Boarding time / group
            Regex("""(?i)\b(?:BOARDING(?:\s*(?:TIME|GROUP|ZONE))?|INSTAPTIJD|EINSTIEG)\b"""),
            // Flight
            Regex("""(?i)\b(?:FLIGHT|VLUCHT|FLUG|VOL|VOLO)\b\s*(?:NO|NR|NUMBER|NUMMER)?\.?\s*[\:#]?\s*[A-Z0-9]{2}\s?\d{1,4}\b"""),
            // Departure or arrival
            Regex("""(?i)\b(?:DEPARTURE|DEPARTS|VERTREK|ABFAHRT|ABFLUG|D[ÉE]PART|PARTENZA|ARRIVAL|AANKOMST|ANKUNFT|ARRIV[ÉE]E)\b"""),
            // Platform or carriage
            Regex("""(?i)\b(?:PLATFORM|SPOOR|GLEIS|VOIE|BINARIO|CARRIAGE|COACH|RIJTUIG|WAGEN\s*[\:#]?\s*\d|VOITURE)\b"""),
            // Passenger or ticket holder
            Regex("""(?i)\b(?:PASSENGER|PASSAGIER|REIZIGER|REISENDER|PASSAGER|PASSEGGERO|TICKET\s*HOLDER|NAME\s+OF\s+PASSENGER)\b"""),
            // Doors open / start
            Regex("""(?i)\b(?:DOORS\s+OPEN|DEUREN\s+OPEN|ZAAL\s+OPEN|EINLASS|AANVANG|SHOWTIME|START\s+SHOW|OUVERTURE\s+DES\s+PORTES)\b"""),
            // Booking reference
            Regex(
                """(?i)\b(?:PNR|BOOKING\s*(?:REFERENCE|REF|CODE|NUMBER)|BOEKINGS(?:CODE|NUMMER)|RESERVERINGS(?:CODE|NUMMER)|""" +
                    """BUCHUNGS(?:CODE|NUMMER)|R[ÉE]F[ÉE]RENCE\s+DE\s+R[ÉE]SERVATION|TICKETNUMMER|TICKET\s*(?:NO|NR|NUMBER)|BARCODE)\b"""
            ),
            // Travel class
            Regex("""(?i)\b(?:[12](?:ST|ND|E)?\s*(?:CLASS|KLASSE|KL\.)|ECONOMY|BUSINESS\s+CLASS|PREMIUM\s+ECONOMY)\b""")
        )

        fun from(text: String): TicketEvidence {
            val strong = strongTicketWordPattern.containsMatchIn(text)
            return TicketEvidence(
                hasStrongTicketWord = strong,
                hasTicketWord = strong || ticketWordPattern.containsMatchIn(text),
                fieldGroups = fieldPatterns.count { it.containsMatchIn(text) }
            )
        }
    }
}
