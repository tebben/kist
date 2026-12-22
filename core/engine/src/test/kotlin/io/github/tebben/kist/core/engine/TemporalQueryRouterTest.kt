package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.RankedHit
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.core.model.Space
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class TemporalQueryRouterTest {

    // Friday 2026-12-18
    private val today = LocalDate.of(2026, 12, 18)
    private val inbox = Space(1L, "INBOX", "Inbox", colorHex = 0xFF62605AL)

    private fun record(
        id: Long,
        kind: MemoryKind,
        text: String,
        capturedDate: String,
        capturedTime: String = "10:00",
        mediaType: MediaType? = null,
        eventDates: List<EventDate> = emptyList(),
        ocrText: String? = null
    ) = MemoryRecord(
        raw = RawMemory(
            id = id,
            code = "MEM·%03d".format(id),
            kind = kind,
            rawText = text,
            mediaRelPath = null,
            capturedAtIso = "${capturedDate}T${capturedTime}:00",
            capturedDate = capturedDate,
            capturedTime = capturedTime,
            exifLocation = null
        ),
        derived = DerivedEnrichment(
            memoryId = id,
            spaceId = inbox.id,
            ocrText = ocrText,
            summary = null,
            structuredFacts = null,
            tags = emptyList(),
            pipelineVersion = 5,
            modelId = "test",
            status = EnrichmentStatus.INDEXED,
            mediaType = mediaType,
            eventDates = eventDates
        ),
        space = inbox
    )

    private val officeParty = record(
        1, MemoryKind.FACT, "Kerstborrel op kantoor vrijdag 18 december 17:00",
        capturedDate = "2026-12-02", eventDates = listOf(EventDate(LocalDate.of(2026, 12, 18), LocalTime.of(17, 0)))
    )
    private val prinsConcert = record(
        2, MemoryKind.FILE, "Concert Lucas Meijer in het Paard",
        capturedDate = "2026-12-11", mediaType = MediaType.TICKET,
        eventDates = listOf(EventDate(LocalDate.of(2026, 12, 20), LocalTime.of(20, 0)))
    )
    private val nsTrain = record(
        3, MemoryKind.FILE, "Trein naar Amsterdam Centraal",
        capturedDate = "2026-12-15", mediaType = MediaType.TICKET,
        eventDates = listOf(EventDate(LocalDate.of(2026, 12, 22), LocalTime.of(8, 14)))
    )
    private val christmasDinner = record(
        4, MemoryKind.FACT, "Kerstdiner bij ons op 25 december",
        capturedDate = "2026-12-17", eventDates = listOf(EventDate(LocalDate.of(2026, 12, 25)))
    )
    private val dentist = record(
        5, MemoryKind.FACT, "Tandarts afspraak do 7 jan om 09:30",
        capturedDate = "2026-12-08", eventDates = listOf(EventDate(LocalDate.of(2027, 1, 7), LocalTime.of(9, 30)))
    )
    private val volkerConcert = record(
        6, MemoryKind.FILE, "Kaartjes Völker in Ziggo Dome",
        capturedDate = "2026-09-02", mediaType = MediaType.TICKET,
        eventDates = listOf(EventDate(LocalDate.of(2027, 2, 13), LocalTime.of(20, 0))),
        ocrText = "Ticketmaster\nVÖLKER - Live in Ziggo Dome\nZa 13 feb 2027 20:00"
    )
    private val yesterdayPhoto = record(
        7, MemoryKind.PHOTO, "Geparkeerd P3 rij F",
        capturedDate = "2026-12-17", capturedTime = "08:31", mediaType = MediaType.PHOTO
    )
    private val lastWeekNote = record(
        8, MemoryKind.FACT, "Retro: stoppen met deployen op vrijdag",
        capturedDate = "2026-12-10", capturedTime = "15:45"
    )
    private val thisMonthNote = record(
        9, MemoryKind.FACT, "Tips Lissabon van Lotte",
        capturedDate = "2026-12-02", capturedTime = "20:30"
    )
    private val pastConcert = record(
        10, MemoryKind.PHOTO, "De Vlinders in 013, wat een concert",
        capturedDate = "2026-04-11", mediaType = MediaType.PHOTO
    )

    private val vault = listOf(
        officeParty, prinsConcert, nsTrain, christmasDinner, dentist,
        volkerConcert, yesterdayPhoto, lastWeekNote, thisMonthNote, pastConcert
    )

    private val source = object : MemorySearchSource {
        override suspend fun searchFtsIds(query: String, spaceId: Long?, limit: Int) = emptyList<Long>()
        override suspend fun scoreAllVectors(queryVector: FloatArray, spaceId: Long?, limit: Int) = emptyList<RankedHit>()
        override suspend fun getRecordsByIds(ids: List<Long>) = vault.filter { it.raw.id in ids }
        override suspend fun listByCapturedDateRange(startDateIso: String, endDateIso: String, spaceId: Long?, limit: Int) =
            vault.filter { it.raw.capturedDate in startDateIso..endDateIso }
                .sortedWith(compareByDescending<MemoryRecord> { it.raw.capturedDate }.thenByDescending { it.raw.capturedTime })
                .take(limit)
        override suspend fun listEventCandidates(spaceId: Long?) =
            vault.filter { it.derived.eventDates.isNotEmpty() || it.mediaType == MediaType.TICKET || it.raw.kind == MemoryKind.FACT }
    }

    @Test
    fun `classifies and resolves Dutch and English agenda queries`() = runBlocking {
        val todayPlan = TemporalQueryRouter.resolve("Wat staat er vandaag op de planning?", today, null, source)
        assertNotNull(todayPlan)
        assertEquals(listOf(officeParty.raw.id), todayPlan!!.records.map { it.raw.id })
        assertTrue(todayPlan.hints.any { it.contains("MEM·001") })

        val weekend = TemporalQueryRouter.resolve("What's coming up this weekend?", today, null, source)
        assertNotNull(weekend)
        assertEquals(listOf(prinsConcert.raw.id), weekend!!.records.map { it.raw.id })
        assertTrue(weekend.hints.any { it.contains("2026-12-20 20:00") })

        val thisWeek = TemporalQueryRouter.resolve("Wat staat er deze week op de planning?", today, null, source)
        assertNotNull(thisWeek)
        assertEquals(listOf(officeParty.raw.id, prinsConcert.raw.id), thisWeek!!.records.map { it.raw.id })

        val nextWeek = TemporalQueryRouter.resolve("Welke afspraken heb ik volgende week?", today, null, source)
        assertNotNull(nextWeek)
        assertEquals(listOf(nsTrain.raw.id, christmasDinner.raw.id), nextWeek!!.records.map { it.raw.id })

        val nextAppt = TemporalQueryRouter.resolve("When is my next appointment?", today, null, source)
        assertNotNull(nextAppt)
        assertEquals(officeParty.raw.id, nextAppt!!.records.first().raw.id)
        assertTrue((nextAppt.intent as TemporalIntent.Agenda).nextOnly)

        val nextApptNl = TemporalQueryRouter.resolve("Wanneer is mijn volgende afspraak?", today, null, source)
        assertNotNull(nextApptNl)
        assertTrue((nextApptNl!!.intent as TemporalIntent.Agenda).nextOnly)

        val concerts = TemporalQueryRouter.resolve("Which concerts do I have coming up?", today, null, source)
        assertNotNull(concerts)
        assertEquals(listOf(prinsConcert.raw.id, volkerConcert.raw.id), concerts!!.records.map { it.raw.id })
    }

    @Test
    fun `classifies and resolves capture-window queries in Dutch and English`() = runBlocking {
        val yesterdayNl = TemporalQueryRouter.resolve("Wat heb ik gisteren opgeslagen?", today, null, source)
        assertNotNull(yesterdayNl)
        assertEquals(setOf(christmasDinner.raw.id, yesterdayPhoto.raw.id), yesterdayNl!!.records.map { it.raw.id }.toSet())
        assertTrue(yesterdayNl.hints.first().contains("2026-12-17"))

        val yesterdayEn = TemporalQueryRouter.resolve("What did I save yesterday?", today, null, source)
        assertNotNull(yesterdayEn)
        assertEquals(setOf(christmasDinner.raw.id, yesterdayPhoto.raw.id), yesterdayEn!!.records.map { it.raw.id }.toSet())

        val lastWeek = TemporalQueryRouter.resolve("What did I save last week?", today, null, source)
        assertNotNull(lastWeek)
        assertEquals(listOf(prinsConcert.raw.id, lastWeekNote.raw.id, dentist.raw.id), lastWeek!!.records.map { it.raw.id })

        val notesThisMonth = TemporalQueryRouter.resolve("What notes did I write this month?", today, null, source)
        assertNotNull(notesThisMonth)
        assertEquals(CaptureKindFilter.NOTES, (notesThisMonth!!.intent as TemporalIntent.CaptureWindow).kindFilter)
        assertTrue(notesThisMonth.records.all { it.raw.kind == MemoryKind.FACT })
        assertTrue(notesThisMonth.records.any { it.raw.id == lastWeekNote.raw.id })
    }

    @Test
    fun `days named by date or weekday reach the agenda and capture routes`() = runBlocking {
        val christmas = TemporalQueryRouter.resolve("Welke afspraken heb ik op 25 december?", today, null, source)!!
        assertEquals(listOf(christmasDinner.raw.id), christmas.records.map { it.raw.id })
        assertTrue(christmas.isWholeQuestion)
        val tuesday = TemporalQueryRouter.resolve("Which appointments do I have on Tuesday?", today, null, source)!!
        assertEquals(listOf(nsTrain.raw.id), tuesday.records.map { it.raw.id })
        val saved = TemporalQueryRouter.resolve("Wat heb ik op 10 december opgeslagen?", today, null, source)!!
        assertEquals(listOf(lastWeekNote.raw.id), saved.records.map { it.raw.id })
    }

    @Test
    fun `the prompt names the same date as Calendar for a relative day in a note`() {
        val note = record(20, MemoryKind.FACT, "Tandarts morgen 10:00", capturedDate = "2026-12-14")
        assertEquals("2026-12-15 10:00", GroundedPromptBuilder.datesFor(note, today).single().label)
        val prompt = GroundedPromptBuilder.buildPrompt("When was the dentist?", today, listOf(note))
        assertTrue(prompt.contains("Dates named: 2026-12-15 10:00 (Tuesday)"))
    }

    @Test
    fun `long records are excerpted around what a follow-up refers to`() {
        val filler = "Algemene voorwaarden en overige bepalingen van de leverancier. "
        val manual = record(
            21, MemoryKind.FILE, "", capturedDate = "2026-12-01",
            ocrText = filler.repeat(60) + "\n\nVaatwasser onderhoud: het filter kost 24,95 per stuk.\n\n" + filler.repeat(60)
        )
        val prompt = GroundedPromptBuilder.buildPrompt(
            "En hoeveel kost die?", today, listOf(manual), passageQuery = "En hoeveel kost die? Welk filter hoort bij de vaatwasser?"
        )
        assertTrue(prompt.contains("24,95"))
        assertTrue(prompt.trimEnd().endsWith("Question: En hoeveel kost die?"))
    }

    @Test
    fun `a saved answer is no source while the memories it cites exist`() = runBlocking {
        fun saved(id: Long, sources: List<Pair<String, String>>) = record(
            id, MemoryKind.FACT, AskConversation.answerMemoryText("When is the dentist?", "On 2026-12-21 at 11:00.", sources), "2026-12-18"
        )
        val wrong = saved(30, listOf("MEM·005" to "Tandarts"))
        val orphan = saved(31, listOf("MEM·404" to "Deleted"))
        val unsourced = saved(32, emptyList())
        val edited = wrong.copy(raw = wrong.raw.copy(id = 33, editedText = wrong.raw.text + "\nChecked with the dentist."))
        val own = record(34, MemoryKind.FACT, "Q: wat neem ik mee?\nA: wijn", "2026-12-18")
        val all = listOf(wrong, orphan, unsourced, edited, own, dentist)
        assertEquals(listOf(31L, 33L, 34L, 5L), AskConversation.withoutSavedAnswers(all, source).map { it.raw.id })

        val searching = object : MemorySearchSource by source {
            override suspend fun searchFtsIds(query: String, spaceId: Long?, limit: Int) = listOf(30L, 5L)
            override suspend fun getRecordsByIds(ids: List<Long>) = (vault + all).distinctBy { it.raw.id }.filter { it.raw.id in ids }
            override suspend fun listEventCandidates(spaceId: Long?) = vault + wrong
        }
        val pipeline = HybridRecallPipeline(searching, LocalHeuristicEmbeddingEngine(), StubLlmEngine())
        assertEquals(listOf(5L), pipeline.retrieveTopCandidates("dentist", null, 5).map { it.raw.id })
        val agenda = TemporalQueryRouter.resolve("Welke afspraken heb ik volgende week?", today, null, searching)!!
        assertTrue(agenda.records.none { it.raw.id == 30L })
    }

    @Test
    fun `a topic no event is about leaves the places to search`() = runBlocking {
        val missed = TemporalQueryRouter.resolve("Wat staat er gepland voor de badkamer?", today, null, source)!!
        assertTrue(missed.records.isEmpty())
        assertTrue(!missed.isWholeQuestion)
        assertTrue(missed.hinted.isNotEmpty())
        assertNotNull(TemporalQueryRouter.classify("What's on my calendar?", today))
        assertNotNull(TemporalQueryRouter.classify("What's on this weekend?", today))
    }

    @Test
    fun `agenda records never push out the best search hits when a topic is named`() = runBlocking {
        val searching = object : MemorySearchSource by source {
            override suspend fun searchFtsIds(query: String, spaceId: Long?, limit: Int) = listOf(9L, 8L, 7L)
        }
        var prompted = emptyList<MemoryRecord>()
        HybridRecallPipeline(searching, LocalHeuristicEmbeddingEngine(), StubLlmEngine())
            .ask("Which concerts do I have coming up?", today, topK = 3, onCandidates = { prompted = it })
        assertEquals(listOf(2L, 9L, 8L), prompted.map { it.raw.id })
    }

    @Test
    fun `does not hijack spending or specific-topic queries`() {
        val nonTemporal = listOf(
            "How much did I spend at AH this month?",
            "Hoeveel heb ik deze maand bij Albert Heijn uitgegeven?",
            "What did I buy at Gamma in November?",
            "When did we buy the dishwasher?",
            "What did we decide in last week's retro?",
            "Where did I park yesterday?",
            "Wie heb ik gisteren gebeld?",
            "Wat moest ik vandaag nog bestellen?",
            "What did I do in Amsterdam last weekend?",
            "Who am I going to the Völker concert with?",
            "When is my mom's birthday and what will be her age?",
            "When did we go to the Rijksmuseum?",
            "Hoe laat begint het concert in het Paard?",
            "What's on the whiteboard?",
            "What's on the guest wifi note?"
        )
        for (q in nonTemporal) {
            assertNull("Expected router to leave '$q' to normal retrieval", TemporalQueryRouter.classify(q, today))
        }
    }

    @Test
    fun `a busy week is counted in full, and a kind that is missing is not replaced by another`() = runBlocking {
        val notes = (1L..40L).map { record(it, MemoryKind.FACT, "Notitie $it", capturedDate = "2026-12-17") }
        val photo = record(41, MemoryKind.PHOTO, "Strand", capturedDate = "2026-12-16", mediaType = MediaType.PHOTO)
        fun over(records: List<MemoryRecord>) = object : MemorySearchSource by source {
            override suspend fun listByCapturedDateRange(startDateIso: String, endDateIso: String, spaceId: Long?, limit: Int) =
                records.filter { it.raw.capturedDate in startDateIso..endDateIso }.take(limit)
        }
        val question = "Which photos did I save this week?"
        assertEquals(listOf(41L), TemporalQueryRouter.resolve(question, today, null, over(notes + photo))!!.records.map { it.raw.id })
        assertTrue(TemporalQueryRouter.resolve(question, today, null, over(notes))!!.records.isEmpty())
        val all = TemporalQueryRouter.resolve("What did I save this week?", today, null, over(notes))!!
        assertTrue(all.toString(), all.hints.any { "40" in it })
    }
}
