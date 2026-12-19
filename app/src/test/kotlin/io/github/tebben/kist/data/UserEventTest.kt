package io.github.tebben.kist.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.engine.EventResolver
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime

/** ADR 0023: the user's event fix is an overlay; the text stays, and re-index never brings a removed event back. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class UserEventTest {

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()
    private val repo get() = app.container.repository
    private val today = LocalDate.of(2026, 12, 19)

    private fun capture(text: String): Long = runBlocking {
        repo.captureQuickMemory(rawText = text, scheduleAsyncEnrichment = false)!!.raw.id
    }

    @Test
    fun `not an event survives a re-index and undo brings the detected date back`() = runBlocking {
        val id = capture("Tandarts 2027-01-12 09:30")
        assertEquals(LocalDate.of(2027, 1, 12), EventResolver.resolve(repo.getRecordsByIds(listOf(id)).single(), today)!!.start.date)

        repo.setUserEvent(id, null)
        repo.reindexMemory(id)
        val removed = repo.getRecordsByIds(listOf(id)).single()
        assertNull(EventResolver.resolve(removed, today))
        assertEquals("Tandarts 2027-01-12 09:30", removed.raw.text)

        val undone = repo.resetUserEvent(id)!!
        assertEquals(LocalDate.of(2027, 1, 12), EventResolver.resolve(undone, today)!!.start.date)
    }

    @Test
    fun `a set date wins over the text and is marked as yours`() = runBlocking {
        val id = capture("Verjaardag oma, ergens in februari")
        assertNull(EventResolver.resolve(repo.getRecordsByIds(listOf(id)).single(), today))

        val set = repo.setUserEvent(id, EventDate(LocalDate.of(2027, 2, 6), LocalTime.of(15, 0)))!!
        repo.reindexMemory(id)
        val event = EventResolver.resolve(repo.getRecordsByIds(listOf(id)).single(), today)!!
        assertEquals(EventDate(LocalDate.of(2027, 2, 6), LocalTime.of(15, 0)), event.start)
        assertTrue(event.isSetByUser)
        assertEquals(set.raw.text, "Verjaardag oma, ergens in februari")
    }

    @Test
    fun `suggestions offer future dates and both readings of an ambiguous one`() = runBlocking {
        val id = capture("Concert 02-03-2027 20:00, besteld 15-01-2027")
        val record = repo.getRecordsByIds(listOf(id)).single()
        val suggestions = EventResolver.suggestions(record, current = null, today = today)
        val first = suggestions.first()
        assertEquals(LocalDate.of(2027, 3, 2), first.date)
        assertTrue(suggestions.any { it.alternate == LocalDate.of(2027, 2, 3) })
        assertTrue(suggestions.any { it.date == LocalDate.of(2027, 1, 15) })
    }
}
