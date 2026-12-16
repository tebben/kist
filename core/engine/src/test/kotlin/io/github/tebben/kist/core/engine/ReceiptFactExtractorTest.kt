package io.github.tebben.kist.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptFactExtractorTest {

    @Test
    fun `extracts store, model, ISO date, total, and warranty from Dutch Coolblue receipt`() {
        val ocr = """
            COOLBLUE B.V.
            Weena 664
            3012 CN Rotterdam
            BTW NL812345678B01
            Datum: 14-03-2026
            SIEMENS SN65ZX49CE Vaatwasser
            SUBTOTAAL EUR 536,36
            BTW 21% EUR 112,64
            TOTAAL EUR 649,00
            2 jaar garantie
        """.trimIndent()

        val facts = ReceiptFactExtractor.extract(ocr)
        assertEquals("COOLBLUE B.V.", facts.storeName)
        assertEquals(listOf("SN65ZX49CE"), facts.modelOrSerialNumbers)
        assertEquals("2026-03-14", facts.isoDate)
        assertEquals("€ 649,00", facts.totalAmount)
        assertEquals("2Y WARRANTY", facts.warranty)

        val line = ReceiptFactExtractor.buildReceiptStructuredFacts(ocr, "2026-12-16")
        assertEquals("COOLBLUE B.V. · SN65ZX49CE · € 649,00 · 2026-03-14 · 2Y WARRANTY", line)
    }

    @Test
    fun `extracts German hardware receipt with ArtNr and Summe`() {
        val ocr = """
            KASSABON
            BAUHAUS
            Musterstraße 12
            Rechnungsdatum: 08.11.2026
            Bosch Akkuschrauber Art.Nr. GSB18V-55
            MwSt 19% 30,26 €
            SUMME 189,50 €
            RÜCKGELD 10,50 €
        """.trimIndent()

        val facts = ReceiptFactExtractor.extract(ocr)
        assertEquals("BAUHAUS", facts.storeName)
        assertTrue("GSB18V-55" in facts.modelOrSerialNumbers)
        assertEquals("2026-11-08", facts.isoDate)
        assertEquals("€ 189,50", facts.totalAmount)
    }

    @Test
    fun `extracts English receipt with named month and USD total`() {
        val ocr = """
            APPLE STORE
            Date: Mar 14, 2026
            MacBook Pro 14
            S/N: C02ZN123MD6R
            SUBTOTAL $1,199.00
            TAX $100.00
            TOTAL $ 1,299.00
            CHANGE $0.00
        """.trimIndent()

        val facts = ReceiptFactExtractor.extract(ocr)
        assertEquals("APPLE STORE", facts.storeName)
        assertTrue("C02ZN123MD6R" in facts.modelOrSerialNumbers)
        assertEquals("2026-03-14", facts.isoDate)
        assertEquals("$ 1299,00", facts.totalAmount)
    }

    @Test
    fun `ignores postal codes and VAT numbers when extracting model codes`() {
        val ocr = """
            IKEA DELFT
            2628 XN Delft
            BTW: NL001234567B01
            KVK 27149281
            TOTAAL EUR 79,95
        """.trimIndent()

        val facts = ReceiptFactExtractor.extract(ocr)
        assertFalse("2628XN" in facts.modelOrSerialNumbers)
        assertFalse("NL001234567B01" in facts.modelOrSerialNumbers)
        assertEquals("€ 79,95", facts.totalAmount)
    }

    @Test
    fun `falls back gracefully on short unstructured OCR text`() {
        val line = ReceiptFactExtractor.buildReceiptStructuredFacts("42\n99", "2026-12-16")
        assertEquals("42 · 99 · 2026-12-16", line)
    }
}
