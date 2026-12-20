package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.QueryTokenizer
import io.github.tebben.kist.core.model.RankedHit
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.core.model.Space
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/**
 * Regression for a real phone test (2026-12-17): an e-ticket PDF shared in December for a concert on
 * "Vr 18 sep 2026", with the note "Duinpop live concert ... met onder anderen Völker en Chef Special".
 * Ask answered "Wanneer zijn we naar Volker geweest" and the follow-up "Wanneer was dat" with "no information",
 * although the ticket names the date. The fixture is the PDF's text layer (as `pdftotext` reads it), with the
 * buyer's name, order id and ticket codes replaced.
 */
class TicketWhenQuestionTest {

    private val today = LocalDate.of(2026, 12, 17)
    private val inbox = Space(1L, "INBOX", "Inbox", colorHex = 0xFF5A5A5AL)

    private val note = "Duinpop live concert bij de Zuiderpark in Rijswijk met onder anderen Völker en Chef Special"

    private val ticketText = """
        Duinpop live

        ORDERINFORMATIE:
        Prijs: € 49,95
        Order ID: 10000001
        Klantnaam: Eva Jansen

        Organisator: Zuiderpark Groep BV
        Datum:
        Vr 18 sep 2026

        vr

        Tijd:
        Aanvang: 16:30
        Zuiderpark
        Parkweg 12 - 2541 AB Den Haag
        Ticketsoort:
        Entree vrijdag 18-09-2026 |
        Regular

        00000000000000000001

        Voor meer informatie en algemene voorwaarden ga naar www.tickethuis.nl

        00000000000000000001

        LET OP! Het kopiëren van een Tickethuis e-ticket is
        zinloos. Elk e-ticket heeft een unieke QR-code die slechts
        één keer kan worden gebruikt. Voor vragen ga naar
        tickethuis.nl/contact.
        DENK AAN HET MILIEU! Laat je ticket scannen vanaf je
        telefoon. Zet de helderheid van je scherm op 100% voor
        een vlotte doorstroming bij de entree.
    """.trimIndent()

    private val concert = EventDate(LocalDate.of(2026, 9, 18), LocalTime.of(16, 30))

    @Test
    fun `ticket text yields the concert date with its start time from a later line`() {
        assertEquals(listOf(concert), EventDateExtractor.extract(ticketText))
    }

    @Test
    fun `a price below a date is not read as its time`() {
        val receipt = "Datum: 18-09-2026\nKoffie 12.50\nTotaal 12.50"
        assertEquals(listOf(EventDate(LocalDate.of(2026, 9, 18))), EventDateExtractor.extract(receipt))
    }

    @Test
    fun `when-question about Volker finds the ticket date, and so does the follow-up`() = runBlocking {
        val ticket = record(
            id = 42,
            kind = MemoryKind.FILE,
            text = note,
            mediaName = "duinpop-live-order.pdf",
            mediaType = MediaType.TICKET,
            ocr = ticketText,
            summary = "Eva Jansen ordered a ticket for the Duinpop live concert on Vr 18 sep 2026 at 16:30.",
            eventDates = EventDateExtractor.extract("$note\n$ticketText")
        )
        val others = listOf(
            record(7, MemoryKind.FACT, "Boodschappen: melk, brood, kaas"),
            record(8, MemoryKind.FACT, "Dentist appointment moved, call back next week"),
            record(9, MemoryKind.FACT, "Wifi code bij oma: zonnebloem42")
        )
        val records = listOf(ticket) + others

        val prompts = mutableListOf<String>()
        val llm = object : LlmEngine by StubLlmEngine() {
            override suspend fun generate(prompt: String, maxTokens: Int): String {
                prompts += prompt
                return StubLlmEngine().generate(prompt, maxTokens)
            }

            override suspend fun generateInteractive(
                prompt: String,
                maxTokens: Int,
                imagePaths: List<String>,
                systemPrompt: String?,
                onPartial: (String) -> Unit
            ) =
                generate(listOfNotNull(systemPrompt, prompt).joinToString("\n\n"), maxTokens).also(onPartial)
        }
        val pipeline = HybridRecallPipeline(FoldingSearchSource(records), LocalHeuristicEmbeddingEngine(), llm)

        // 1. "Volker" typed without the umlaut.
        val first = pipeline.ask("Wanneer zijn we naar Volker geweest", today)
        assertEquals(42L, first.citations.first().memoryId)
        val firstPrompt = prompts.last()
        assertTrue(firstPrompt.contains("Question: Wanneer zijn we naar Völker geweest"))
        assertTrue(firstPrompt.contains(GroundedPromptBuilder.DATE_RULE))
        assertTrue(firstPrompt.contains("Dates named: 2026-09-18 16:30 (Friday)"))
        assertTrue(
            firstPrompt.contains(
                "[MEM·042] date named in the record: 2026-09-18 16:30 (Friday, 90 days ago); saved in Kist on 2026-12-17"
            )
        )
        assertTrue(first.answer, first.answer.contains("2026-09-18 16:30"))
        assertFalse(first.answer, first.answer.contains("2026-12-17"))
        // The person's own question is kept as typed.
        assertEquals("Wanneer zijn we naar Volker geweest", first.question)

        // 2. "En Völker?" then 3. "Wanneer was dat": the follow-up keeps the ticket and its date.
        val history = mutableListOf(first.toTurn())
        val second = pipeline.ask("En Völker?", today, history = history)
        assertEquals(42L, second.citations.first().memoryId)
        history += second.toTurn()

        val third = pipeline.ask("Wanneer was dat", today, history = history)
        assertEquals(42L, third.citations.first().memoryId)
        val thirdPrompt = prompts.last()
        assertTrue(thirdPrompt.contains("[MEM·042] date named in the record: 2026-09-18 16:30"))
        assertTrue(third.answer, third.answer.contains("2026-09-18 16:30"))
    }

    @Test
    fun `answers keep the archive's accents on names only`() {
        val sources = listOf(note)
        assertEquals("Wanneer waren we bij Völker?", NameSpellingGuard.alignAccents("Wanneer waren we bij volker?", sources))
        assertEquals("Ze speelden met Völker.", NameSpellingGuard.restore("Ze speelden met Volker.", sources))
        // Dutch "één" in the record must not turn every "een" into "één".
        val withEen = listOf("Elk e-ticket kan maar één keer worden gebruikt.")
        assertEquals("Er was een concert.", NameSpellingGuard.alignAccents("Er was een concert.", withEen))
    }

    private fun io.github.tebben.kist.core.model.AskResult.toTurn() =
        ConversationTurn(question, answer, citations.map { it.memoryId })

    private fun record(
        id: Long,
        kind: MemoryKind,
        text: String,
        mediaName: String? = null,
        mediaType: MediaType? = null,
        ocr: String? = null,
        summary: String? = null,
        eventDates: List<EventDate> = emptyList()
    ) = MemoryRecord(
        raw = RawMemory(
            id = id,
            code = "MEM·%03d".format(id),
            kind = kind,
            rawText = text,
            mediaRelPath = mediaName?.let { "vault/$it" },
            capturedAtIso = "2026-12-17T17:40:00",
            capturedDate = "2026-12-17",
            capturedTime = "17:40",
            exifLocation = null,
            mediaName = mediaName
        ),
        derived = DerivedEnrichment(
            memoryId = id,
            spaceId = inbox.id,
            ocrText = ocr,
            summary = summary,
            structuredFacts = null,
            tags = emptyList(),
            pipelineVersion = 1,
            modelId = "test",
            status = if (summary != null) EnrichmentStatus.LLM_INDEXED else EnrichmentStatus.INDEXED,
            mediaType = mediaType,
            eventDates = eventDates
        ),
        space = inbox
    )

    /** Word search that folds accents like SQLite FTS `unicode61` does, so "Volker" finds "Völker". */
    private class FoldingSearchSource(private val records: List<MemoryRecord>) : MemorySearchSource {
        private fun fold(text: String) = NameSpellingGuard.fold(text)

        override suspend fun searchFtsIds(query: String, spaceId: Long?, limit: Int): List<Long> {
            val terms = QueryTokenizer.contentTerms(fold(query), minLength = 3).distinct()
            return records.map { rec ->
                val hay = fold(listOfNotNull(rec.raw.text, rec.derived.ocrText, rec.derived.summary).joinToString(" "))
                rec.raw.id to terms.count { it in hay }
            }.filter { it.second > 0 }.sortedByDescending { it.second }.take(limit).map { it.first }
        }

        override suspend fun scoreAllVectors(queryVector: FloatArray, spaceId: Long?, limit: Int): List<RankedHit> =
            emptyList()

        override suspend fun getRecordsByIds(ids: List<Long>): List<MemoryRecord> = records.filter { it.raw.id in ids }
    }
}
