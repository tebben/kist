package io.github.tebben.kist.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.data.KistDatabaseHelper
import io.github.tebben.kist.core.engine.LinkReason
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** ADR 0028: links are the user's own, seen from both memories, and only they or a delete remove one. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class MemoryLinksTest {

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()
    private val repo get() = app.container.repository

    private fun capture(text: String): Long = runBlocking {
        repo.captureQuickMemory(rawText = text, scheduleAsyncEnrichment = false)!!.raw.id
    }

    private fun linked(id: Long): Set<Long> = runBlocking { repo.linkedMemories(id).map { it.raw.id }.toSet() }

    @Test
    fun `a link shows on both memories, does not chain and survives a re-index`() = runBlocking {
        val (a, b, c) = listOf(capture("Dishwasher receipt"), capture("Dishwasher warranty"), capture("Repair visit"))
        repo.linkMemories(b, setOf(a, b))
        repo.linkMemories(c, setOf(b))
        repo.linkMemories(a, setOf(b))
        repo.reindexMemory(b)
        assertEquals(setOf(b), linked(a))
        assertEquals(setOf(a, c), linked(b))
        assertEquals(setOf(b), linked(c))
        assertEquals(mapOf(a to listOf(b), b to listOf(a, c), c to listOf(b)), repo.allLinks().mapValues { it.value.sorted() })
    }

    @Test
    fun `suggestions stop once a pair is linked, dismissed or unlinked`() = runBlocking {
        val order = capture("Dishwasher order SX74HY21CE")
        val (warranty, manual) = listOf(capture("Warranty for sx74hy21ce"), capture("Manual SX-74HY21CE"))
        fun suggested(id: Long) = runBlocking { repo.suggestLinks(id).map { it.first.raw.id }.toSet() }
        assertEquals(setOf(warranty, manual), suggested(order))
        assertEquals(LinkReason.SharedCode("SX74HY21CE"), repo.suggestLinks(order).first().second)

        repo.dismissLinkSuggestion(manual, order)
        assertEquals(setOf(warranty), suggested(order))
        assertEquals(setOf(warranty), suggested(manual))
        repo.linkMemories(order, setOf(warranty))
        repo.dismissLinkSuggestion(order, warranty)
        assertEquals("a dismissal never undoes a link", setOf(warranty), linked(order))
        assertEquals(emptySet<Long>(), suggested(order))
        repo.unlinkMemories(order, warranty)
        assertEquals(emptySet<Long>(), suggested(order))
        // The user can still link a dismissed pair by hand.
        repo.linkMemories(order, setOf(manual))
        assertEquals(setOf(manual), linked(order))
    }

    @Test
    fun `an unlinked pair can be linked again, and a delete takes its links along`() = runBlocking {
        val (a, b) = listOf(capture("Ramen recipe"), capture("Ramen photo"))
        repo.linkMemories(a, setOf(b, 9_999L))
        repo.unlinkMemories(b, a)
        assertEquals(emptySet<Long>(), linked(a))
        assertEquals(emptyList<Long>(), repo.linkedMemoryIds(a))
        repo.linkMemories(b, setOf(a))
        assertEquals(setOf(b), linked(a))
        assertEquals(listOf(b), repo.linkedMemoryIds(a))
        repo.deleteMemory(a)
        assertEquals(emptySet<Long>(), linked(b))
        assertEquals(emptyMap<Long, List<Long>>(), repo.allLinks())
        // Linking to a memory that is gone does nothing.
        repo.linkMemories(b, setOf(a))
        repo.linkMemories(a, setOf(b))
        assertEquals(emptySet<Long>(), linked(b))
    }

    @Test
    fun `upgrading from v15 adds the table and keeps the memories`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "links_upgrade.db"
        helper(context, name).apply {
            writableDatabase.execSQL("DROP TABLE memory_links")
            writableDatabase.execSQL(
                "INSERT INTO raw_memories (id, kind, raw_text, captured_at_iso, captured_date, captured_time) " +
                    "VALUES (1, 'FACT', 'one', 'x', '2026-12-21', '10:00'), (2, 'FACT', 'two', 'x', '2026-12-21', '10:01')"
            )
            writableDatabase.version = 15
        }.close()
        val upgraded = helper(context, name)
        val db = upgraded.writableDatabase
        db.execSQL("INSERT INTO memory_links VALUES (1, 2, 'LINKED', 'x')")
        assertEquals(2, db.rawQuery("SELECT id FROM raw_memories", null).use { it.count })
        assertEquals(1, db.rawQuery("SELECT 1 FROM memory_links WHERE high_id = 2", null).use { it.count })
        upgraded.close()
    }

    private fun helper(context: Context, name: String) =
        object : android.database.sqlite.SQLiteOpenHelper(context, name, null, KistDatabaseHelper.DATABASE_VERSION) {
            private val real = KistDatabaseHelper(context)
            override fun onCreate(db: SQLiteDatabase) = real.onCreate(db)
            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
                real.onUpgrade(db, oldVersion, newVersion)
        }
}
