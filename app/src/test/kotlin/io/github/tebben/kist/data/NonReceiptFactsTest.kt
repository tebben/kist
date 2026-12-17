package io.github.tebben.kist.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.data.KistDatabaseHelper
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Only receipts carry `structured_facts`; other memories used to store a cut-off excerpt of their own text. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class NonReceiptFactsTest {

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()
    private val repo get() = app.container.repository

    @Test
    fun `a note gets no facts and nothing in the facts search column`() = runBlocking {
        val id = repo.captureQuickMemory(
            rawText = "Mom was born on 1964-05-12, birthday dinner at De Kas",
            scheduleAsyncEnrichment = false
        )!!.raw.id
        repo.enrichMemory(id)

        assertNull(repo.getRecordsByIds(listOf(id)).single().derived.structuredFacts)
        val db = app.container.dbHelper.readableDatabase
        db.rawQuery("SELECT structured_facts FROM memory_fts WHERE docid = ?", arrayOf(id.toString())).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("", c.getString(0))
        }
        // The note is still found on its own words.
        assertEquals(listOf(id), repo.searchFtsIds("kas", null, 10))
    }

    @Test
    fun `upgrade to v9 clears excerpt facts but keeps receipt facts`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val name = "facts-upgrade-test.db"
        context.deleteDatabase(name)
        val first = helper(context, name)
        first.writableDatabase.let { db ->
            listOf(
                Triple(1L, null, "Dentist appointment 2026-12-22 at 09:30, Dr. · 2026-12-22"),
                Triple(2L, "PHOTO", "MENU PIZZERIA DA MICHELE NAPOLI MARGHERITA"),
                Triple(3L, "RECEIPT", "Albert Heijn · € 23,47 · 2026-12-16")
            ).forEach { (id, type, facts) ->
                db.execSQL(
                    "INSERT INTO raw_memories (id, kind, raw_text, captured_at_iso, captured_date, captured_time) " +
                        "VALUES ($id, 'FACT', 'memory $id', '2026-12-16T10:00:00', '2026-12-16', '10:00')"
                )
                db.execSQL(
                    "INSERT INTO derived_enrichments (memory_id, space_id, structured_facts, tags_json, " +
                        "pipeline_version, model_id, status, updated_at_iso, media_type) " +
                        "VALUES (?, 1, ?, '[]', 3, 'm', 'INDEXED', 'x', ?)",
                    arrayOf<Any?>(id, facts, type)
                )
                db.execSQL(
                    "INSERT INTO memory_fts (docid, memory_id, raw_text, structured_facts) VALUES (?, ?, ?, ?)",
                    arrayOf<Any?>(id, id.toString(), "memory $id", facts)
                )
            }
            db.version = 8
        }
        first.close()

        val upgraded = helper(context, name)
        val db = upgraded.readableDatabase
        val stored = db.rawQuery("SELECT memory_id, structured_facts FROM derived_enrichments ORDER BY memory_id", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) } }
        assertEquals(listOf(1L to null, 2L to null, 3L to "Albert Heijn · € 23,47 · 2026-12-16"), stored)
        val indexed = db.rawQuery("SELECT docid, structured_facts FROM memory_fts ORDER BY docid", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) } }
        assertEquals(listOf(1L to "", 2L to "", 3L to "Albert Heijn · € 23,47 · 2026-12-16"), indexed)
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
