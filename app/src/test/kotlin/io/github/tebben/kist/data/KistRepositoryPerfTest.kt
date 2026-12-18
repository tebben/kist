package io.github.tebben.kist.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.data.KistDatabaseHelper
import io.github.tebben.kist.core.data.KistRepository
import io.github.tebben.kist.core.data.VectorCodec
import io.github.tebben.kist.core.engine.EmbeddingEngine
import io.github.tebben.kist.core.engine.LocalHeuristicEmbeddingEngine
import io.github.tebben.kist.core.engine.StubOcrEngine
import io.github.tebben.kist.core.model.HybridRanker
import io.github.tebben.kist.core.model.VaultFilter
import io.github.tebben.kist.core.model.VectorKind
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Schema v7 (indexes, `docid = memory_id` full-text rows), ranked word search, and the change signal. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class KistRepositoryPerfTest {

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()
    private val repo get() = app.container.repository

    private fun capture(text: String): Long = runBlocking {
        val id = repo.captureQuickMemory(rawText = text, scheduleAsyncEnrichment = false)!!.raw.id
        repo.enrichMemory(id)
        id
    }

    @Test
    fun `word search returns the best match, not the oldest rows`() = runBlocking {
        repeat(40) { capture("weekly groceries note $it with albert somewhere in the middle of the text") }
        val best = capture("albert heijn bon albert heijn")

        val ids = repo.searchFtsIds("albert heijn", spaceId = null, limit = 30)

        assertEquals(30, ids.size)
        assertEquals(best, ids.first())
    }

    @Test
    fun `full-text rows are keyed by memory id and follow edits and deletes`() = runBlocking {
        val id = capture("paspoort verlopen")
        repo.editMemoryText(id, "rijbewijs verlopen")
        val db = app.container.dbHelper.readableDatabase
        db.rawQuery("SELECT docid FROM memory_fts", null).use { c ->
            assertEquals(1, c.count)
            c.moveToFirst()
            assertEquals(id, c.getLong(0))
        }
        assertTrue(repo.searchFtsIds("paspoort", null, 10).isEmpty())
        assertEquals(listOf(id), repo.searchFtsIds("rijbewijs", null, 10))

        repo.deleteMemory(id)
        assertTrue(repo.searchFtsIds("rijbewijs", null, 10).isEmpty())
    }

    @Test
    fun `every write bumps the change signal`() = runBlocking {
        val start = repo.changes.value
        val id = capture("tandarts dinsdag")
        val afterCapture = repo.changes.value
        assertTrue(afterCapture >= start + 2) // capture + fast pass
        repo.deleteMemory(id)
        assertTrue(repo.changes.value > afterCapture)
    }

    @Test
    fun `database runs in real WAL mode so reads do not wait for writes`() {
        val db = app.container.dbHelper.writableDatabase
        assertTrue(db.isWriteAheadLoggingEnabled)
        val mode = db.rawQuery("PRAGMA journal_mode", null).use { c -> c.moveToFirst(); c.getString(0) }
        assertEquals("wal", mode.lowercase())
    }

    @Test
    fun `the same search query is embedded once`() = runBlocking {
        val counting = CountingEmbeddingEngine()
        val container = app.container
        val repo = KistRepository(
            context = app,
            dbHelper = container.dbHelper,
            mediaManager = container.mediaManager,
            embeddingEngine = counting,
            ocrEngine = StubOcrEngine()
        )
        repo.searchVault(query = "fiets reparatie")
        repo.searchVault(query = "fiets reparatie")
        repo.searchVault(query = "  fiets reparatie ")
        assertEquals(1, counting.queryCalls)
        repo.searchVault(query = "tandarts")
        assertEquals(2, counting.queryCalls)
    }

    @Test
    fun `vector search sees new, deleted and moved memories`() = runBlocking {
        val first = capture("fietsband geplakt bij de fietsenmaker")
        val query = app.container.embeddingEngine.embedQuery("fietsband fietsenmaker")
        val model = app.container.embeddingEngine.modelId
        fun ids(spaceId: Long? = null) = runBlocking {
            repo.scoreVectors(model, VectorKind.TEXT, query, spaceId, limit = 10).map { it.memoryId }
        }
        assertEquals(listOf(first), ids())

        // Served from the in-memory set now; a new write has to show up.
        val second = capture("fietsband vervangen, fietsenmaker om de hoek")
        assertTrue(ids().toString(), second in ids())

        val space = repo.createSpace("Fiets", "", 0xFF00FF00)
        repo.assignMemorySpace(second, space.id)
        assertEquals(listOf(second), ids(space.id))

        repo.deleteMemory(second)
        assertEquals(listOf(first), ids())
    }

    @Test
    fun `filtered browsing in the database matches filtering every memory`() = runBlocking {
        capture("boodschappen: melk, eieren")
        capture("tandarts op 2099-03-14 om 09:30")
        capture("verjaardag oma 2001-05-02")
        val picked = capture("kassabon bakker")
        val db = app.container.dbHelper.writableDatabase
        db.execSQL("INSERT INTO memory_user_types (memory_id, media_type, set_at_iso) VALUES ($picked, 'RECEIPT', 'x')")
        val kept = capture("pannenkoeken recept")
        db.execSQL("INSERT INTO memory_user_types (memory_id, media_type, set_at_iso) VALUES ($kept, 'NOTE', 'x')")

        val today = java.time.LocalDate.of(2026, 12, 17)
        val all = repo.searchVault(today = today).records
        for (filter in VaultFilter.entries) {
            val expected = all.filter { filter.matches(it, today) }.map { it.raw.id }
            val actual = repo.searchVault(filter = filter, today = today).records.map { it.raw.id }
            // UPCOMING re-sorts by date; the rest keep the newest-first order.
            if (filter == VaultFilter.UPCOMING) assertEquals(filter.name, expected.sorted(), actual.sorted())
            else assertEquals(filter.name, expected, actual)
        }
        assertTrue(picked in repo.searchVault(filter = VaultFilter.RECEIPTS, today = today).records.map { it.raw.id })
        assertTrue(kept in repo.searchVault(filter = VaultFilter.NOTES, today = today).records.map { it.raw.id })
    }

    @Test
    fun `v10 indexes serve the duplicate check and the place filter`() {
        val db = app.container.dbHelper.readableDatabase
        fun plan(sql: String) = db.rawQuery("EXPLAIN QUERY PLAN $sql", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(3)) } }.joinToString(" | ")
        val sha = plan("SELECT memory_id FROM derived_enrichments WHERE media_sha256 = 'x' AND memory_id != 1")
        assertTrue(sha, "idx_derived_sha" in sha)
        val place = plan("SELECT memory_id FROM memory_places WHERE known_place_id = 1")
        assertTrue(place, "idx_places_known" in place)
    }

    @Test
    fun `receipts are found by detected type and by the user's pick`() = runBlocking {
        val note = capture("boodschappen lijstje melk eieren")
        val picked = capture("bon van de bakker")
        // A photo the user re-typed as a receipt; the note text keeps detection from calling it one.
        app.container.dbHelper.writableDatabase.execSQL(
            "INSERT INTO memory_user_types (memory_id, media_type, set_at_iso) VALUES ($picked, 'RECEIPT', 'x')"
        )

        val receipts = repo.listReceipts(null).map { it.raw.id }

        assertTrue(receipts.toString(), picked in receipts)
        assertFalse(receipts.toString(), note in receipts)
    }

    @Test
    fun `stream order uses the captured-date index`() {
        val db = app.container.dbHelper.readableDatabase
        val plan = db.rawQuery(
            "EXPLAIN QUERY PLAN SELECT r.id FROM raw_memories r " +
                "ORDER BY r.captured_date DESC, r.captured_time DESC, r.id DESC LIMIT 60",
            null
        ).use { c -> buildList { while (c.moveToNext()) add(c.getString(3)) } }.joinToString(" | ")
        assertTrue(plan, "idx_raw_memories_captured" in plan)
        assertFalse(plan, "TEMP B-TREE" in plan)
    }

    @Test
    fun `upgrade from v4 rekeys existing full-text rows`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val name = "upgrade-test.db"
        context.deleteDatabase(name)
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name), null).use { db ->
            V4_SCHEMA.forEach(db::execSQL)
            db.execSQL("INSERT INTO spaces (id, code, name, color_hex, created_at_iso) VALUES (1, 'INBOX', 'Inbox', 0, 'x')")
            listOf(10L to "oud bonnetje", 11L to "concert ticket").forEach { (id, text) ->
                db.execSQL(
                    "INSERT INTO raw_memories (id, kind, raw_text, captured_at_iso, captured_date, captured_time) " +
                        "VALUES ($id, 'FACT', '$text', '2026-01-01T10:00:00', '2026-01-01', '10:00')"
                )
                db.execSQL(
                    "INSERT INTO derived_enrichments (memory_id, space_id, tags_json, pipeline_version, model_id, " +
                        "status, updated_at_iso) VALUES ($id, 1, '[]', 3, 'm', 'INDEXED', 'x')"
                )
            }
            // v4 rows: auto-assigned docids (1, 2, 3), a stale duplicate for memory 10, and an orphan.
            db.execSQL("INSERT INTO memory_fts (memory_id, raw_text) VALUES ('10', 'stale text')")
            db.execSQL("INSERT INTO memory_fts (memory_id, raw_text) VALUES ('11', 'concert ticket')")
            db.execSQL("INSERT INTO memory_fts (memory_id, raw_text) VALUES ('10', 'oud bonnetje')")
            db.execSQL("INSERT INTO memory_fts (memory_id, raw_text) VALUES ('99', 'orphan')")
            db.execSQL("INSERT INTO memory_vectors (memory_id, dimensions, model_id, vector_blob) VALUES (10, 2, 'old-model', x'0000803F00000000')")
            db.version = 4
        }

        val helper = object : android.database.sqlite.SQLiteOpenHelper(context, name, null, KistDatabaseHelper.DATABASE_VERSION) {
            private val real = KistDatabaseHelper(context)
            override fun onCreate(db: SQLiteDatabase) = real.onCreate(db)
            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
                real.onUpgrade(db, oldVersion, newVersion)
        }
        val db = helper.readableDatabase
        val rows = db.rawQuery("SELECT docid, raw_text FROM memory_fts ORDER BY docid", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) }
        }
        assertEquals(listOf(10L to "oud bonnetje", 11L to "concert ticket"), rows)
        val indexes = db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'index'", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        assertTrue(indexes.toString(), "idx_raw_memories_captured" in indexes && "idx_derived_status" in indexes)
        // v8 (ADR 0016): the old vector is kept as a TEXT vector, and a second model can sit beside it.
        // v11 (ADR 0020): the legacy float32 BLOB was compacted in-place to symmetric int8.
        val vectors = db.rawQuery("SELECT memory_id, model_id, kind, dimensions, vector_blob FROM memory_vectors", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val blob = c.getBlob(4)
                    assertTrue(VectorCodec.isQuantizedInt8(blob, c.getInt(3)))
                    val decoded = VectorCodec.fromBytes(blob, c.getInt(3))
                    assertEquals(1f, decoded[0], 0.01f)
                    assertEquals(0f, decoded[1], 0.01f)
                    add(listOf(c.getLong(0), c.getString(1), c.getString(2), c.getInt(3)))
                }
            }
        }
        assertEquals(listOf(listOf(10L, "old-model", "TEXT", 2)), vectors)
        db.execSQL("INSERT INTO memory_vectors (memory_id, model_id, kind, dimensions, vector_blob) VALUES (10, 'new-model', 'IMAGE', 2, x'00')")
        assertTrue(indexes.toString(), "idx_vectors_model_kind" in indexes)
        helper.close()
    }

    @Test
    fun `upgrade from v10 compacts 768-dim float32 vectors in-place without touching raw memories`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val name = "upgrade-v10-vectors.db"
        context.deleteDatabase(name)
        val rng = java.util.Random(99L)
        val original = FloatArray(768) { rng.nextGaussian().toFloat() }
        val legacyBlob = VectorCodec.toFloat32Bytes(original)
        val alreadyCompact = VectorCodec.toBytes(original)
        assertEquals(3_072, legacyBlob.size)
        assertEquals(775, alreadyCompact.size)

        // Seed a v10 database by letting KistDatabaseHelper create the schema, then downgrading user_version to 10.
        val seedHelper = object : android.database.sqlite.SQLiteOpenHelper(context, name, null, 10) {
            private val real = KistDatabaseHelper(context)
            override fun onCreate(db: SQLiteDatabase) = real.onCreate(db)
            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        seedHelper.writableDatabase.use { db ->
            db.execSQL(
                "INSERT INTO raw_memories (id, kind, raw_text, captured_at_iso, captured_date, captured_time) " +
                    "VALUES (1, 'FACT', 'keep raw text intact', '2026-12-18T10:00:00', '2026-12-18', '10:00')"
            )
            db.execSQL(
                "INSERT INTO memory_vectors (memory_id, model_id, kind, dimensions, vector_blob) VALUES (1, 'eg2', 'TEXT', 768, ?)",
                arrayOf(legacyBlob)
            )
            db.execSQL(
                "INSERT INTO memory_vectors (memory_id, model_id, kind, dimensions, vector_blob) VALUES (1, 'eg2', 'IMAGE', 768, ?)",
                arrayOf(alreadyCompact)
            )
        }
        seedHelper.close()

        val upgradeHelper = object : android.database.sqlite.SQLiteOpenHelper(context, name, null, KistDatabaseHelper.DATABASE_VERSION) {
            private val real = KistDatabaseHelper(context)
            override fun onCreate(db: SQLiteDatabase) = real.onCreate(db)
            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
                real.onUpgrade(db, oldVersion, newVersion)
        }
        val db = upgradeHelper.readableDatabase
        val rawText = db.rawQuery("SELECT raw_text FROM raw_memories WHERE id = 1", null).use { c ->
            c.moveToFirst(); c.getString(0)
        }
        assertEquals("keep raw text intact", rawText)

        db.rawQuery("SELECT kind, vector_blob FROM memory_vectors WHERE memory_id = 1 ORDER BY kind", null).use { c ->
            var rows = 0
            while (c.moveToNext()) {
                rows++
                val blob = c.getBlob(1)
                assertEquals(775, blob.size)
                assertTrue(VectorCodec.isQuantizedInt8(blob, 768))
                val restored = VectorCodec.fromBytes(blob, 768)
                assertEquals(1f, HybridRanker.cosineSimilarity(original, restored), 0.002f)
            }
            assertEquals(2, rows)
        }
        upgradeHelper.close()
    }

    private class CountingEmbeddingEngine : EmbeddingEngine {
        private val inner = LocalHeuristicEmbeddingEngine()
        var queryCalls = 0
        override val modelId: String get() = inner.modelId
        override val dimensions: Int get() = inner.dimensions
        override val isReady: Boolean get() = true
        override suspend fun embedDocument(text: String): FloatArray = inner.embedDocument(text)
        override suspend fun embedQuery(query: String): FloatArray {
            queryCalls++
            return inner.embedQuery(query)
        }
    }

    private companion object {
        val V4_SCHEMA = listOf(
            "CREATE TABLE spaces (id INTEGER PRIMARY KEY AUTOINCREMENT, code TEXT NOT NULL UNIQUE, name TEXT NOT NULL, " +
                "description TEXT NOT NULL DEFAULT '', color_hex INTEGER NOT NULL, created_at_iso TEXT NOT NULL)",
            "CREATE TABLE raw_memories (id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, raw_text TEXT NOT NULL, " +
                "media_rel_path TEXT, captured_at_iso TEXT NOT NULL, captured_date TEXT NOT NULL, " +
                "captured_time TEXT NOT NULL, exif_location TEXT, media_name TEXT)",
            "CREATE TABLE memory_user_edits (memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE, " +
                "edited_text TEXT NOT NULL, edited_at_iso TEXT NOT NULL)",
            "CREATE TABLE memory_user_types (memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE, " +
                "media_type TEXT NOT NULL, set_at_iso TEXT NOT NULL)",
            "CREATE TABLE derived_enrichments (memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE, " +
                "space_id INTEGER NOT NULL REFERENCES spaces(id), space_user_locked INTEGER NOT NULL DEFAULT 0, " +
                "ocr_text TEXT, summary TEXT, structured_facts TEXT, tags_json TEXT NOT NULL, " +
                "pipeline_version INTEGER NOT NULL, model_id TEXT NOT NULL, status TEXT NOT NULL, " +
                "updated_at_iso TEXT NOT NULL, media_type TEXT, media_sha256 TEXT, event_dates TEXT)",
            "CREATE TABLE memory_vectors (memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE, " +
                "dimensions INTEGER NOT NULL, model_id TEXT NOT NULL, vector_blob BLOB NOT NULL)",
            "CREATE VIRTUAL TABLE memory_fts USING fts4(memory_id, raw_text, ocr_text, summary, structured_facts, tags, " +
                "exif_location, notindexed=memory_id, tokenize=unicode61)",
            "CREATE TABLE chat_space_scopes (chat_id TEXT NOT NULL, space_id INTEGER NOT NULL REFERENCES spaces(id) " +
                "ON DELETE CASCADE, PRIMARY KEY (chat_id, space_id))"
        )
    }

    @Test
    fun `stream position of a saved memory follows the stream order`() = runBlocking {
        val ids = (0 until 5).map { capture("note $it") }
        // Back-date one, like an old photo whose EXIF date sorts it below the rest.
        val old = capture("old photo")
        app.container.dbHelper.writableDatabase.execSQL(
            "UPDATE raw_memories SET captured_date = '2019-06-01' WHERE id = $old"
        )

        val order = repo.listRecentMemories(100).map { it.raw.id }
        assertEquals(old, order.last())
        order.forEachIndexed { index, id -> assertEquals(index, repo.streamPositionOf(id)) }
        assertEquals(0, repo.streamPositionOf(ids.last()))
        assertEquals(null, repo.streamPositionOf(9_999L))
    }
}
