package io.github.tebben.kist.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.model.DateSource
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate

/** ADR 0022: moving a memory to another day is an overlay; Stream order and positions follow it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class UserDateTest {

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()
    private val repo get() = app.container.repository

    private fun capture(text: String): Long = runBlocking {
        repo.captureQuickMemory(rawText = text, scheduleAsyncEnrichment = false)!!.raw.id
    }

    @Test
    fun `a moved memory sorts by its new day and keeps the saved day`() = runBlocking {
        val tiles = capture("Badkamertegels, Factuurdatum 02-01-2026")
        val second = capture("koffie")
        val third = capture("brood")
        val savedDay = repo.getRecordsByIds(listOf(tiles)).single().raw.capturedDate

        val moved = repo.setUserDate(tiles, LocalDate.of(2025, 3, 14))!!
        assertEquals("2025-03-14", moved.raw.capturedDate)
        assertEquals(savedDay, moved.raw.originalDate)
        assertTrue(moved.raw.isRedated)
        // raw_memories is never rewritten.
        app.container.dbHelper.readableDatabase
            .rawQuery("SELECT captured_date FROM raw_memories WHERE id = ?", arrayOf(tiles.toString()))
            .use { c -> c.moveToFirst(); assertEquals(savedDay, c.getString(0)) }

        assertEquals(listOf(third, second, tiles), repo.listRecentMemories(10).map { it.raw.id }.filter { it in setOf(tiles, second, third) })
        assertEquals(third, repo.listRecentMemories(1).single().raw.id)
        val all = repo.listRecentMemories(100).map { it.raw.id }
        assertEquals(all.indexOf(tiles), repo.streamPositionOf(tiles))

        val reset = repo.setUserDate(tiles, null)!!
        assertEquals(savedDay, reset.raw.capturedDate)
        assertFalse(reset.raw.isRedated)
        assertNull(reset.raw.originalDate)
    }

    @Test
    fun `picking the saved day removes the overlay`() = runBlocking {
        val id = capture("notitie")
        val saved = LocalDate.parse(repo.getRecordsByIds(listOf(id)).single().raw.capturedDate)
        repo.setUserDate(id, saved.minusDays(3))
        assertFalse(repo.setUserDate(id, saved)!!.raw.isRedated)
    }

    @Test
    fun `suggestions read a dutch invoice date day-first`() = runBlocking {
        val id = capture("Badkamertegels\nFactuurdatum: 02-01-2026\nVervaldatum: 16-01-2026")
        val record = repo.getRecordsByIds(listOf(id)).single()
        val suggestions = repo.dateSuggestions(record, today = LocalDate.of(2026, 12, 19))
        val first = suggestions.first()
        assertEquals(LocalDate.of(2026, 1, 2), first.date)
        assertEquals(LocalDate.of(2026, 2, 1), first.alternate)
        assertEquals(DateSource.LABELLED, first.source)
        assertEquals(LocalDate.of(2026, 1, 16), suggestions[1].date)
    }
}
