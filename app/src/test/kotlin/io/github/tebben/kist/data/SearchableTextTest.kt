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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The full-text index holds what the user wrote and Kist read, not "Captured image" or function words. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class SearchableTextTest {

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()
    private val repo get() = app.container.repository

    @Test
    fun `Dutch function words match nothing by themselves`() = runBlocking {
        val note = repo.captureQuickMemory(rawText = "Ik heb er nog een ladder bij", scheduleAsyncEnrichment = false)!!.raw.id
        assertEquals(emptyList<Long>(), repo.searchFtsIds("Hoe heb ik er een?", null, 10))
        assertEquals(listOf(note), repo.searchFtsIds("Waar heb ik de ladder?", null, 10))
    }

    @Test
    fun `upgrade to v15 takes placeholders out of the index and keeps the rest`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val name = "placeholder-upgrade-test.db"
        context.deleteDatabase(name)
        val first = helper(context, name)
        first.writableDatabase.let { db ->
            listOf(
                Triple(1L, "Captured image", "IMG_1.jpg"), Triple(2L, "Saved file", null),
                Triple(3L, "Captured image", null), Triple(4L, "Red bike", "IMG_4.jpg")
            ).forEach { (id, text, media) ->
                db.execSQL(
                    "INSERT INTO raw_memories (id, kind, raw_text, captured_at_iso, captured_date, captured_time, media_name) " +
                        "VALUES (?, 'IMAGE', ?, '2026-12-16T10:00:00', '2026-12-16', '10:00', ?)",
                    arrayOf<Any?>(id, text, media)
                )
                db.execSQL(
                    "INSERT INTO memory_fts (docid, memory_id, raw_text, summary) VALUES (?, ?, ?, 'caption')",
                    arrayOf<Any?>(id, id.toString(), if (id == 3L) "My own words" else listOfNotNull(text, media).joinToString(" "))
                )
            }
            db.execSQL("INSERT INTO memory_user_edits (memory_id, edited_text, edited_at_iso) VALUES (3, 'My own words', 'x')")
            db.version = 14
        }
        first.close()

        val upgraded = helper(context, name)
        val db = upgraded.readableDatabase
        val indexed = db.rawQuery("SELECT docid, raw_text, summary FROM memory_fts ORDER BY docid", null)
            .use { c -> buildList { while (c.moveToNext()) add(Triple(c.getLong(0), c.getString(1), c.getString(2))) } }
        assertEquals(
            listOf(
                Triple(1L, "IMG_1.jpg", "caption"), Triple(2L, "", "caption"),
                Triple(3L, "My own words", "caption"), Triple(4L, "Red bike IMG_4.jpg", "caption")
            ),
            indexed
        )
        val matches = db.rawQuery("SELECT docid FROM memory_fts WHERE memory_fts MATCH 'image*'", null).use { it.count }
        assertEquals(0, matches)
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
