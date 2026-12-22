package io.github.tebben.kist.data

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Bitmap
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.data.FileSlot
import io.github.tebben.kist.core.data.KistDatabaseHelper
import io.github.tebben.kist.core.data.KistRepository
import io.github.tebben.kist.core.engine.EmbeddingEngine
import io.github.tebben.kist.core.engine.LlmEngine
import io.github.tebben.kist.core.engine.LocalHeuristicEmbeddingEngine
import io.github.tebben.kist.core.engine.MemoryLlmEnricher
import io.github.tebben.kist.core.engine.OcrEngine
import io.github.tebben.kist.core.engine.OcrFailedException
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.EnrichmentStage
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryFile
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.SearchMode
import io.github.tebben.kist.core.model.VaultFilter
import io.github.tebben.kist.core.model.VectorKind
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import io.github.tebben.kist.screenshots.TestAttachmentProvider
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

/** ADR 0030: one memory with several photos and files. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class MultiFileMemoryTest {

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    /** Reads `text-N` off the Nth photo it is handed; can fail or be interrupted at a given call. */
    private class NumberingOcr : OcrEngine {
        val texts = ArrayDeque<String>()
        var reads = 0
        var failAt = -1
        var stopAt = -1
        override val modelId = "paddleocr-v5-mobile"
        override val isReady = true
        override suspend fun recognizeText(imagePath: String): String {
            reads++
            if (reads == stopAt) throw CancellationException("process ended")
            if (reads == failAt) throw OcrFailedException("tensor error")
            return texts.removeFirstOrNull() ?: "tekst$reads"
        }
        override suspend fun unload() = Unit
    }

    /** Embeds the Nth image as the Nth axis, so a query can point at one photo. */
    private class PhotoEmbedding(private val inner: EmbeddingEngine = LocalHeuristicEmbeddingEngine()) : EmbeddingEngine by inner {
        var images = 0
        override val supportsImages = true
        override suspend fun embedImage(imagePath: String): FloatArray = axis(images++)
        fun axis(n: Int) = FloatArray(dimensions).also { it[n] = 1f }
    }

    private class RecordingLlm : LlmEngine {
        val described = mutableListOf<String>()
        val prompts = mutableListOf<String>()
        var failImageAt = -1
        override val modelId = "gemma-test"
        override val isReady = true
        override suspend fun generate(prompt: String, maxTokens: Int): String {
            prompts += prompt
            return "SUMMARY: A day at the beach with the family.\nTAGS: beach, sea\nSPACE: NONE"
        }
        override suspend fun describeImage(imagePath: String, prompt: String): String {
            described += imagePath
            if (described.size == failImageAt) return ""
            return "CAPTION: Kite${described.size} above the dunes.\nTAGS: kite"
        }
        override suspend fun unload() = Unit
    }

    private val ocr = NumberingOcr()
    private val embedding = PhotoEmbedding()
    private val llm = RecordingLlm()
    private val repo by lazy {
        KistRepository(
            app, app.container.dbHelper, app.container.mediaManager, embedding, ocr,
            llmEnricher = MemoryLlmEnricher(acquireEngine = { llm }, isEngineAvailable = { true })
        )
    }

    @Before
    fun setUp() {
        Robolectric.setupContentProvider(TestAttachmentProvider::class.java, TestAttachmentProvider.AUTHORITY)
    }

    private fun photo(name: String, taken: String? = null, latLong: Pair<Double, Double>? = null, color: Int = name.hashCode()): Uri {
        val file = File(app.cacheDir, name)
        val bitmap = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(color or (0xFF shl 24)) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (taken != null || latLong != null) {
            ExifInterface(file).apply {
                taken?.let { setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, it) }
                latLong?.let { setLatLong(it.first, it.second) }
                saveAttributes()
            }
        }
        return uri(name)
    }

    private fun uri(name: String) = Uri.parse("content://${TestAttachmentProvider.AUTHORITY}/$name")

    private fun capture(uris: List<Uri>, text: String = ""): MemoryRecord =
        runBlocking { repo.captureMemory(text, uris, scheduleAsyncEnrichment = false).record!! }

    private fun stored(id: Long) = runBlocking { repo.getRecordsByIds(listOf(id)).single() }

    private fun mediaFiles() = File(app.filesDir, "media").listFiles().orEmpty().map { it.name }.toSet()

    @Test
    fun `files keep their order, the group starts at its first photo and at the first known place`() = runBlocking {
        val result = repo.captureMemory(
            "Strand",
            listOf(
                photo("b.png", taken = "2026:07:04 15:30:00"),
                uri("missing.png"),
                photo("a.png", taken = "2026:07:04 11:05:00", latLong = 52.11 to 4.28),
                photo("c.png")
            ),
            scheduleAsyncEnrichment = false
        )
        val record = result.record!!
        assertEquals(1, result.missedFiles)
        assertEquals(listOf("b.png", "a.png", "c.png"), record.files.map { it.name })
        assertEquals("b.png", record.raw.mediaName)
        assertEquals(record.files.first().relPath, record.raw.mediaRelPath)
        assertEquals("2026-07-04" to "11:05", record.raw.capturedDate to record.raw.capturedTime)
        assertEquals(52.11, record.location!!.latitude, 1e-4)
        assertNull(record.files.first().latitude)
        assertEquals("2026-07-04T15:30:00", record.files.first().takenAtIso)
    }

    @Test
    fun `nothing is saved when no file could be copied, and never more than the maximum`() = runBlocking {
        val none = repo.captureMemory("tekst", listOf(uri("x.png"), uri("y.png")), scheduleAsyncEnrichment = false)
        assertNull(none.record)
        assertEquals(2, none.missedFiles)
        val one = photo("many.png")
        val many = repo.captureMemory("", List(MemoryFile.MAX_PER_MEMORY + 3) { one }, scheduleAsyncEnrichment = false)
        assertEquals(MemoryFile.MAX_PER_MEMORY, many.record!!.files.size)
        assertEquals(3, many.missedFiles)
    }

    @Test
    fun `every photo is read and searchable, and deleting the memory deletes every file`() = runBlocking {
        val before = mediaFiles()
        ocr.texts += listOf("GARANTIE", "SERIENUMMER XK9921", "")
        val id = capture(listOf(photo("1.png"), photo("2.png"), photo("3.png"))).raw.id
        repo.enrichMemory(id)
        val record = stored(id)
        assertEquals(listOf("GARANTIE", "SERIENUMMER XK9921", null), record.files.map { it.reading?.ocrText })
        assertEquals("GARANTIE\n\nSERIENUMMER XK9921", record.derived.ocrText)
        assertEquals(listOf(id), repo.searchFtsIds("XK9921", null, 5))
        assertEquals(listOf(id), repo.searchFtsIds("3.png", null, 5))
        assertEquals(3, (mediaFiles() - before).size)

        repo.deleteMemory(id)
        assertEquals(before, mediaFiles())
        app.container.dbHelper.readableDatabase.rawQuery("SELECT 1 FROM memory_file_readings UNION SELECT 1 FROM memory_files", null)
            .use { assertEquals(0, it.count) }
    }

    @Test
    fun `an interrupted first read goes on with the files it had not read`() = runBlocking {
        val id = capture(List(4) { photo("r$it.png") }).raw.id
        ocr.stopAt = 3
        try {
            repo.enrichMemory(id)
        } catch (_: CancellationException) {
        }
        assertEquals(EnrichmentStatus.PENDING, stored(id).derived.status)
        assertEquals(3, ocr.reads)
        ocr.stopAt = -1
        assertTrue(repo.enrichMemory(id))
        assertEquals(5, ocr.reads)
        assertEquals("tekst1\n\ntekst2\n\ntekst4\n\ntekst5", stored(id).derived.ocrText)
        // Asked for by the user, every file is read again.
        repo.enrichMemory(id)
        assertEquals(9, ocr.reads)
    }

    @Test
    fun `one unreadable photo does not cost the others their text`() = runBlocking {
        val id = capture(List(3) { photo("f$it.png") }).raw.id
        ocr.failAt = 2
        assertTrue(repo.enrichMemory(id))
        val record = stored(id)
        assertEquals("tekst1\n\ntekst3", record.derived.ocrText)
        assertEquals(EnrichmentStage.INDEX, record.derived.failure?.stage)
        assertEquals("1 of 3 files could not be read: tensor error", record.derived.failure?.reason)
        repo.reindexMemory(id)
        assertNull(stored(id).derived.failure)
    }

    @Test
    fun `photos are described one by one, then summed up once`() = runBlocking {
        repeat(3) { ocr.texts += "" }
        val id = capture(List(3) { photo("d$it.png") }, text = "To the sea with Sanne").raw.id
        repo.enrichMemory(id)
        assertTrue(repo.enrichMemoryWithLlm(id))
        val record = stored(id)
        assertEquals(3, llm.described.distinct().size)
        assertEquals(1, llm.prompts.size)
        assertTrue(llm.prompts.single().contains("Photo 2: Kite2 above the dunes."))
        assertEquals("A day at the beach with the family.", record.derived.summary)
        assertEquals(listOf(1, 2, 3).map { "Kite$it above the dunes." }, record.photoCaptions)
        assertEquals(listOf(id), repo.searchFtsIds("kite3", null, 5))

        // An edit only needs a new summary: the photos did not change.
        repo.editMemoryText(id, "To the sea with Sanne and Joris")
        assertEquals(listOf(id), repo.searchFtsIds("kite3", null, 5))
        repo.enrichMemoryWithLlm(id)
        assertEquals(3, llm.described.size)
        assertEquals(2, llm.prompts.size)
    }

    @Test
    fun `a photo the AI could not describe is reported and the rest is kept`() = runBlocking {
        repeat(2) { ocr.texts += "" }
        val id = capture(List(2) { photo("u$it.png") }).raw.id
        repo.enrichMemory(id)
        llm.failImageAt = 1
        assertTrue(repo.enrichMemoryWithLlm(id))
        val record = stored(id)
        assertEquals(1, record.photoCaptions.size)
        assertEquals(EnrichmentStatus.LLM_INDEXED, record.derived.status)
        assertEquals("1 of 2 files could not be described: AI gave no usable text", record.derived.failure?.reason)
    }

    @Test
    fun `each photo has its own vector and the memory is found once, by its best photo`() = runBlocking {
        val group = capture(List(3) { photo("v$it.png") }).raw.id
        val single = capture(listOf(photo("single.png"))).raw.id
        repo.enrichMemory(group)
        repo.enrichMemory(single)
        val model = embedding.modelId
        assertEquals(2, repo.vectorCoverage(model).imageVectors)
        assertEquals(0, repo.getVaultStats().staleVectorCount)
        val query = FloatArray(embedding.dimensions).also { it[1] = 0.9f; it[2] = 0.8f; it[3] = 0.5f }
        val hits = repo.scoreVectors(model, VectorKind.IMAGE, query, spaceId = null, limit = 2)
        assertEquals(listOf(group, single), hits.map { it.memoryId })
        // The hit names the photo, also within a Space.
        assertEquals(stored(group).files[1].id, hits.first().fileId)
        val other = repo.createSpace("Reizen", "", 0xFF00FF00)
        repo.assignMemorySpace(group, other.id, lockByUser = true)
        val inSpace = repo.scoreVectors(model, VectorKind.IMAGE, query, spaceId = other.id, limit = 5).single()
        assertEquals(group to stored(group).files[1].id, inSpace.memoryId to inSpace.fileId)

        // One photo's vector went missing: only that one is made again.
        app.container.dbHelper.writableDatabase.delete("memory_vectors", "file_id = ?", arrayOf(stored(group).files[1].id.toString()))
        assertEquals(1, repo.getVaultStats().staleVectorCount)
        val made = embedding.images
        assertEquals(1, repo.updateSearchVectors())
        assertEquals(made + 1, embedding.images)
        assertEquals(0, repo.getVaultStats().staleVectorCount)
    }

    @Test
    fun `search says which photo holds the word`() = runBlocking {
        ocr.texts += listOf("EERSTE", "TWEEDE", "DERDE")
        val record = capture(List(3) { photo("w$it.png") }, text = "Naar zee")
        repo.enrichMemory(record.raw.id)
        assertEquals(record.files[2].id, repo.searchVault("derde").ranks.getValue(record.raw.id).fileId)
        assertNull(repo.searchVault("zee", mode = SearchMode.WORDS).ranks.getValue(record.raw.id).fileId)
    }

    @Test
    fun `any shared file makes two memories possible duplicates`() = runBlocking {
        val shared = photo("same.png", color = 7)
        val group = capture(listOf(photo("p1.png"), shared)).raw.id
        val single = capture(listOf(shared)).raw.id
        val other = capture(listOf(photo("p2.png"))).raw.id
        listOf(group, single, other).forEach { repo.enrichMemory(it) }
        assertEquals(listOf(single), repo.findDuplicates(group).map { it.record.raw.id })
        assertEquals(listOf(group), repo.findDuplicates(single).map { it.record.raw.id })
        assertTrue(repo.findDuplicates(other).isEmpty())
    }

    /** Without the worker, which would read the new files with the app's own engines at the same time. */
    private suspend fun editFiles(id: Long, slots: List<FileSlot>) = repo.editMemoryFiles(id, slots, scheduleAsyncEnrichment = false)

    private fun kept(record: MemoryRecord, vararg indexes: Int): List<FileSlot> = indexes.map { FileSlot.Kept(record.files[it].id) }

    @Test
    fun `only new files are read after an edit, and a removed one leaves no trace`() = runBlocking {
        val before = mediaFiles()
        ocr.texts += listOf("EERSTE", "GEHEIM", "DERDE")
        val id = capture(List(3) { photo("e$it.png") }, text = "Verbouwing").raw.id
        repo.enrichMemory(id)
        repo.enrichMemoryWithLlm(id)
        val old = stored(id)
        assertEquals(3, llm.described.size)

        ocr.texts += "VIERDE"
        val result = editFiles(id, kept(old, 2, 0) + FileSlot.Added(photo("e3.png")) + FileSlot.Added(uri("missing.png")))
        assertEquals(1, result.missedFiles)
        // Its words are gone before anything is read again.
        assertEquals("DERDE\n\nEERSTE", result.record!!.derived.ocrText)
        repo.reindexEdited(id)
        repo.enrichMemoryWithLlm(id)
        val record = stored(id)
        assertEquals(listOf("e2.png", "e0.png", "e3.png"), record.files.map { it.name })
        assertEquals("DERDE\n\nEERSTE\n\nVIERDE", record.derived.ocrText)
        assertEquals(4, ocr.reads)
        assertEquals(4, llm.described.size)
        assertEquals(3, record.photoCaptions.size)
        assertTrue(repo.searchFtsIds("geheim", null, 5).isEmpty())
        assertTrue(repo.searchFtsIds("e1.png", null, 5).none { it != id })
        assertEquals(3, (mediaFiles() - before).size)
        app.container.dbHelper.readableDatabase.let { db ->
            assertEquals(listOf("3"), rows(db, "SELECT COUNT(*) FROM memory_vectors WHERE kind = 'IMAGE'"))
            assertEquals(emptyList<String>(), rows(db, "SELECT 1 FROM memory_vectors WHERE file_id = ${old.files[1].id}"))
            // What was captured stays as it was captured.
            assertEquals(listOf(old.files[0].relPath), rows(db, "SELECT media_rel_path FROM raw_memories WHERE id = $id"))
        }
        assertEquals(0, repo.getVaultStats().staleVectorCount)
    }

    @Test
    fun `a note with photos counts as photos, and as a note again without them`() = runBlocking {
        val id = capture(emptyList(), text = "Nieuwe fiets").raw.id
        repo.enrichMemory(id)
        repo.setUserMediaType(id, null, keepAsNote = true)
        editFiles(id, listOf(FileSlot.Added(photo("n1.png", latLong = 52.11 to 4.28)), FileSlot.Added(photo("n2.png"))))
        repo.reindexEdited(id)
        val withPhotos = stored(id)
        assertEquals(MemoryKind.IMAGE, withPhotos.raw.kind)
        assertEquals("Nieuwe fiets", withPhotos.raw.text)
        assertEquals(52.11, withPhotos.location!!.latitude, 1e-4)
        suspend fun idsOf(filter: VaultFilter) = repo.listMemories(filter = filter).map { it.raw.id }
        val shown = listOf(VaultFilter.PHOTOS, VaultFilter.SCREENSHOTS, VaultFilter.DOCUMENTS).flatMap { idsOf(it) }
        assertEquals(listOf(id), shown)
        assertTrue(idsOf(VaultFilter.NOTES).isEmpty())

        editFiles(id, emptyList())
        repo.reindexEdited(id)
        val bare = stored(id)
        assertEquals(MemoryKind.FACT, bare.raw.kind)
        assertNull(bare.raw.mediaRelPath)
        assertNull(bare.derived.ocrText)
        assertEquals(listOf(id), idsOf(VaultFilter.NOTES))
    }

    @Test
    fun `a photo that loses its last file needs words, and becomes a note`() = runBlocking {
        val silent = capture(listOf(photo("w1.png"))).raw.id
        assertNull(editFiles(silent, emptyList()).record)
        assertEquals(1, stored(silent).files.size)

        val worded = capture(listOf(photo("w2.png")), text = "Kast van oma").raw.id
        repo.enrichMemory(worded)
        repo.setUserMediaType(worded, MediaType.PHOTO)
        assertEquals(MemoryKind.FACT, editFiles(worded, emptyList()).record?.raw?.kind)
        assertEquals(listOf(worded), repo.listMemories(filter = VaultFilter.NOTES).map { it.raw.id })
        assertTrue(repo.listEventCandidates(null).any { it.raw.id == worded })
    }

    @Test
    fun `splitting gives each file its own memory without reading it again, and joining undoes it`() = runBlocking {
        val media = mediaFiles()
        ocr.texts += listOf("EERSTE", "TWEEDE", "DERDE")
        val space = repo.createSpace("Reizen", "", 0xFF00FF00)
        val id = capture(
            listOf(photo("s1.png"), photo("s2.png", taken = "2026:07:04 11:05:00", latLong = 52.11 to 4.28), photo("s3.png")),
            text = "Naar zee"
        ).raw.id
        repo.assignMemorySpace(id, space.id, lockByUser = true)
        repo.enrichMemory(id)
        val images = embedding.images

        val ids = repo.splitMemory(id, scheduleAsyncEnrichment = false)
        assertEquals(id, ids.first())
        ids.forEach { repo.reindexEdited(it) }
        val parts = ids.map { stored(it) }
        assertEquals(listOf("s1.png", "s2.png", "s3.png"), parts.map { it.files.single().name })
        assertEquals(listOf("EERSTE", "TWEEDE", "DERDE"), parts.map { it.derived.ocrText })
        assertEquals("Naar zee", parts[0].raw.text)
        assertTrue(CapturePlaceholders.isPlaceholder(parts[1].raw.text))
        assertEquals("2026-07-04" to "11:05", parts[1].raw.capturedDate to parts[1].raw.capturedTime)
        assertEquals(52.11, parts[1].location!!.latitude, 1e-4)
        assertNull(parts[2].location)
        assertTrue(parts.all { it.space.id == space.id && it.derived.isSpaceUserLocked })
        assertEquals(3, ocr.reads)
        assertEquals(images, embedding.images)
        assertEquals(listOf(ids[2]), repo.searchFtsIds("derde", null, 5))
        assertEquals(0, repo.getVaultStats().staleVectorCount)

        assertTrue(repo.joinMemories(ids, scheduleAsyncEnrichment = false))
        repo.reindexEdited(id)
        val whole = stored(id)
        assertEquals(listOf("s1.png", "s2.png", "s3.png"), whole.files.map { it.name })
        assertEquals("EERSTE\n\nTWEEDE\n\nDERDE", whole.derived.ocrText)
        assertEquals(listOf(id), repo.listAllMemories().map { it.raw.id })
        assertEquals(listOf(id), repo.searchFtsIds("derde", null, 5))
        assertEquals(3, ocr.reads)
        assertEquals(3, (mediaFiles() - media).size)
    }

    @Test
    fun `joining never drops words`() = runBlocking {
        val id = capture(listOf(photo("j1.png"), photo("j2.png")), text = "Samen").raw.id
        val ids = repo.splitMemory(id, repeatText = true, scheduleAsyncEnrichment = false)
        assertEquals(listOf("Samen", "Samen"), ids.map { stored(it).raw.text })
        repo.editMemoryText(ids[1], "Iets anders")
        assertFalse(repo.joinMemories(ids, scheduleAsyncEnrichment = false))
        assertEquals("Iets anders", stored(ids[1]).raw.text)
        repo.editMemoryText(ids[1], "Samen")
        assertTrue(repo.joinMemories(ids, scheduleAsyncEnrichment = false))
    }

    @Test
    fun `upgrading from v16 makes the one file of a memory its first`() {
        val name = "files_upgrade.db"
        app.deleteDatabase(name)
        helper(name).apply {
            val db = writableDatabase
            // The v16 shape of what v17 changes.
            db.execSQL("DROP TABLE memory_file_readings")
            db.execSQL("DROP TABLE memory_files")
            db.execSQL("DROP TABLE memory_vectors")
            db.execSQL(
                "CREATE TABLE memory_vectors (memory_id INTEGER NOT NULL REFERENCES raw_memories(id) ON DELETE CASCADE, model_id TEXT NOT NULL, " +
                    "kind TEXT NOT NULL DEFAULT 'TEXT', dimensions INTEGER NOT NULL, vector_blob BLOB NOT NULL, PRIMARY KEY (memory_id, model_id, kind))"
            )
            db.execSQL("CREATE INDEX idx_vectors_model_kind ON memory_vectors(model_id, kind)")
            db.execSQL(
                "INSERT INTO raw_memories (id, kind, raw_text, media_rel_path, media_name, captured_at_iso, captured_date, captured_time) VALUES " +
                    "(1, 'FACT', 'note', NULL, NULL, 'x', '2026-12-21', '10:00'), " +
                    "(2, 'PHOTO', 'photo', 'media/a.jpg', 'a.jpg', 'x', '2026-12-21', '10:01'), " +
                    "(3, 'FILE', 'file', 'media/b.pdf', 'b.pdf', 'x', '2026-12-21', '10:02')"
            )
            db.execSQL("INSERT INTO memory_locations (memory_id, latitude, longitude, source, recorded_at_iso) VALUES (2, 52.5, 4.0, 'EXIF', 'x')")
            db.execSQL(
                "INSERT INTO derived_enrichments (memory_id, space_id, ocr_text, tags_json, pipeline_version, model_id, status, updated_at_iso, media_type, media_sha256) VALUES " +
                    "(1, 1, NULL, '[]', 6, 'e', 'INDEXED', 'x', NULL, NULL), " +
                    "(2, 1, 'UITGANG', '[]', 6, 'e + paddleocr-v5-mobile', 'OCR_INDEXED', 'x', 'PHOTO', 'abc'), " +
                    "(3, 1, NULL, '[]', 6, 'e', 'PENDING', 'x', NULL, NULL)"
            )
            db.execSQL(
                "INSERT INTO memory_vectors VALUES (1, 'e', 'TEXT', 1, x'00'), (2, 'e', 'TEXT', 1, x'01'), (2, 'e', 'IMAGE', 1, x'02')"
            )
            db.version = 16
        }.close()
        val upgraded = helper(name)
        val db = upgraded.writableDatabase
        assertEquals(
            listOf("2|0|IMAGE|media/a.jpg|a.jpg|52.5", "3|0|FILE|media/b.pdf|b.pdf|null"),
            rows(db, "SELECT memory_id, position, kind, media_rel_path, media_name, latitude FROM memory_files ORDER BY memory_id")
        )
        assertEquals(
            listOf("2|UITGANG|PHOTO|abc|paddleocr-v5-mobile|1"),
            rows(db, "SELECT f.memory_id, ocr_text, media_type, media_sha256, ocr_model_id, is_complete FROM memory_file_readings r JOIN memory_files f ON f.id = r.file_id")
        )
        assertEquals(
            listOf("1|TEXT|0", "2|IMAGE|1", "2|TEXT|0"),
            rows(db, "SELECT memory_id, kind, file_id IN (SELECT id FROM memory_files WHERE memory_id = 2) FROM memory_vectors ORDER BY memory_id, kind")
        )
        assertEquals(1, rows(db, "SELECT 1 FROM sqlite_master WHERE name = 'idx_vectors_model_kind'").size)
        assertEquals(listOf("media/a.jpg"), rows(db, "SELECT media_rel_path FROM raw_memories WHERE id = 2"))
        assertFalse(db.inTransaction())
        upgraded.close()
    }

    private fun rows(db: SQLiteDatabase, sql: String): List<String> = db.rawQuery(sql, null).use { c ->
        buildList { while (c.moveToNext()) add((0 until c.columnCount).joinToString("|") { c.getString(it) ?: "null" }) }
    }

    private fun helper(name: String) = object : SQLiteOpenHelper(app, name, null, KistDatabaseHelper.DATABASE_VERSION) {
        private val real = KistDatabaseHelper(app)
        override fun onCreate(db: SQLiteDatabase) = real.onCreate(db)
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = real.onUpgrade(db, oldVersion, newVersion)
    }
}
