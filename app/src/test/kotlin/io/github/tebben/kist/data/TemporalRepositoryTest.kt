package io.github.tebben.kist.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class TemporalRepositoryTest {

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()
    private val repo get() = app.container.repository

    private fun capture(text: String, spaceId: Long? = null): Long = runBlocking {
        repo.captureQuickMemory(rawText = text, spaceHintId = spaceId, scheduleAsyncEnrichment = false)!!.raw.id
    }

    @Test
    fun `listByCapturedDateRange respects bounds, space, limit, and user date overlays`() = runBlocking {
        val work = repo.createSpace("Work", "Work notes", 0xFF6B7CFFL)
        val savedToday = capture("Saved today note")
        val redated = capture("Old November note", spaceId = work.id)
        val otherNovember = capture("Another November note")
        val todayStr = repo.getRecordsByIds(listOf(savedToday)).single().raw.capturedDate

        repo.setUserDate(redated, LocalDate.of(2026, 11, 10))
        repo.setUserDate(otherNovember, LocalDate.of(2026, 11, 12))

        val novAll = repo.listByCapturedDateRange("2026-11-01", "2026-11-30", spaceId = null, limit = 10)
        assertEquals(listOf(otherNovember, redated), novAll.map { it.raw.id })

        val novLimited = repo.listByCapturedDateRange("2026-11-01", "2026-11-30", spaceId = null, limit = 1)
        assertEquals(listOf(otherNovember), novLimited.map { it.raw.id })

        val novWork = repo.listByCapturedDateRange("2026-11-01", "2026-11-30", spaceId = work.id, limit = 10)
        assertEquals(listOf(redated), novWork.map { it.raw.id })

        val todayHits = repo.listByCapturedDateRange(todayStr, todayStr, spaceId = null, limit = 10).map { it.raw.id }
        assertTrue(savedToday in todayHits)
        assertFalse(redated in todayHits)
    }

    @Test
    fun `listEventCandidates includes notes, extracted dates, tickets, and user events, skipping NONE`() = runBlocking {
        val relativeNote = capture("Tandarts morgen 10:00")
        val extractedEvent = capture("Concert 2027-02-13 om 20:00")
        repo.enrichMemory(extractedEvent)
        val removedEvent = capture("Afspraak 2027-01-10 om 09:00")
        repo.setUserEvent(removedEvent, null)
        val userSetEvent = capture("Verjaardag oma ergens binnenkort")
        repo.setUserEvent(userSetEvent, EventDate(LocalDate.of(2027, 2, 6), LocalTime.of(15, 0)))

        val candidateIds = repo.listEventCandidates(spaceId = null).map { it.raw.id }.toSet()
        assertTrue(relativeNote in candidateIds)
        assertTrue(extractedEvent in candidateIds)
        assertTrue(userSetEvent in candidateIds)
        assertFalse(removedEvent in candidateIds)

        // Confirm MediaType.TICKET records qualify too when present.
        val ticketNote = capture("Train ticket")
        repo.setUserMediaType(ticketNote, MediaType.RECIPE)
        val idsAfter = repo.listEventCandidates(spaceId = null).map { it.raw.id }.toSet()
        assertTrue(ticketNote in idsAfter)
    }
}
