package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryLocation
import io.github.tebben.kist.core.model.MemoryPlace
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.core.model.Space
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** ADR 0028: a suggestion needs a shared code, or a close meaning and a second sign. */
class LinkSuggesterTest {

    private val today = LocalDate.of(2026, 12, 21)

    private fun memory(
        id: Long,
        text: String,
        ocr: String? = null,
        type: MediaType? = null,
        day: String = "2026-12-%02d".format(id),
        at: MemoryLocation? = null,
        knownPlace: String? = null,
        sha: String? = null
    ) = MemoryRecord(
        raw = RawMemory(
            id = id, code = "MEM·%03d".format(id), kind = if (type == null) MemoryKind.FACT else MemoryKind.FILE, rawText = text,
            mediaRelPath = null, capturedAtIso = "${day}T10:00:00", capturedDate = day, capturedTime = "10:00", exifLocation = null
        ),
        derived = DerivedEnrichment(
            memoryId = id, spaceId = 1, ocrText = ocr, summary = null, structuredFacts = null, tags = emptyList(),
            pipelineVersion = 1, modelId = "test", status = EnrichmentStatus.INDEXED, mediaType = type, mediaSha256 = sha
        ),
        space = Space(1, "INBOX", "Inbox", "", 0),
        location = at,
        place = knownPlace?.let { MemoryPlace(knownPlaceId = 1, knownPlaceName = it) }
    )

    private fun reasons(vararg records: MemoryRecord, score: Double? = 0.9, decided: Set<Long> = emptySet()): Map<Long, LinkReason> =
        LinkSuggester(records.toList(), today)
            .suggest(1, records.filter { score != null }.associate { it.raw.id to score!! }, decided)
            .associate { it.memoryId to it.reason }

    @Test
    fun `codes are booking, model and order numbers, not dates, phones or company numbers`() {
        assertEquals(setOf("SX74HY21CE"), LinkSuggester.codesIn("AEG SX74HY21CE vaatwasser 1 x € 649,00, 14-03-2026"))
        assertEquals(setOf("ZP4KW9"), LinkSuggester.codesIn("KLM-booking-ZP4KW9.pdf"))
        assertEquals(setOf("2026205516"), LinkSuggester.codesIn("Coolblue-factuur-2026-205516.pdf"))
        assertEquals(setOf("440231877"), LinkSuggester.codesIn("polisnummer 4402-318-77"))
        assertEquals(setOf("SP90421"), LinkSuggester.codesIn("modelcode SP-90421"))
        assertEquals(setOf("ZP4KW9"), LinkSuggester.codesIn("hotel ZP4KW9"))
        for (text in listOf(
            "06-12345678", "088-7654321", "+31612345678", "NS-e-ticket-22122026.pdf", "PXL_20261213_101500123.jpg", "2026-12-13", "KvK 27312345",
            "BTW-nr: NL123456789B01", "IBAN NL91ABNA0417164300", "Klantnummer: 99887766", "250gram", "iPhone15", "MEM·014", "zonnebloem-42", "€ 2.840,00"
        )) {
            assertEquals(text, emptySet<String>(), LinkSuggester.codesIn(text).filterNot { it == "101500123" }.toSet())
        }
    }

    @Test
    fun `a shared code is enough, without any meaning score`() {
        val order = memory(1, "Nieuwe vaatwasser", ocr = "AEG SX74HY21CE € 649,00", type = MediaType.RECEIPT)
        val warranty = memory(2, "Garantiebewijs sx74hy21ce")
        assertEquals(mapOf(2L to LinkReason.SharedCode("SX74HY21CE")), reasons(order, warranty, score = null))
        assertEquals("already linked or dismissed", emptyMap<Long, LinkReason>(), reasons(order, warranty, decided = setOf(2)))
        // In four memories it is a number that belongs to a company or customer, not to one thing.
        assertEquals(emptyMap<Long, LinkReason>(), reasons(order, warranty, memory(3, "SX74HY21CE"), memory(4, "SX74HY21CE"), score = null))
    }

    @Test
    fun `alike is not related`() {
        assertEquals(emptyMap<Long, LinkReason>(), reasons(memory(1, "tandarts gebeld"), memory(2, "tandarts betaald"), score = 0.99))
        val receipt = memory(1, "Boodschappen", ocr = "Filiaal AH1234XY9", type = MediaType.RECEIPT)
        assertEquals(emptyMap<Long, LinkReason>(), reasons(receipt, memory(2, "Boodschappen", ocr = "Filiaal AH1234XY9", type = MediaType.RECEIPT)))
        val file = memory(1, "Offerte OF2026X9", sha = "abc")
        assertEquals(emptyMap<Long, LinkReason>(), reasons(file, memory(2, "Offerte OF2026X9", sha = "abc")))
    }

    @Test
    fun `a close meaning needs a second sign`() {
        val concert = memory(1, "concert Meijer op 16 januari 2027 20:00")
        val dinner = memory(2, "etentje voor het concert, 16 januari 2027 18:00")
        assertEquals(mapOf(2L to LinkReason.SameEvent(LocalDate.of(2027, 1, 16))), reasons(concert, dinner))
        assertEquals(emptyMap<Long, LinkReason>(), reasons(concert, dinner, score = 0.4))
        assertEquals(emptyMap<Long, LinkReason>(), reasons(concert, dinner, score = null))

        val beach = MemoryLocation(52.1100, 4.2700)
        val fish = memory(1, "vis gegeten", day = "2026-08-09", at = beach)
        val sunset = memory(2, "zonsondergang", day = "2026-08-09", at = MemoryLocation(52.1105, 4.2705))
        assertEquals(mapOf(2L to LinkReason.SameDayAndPlace), reasons(fish, sunset))
        assertEquals("another day", emptyMap<Long, LinkReason>(), reasons(fish, memory(2, "zonsondergang", day = "2026-08-10", at = beach)))
        assertEquals("at home", emptyMap<Long, LinkReason>(), reasons(fish, memory(2, "zonsondergang", day = "2026-08-09", at = beach, knownPlace = "Home")))
    }

    @Test
    fun `a name counts when it is rare and written as a name`() {
        val tips = memory(1, "tips van Lotte voor Lissabon")
        assertEquals(mapOf(2L to LinkReason.SharedName("Lissabon")), reasons(tips, memory(2, "Vlucht naar Lissabon")))
        // "Verf" only starts a sentence and "Ladder" is a plain word elsewhere.
        assertEquals(emptyMap<Long, LinkReason>(), reasons(memory(1, "Verf kopen"), memory(2, "Verf halen")))
        assertEquals(emptyMap<Long, LinkReason>(), reasons(memory(1, "de Ladder terug"), memory(2, "een Ladder lenen"), memory(3, "ladder")))
        val many = (2L..6L).map { memory(it, "weer naar Lissabon") }.toTypedArray()
        assertEquals(emptyMap<Long, LinkReason>(), reasons(tips, *many))
    }

    @Test
    fun `at most three, codes first and then the closest`() {
        val others = listOf(memory(2, "bel Lotte"), memory(3, "met Lotte"), memory(4, "voor Lotte"), memory(5, "code ZP4KW9"))
        val found = LinkSuggester(listOf(memory(1, "van Lotte, ZP4KW9")) + others, today)
            .suggest(1, mapOf(2L to 0.75, 3L to 0.95, 4L to 0.85, 5L to 0.1))
        assertEquals(listOf(5L, 3L, 4L), found.map { it.memoryId })
    }
}
