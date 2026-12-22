package io.github.tebben.kist.backup

import android.content.ContentValues
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.data.KistDatabaseHelper
import io.github.tebben.kist.core.data.PlaceResolveWorker
import androidx.work.WorkManager
import io.github.tebben.kist.core.data.VaultBackupManager
import io.github.tebben.kist.core.engine.backup.BackupArchiveWriter
import io.github.tebben.kist.core.engine.backup.BackupException
import io.github.tebben.kist.core.engine.backup.BackupManifest
import io.github.tebben.kist.core.engine.backup.EncryptedBackupOutputStream
import android.database.sqlite.SQLiteDatabase
import java.util.Properties
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import android.graphics.Bitmap
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/** End-to-end export → change → restore on a real (Robolectric native) SQLite vault. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class VaultBackupManagerTest {

    private lateinit var context: Context
    private lateinit var dbHelper: KistDatabaseHelper
    private lateinit var manager: VaultBackupManager
    private val passphrase = "fiets regen dijk koffie".toCharArray()

    private val mediaDir get() = File(context.filesDir, "media")

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbHelper = (context as KistApplication).container.dbHelper
        awaitStartupWork()
        manager = VaultBackupManager(
            context = context,
            dbHelper = dbHelper,
            settingsAllowlist = mapOf("kist_ui" to setOf("header_style")),
            appVersion = "test",
            iterations = 1_000
        )
        context.getSharedPreferences("kist_ui", Context.MODE_PRIVATE).edit().clear().commit()
    }

    /**
     * KistApplication enqueues the place-resolve worker at start-up, and it reads the database on a background thread.
     * Tests that move `kist.db` aside raced it: a read landing between the move and the restore opened the 10-byte
     * stand-in, which SQLite's corruption handler deleted and replaced with an empty vault (CI-only flake).
     */
    private fun awaitStartupWork() {
        val workManager = WorkManager.getInstance(context)
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            val infos = workManager.getWorkInfosForUniqueWork(PlaceResolveWorker.UNIQUE_WORK_NAME).get()
            if (infos.all { it.state.isFinished }) return
            Thread.sleep(20)
        }
        fail("place-resolve worker did not finish")
    }

    private fun addMemory(text: String, media: String? = null, bytes: ByteArray? = null): Long {
        if (media != null) File(mediaDir.apply { mkdirs() }, media).writeBytes(bytes ?: text.toByteArray())
        val id = dbHelper.writableDatabase.insert("raw_memories", null, ContentValues().apply {
            put("kind", if (media == null) "NOTE" else "IMAGE")
            put("raw_text", text)
            put("media_rel_path", media?.let { "media/$it" })
            put("captured_at_iso", "2026-12-16T21:00:00")
            put("captured_date", "2026-12-16")
            put("captured_time", "21:00")
        })
        media?.let { addFile(id, it) }
        return id
    }

    private fun addFile(memoryId: Long, name: String, position: Int = 0) {
        dbHelper.writableDatabase.execSQL(
            "INSERT INTO memory_files (memory_id, position, kind, media_rel_path, added_at_iso) VALUES (?, ?, 'IMAGE', ?, 'x')",
            arrayOf<Any>(memoryId, position, "media/$name")
        )
    }

    private fun texts(): List<String> = dbHelper.readableDatabase
        .rawQuery("SELECT raw_text FROM raw_memories ORDER BY id", null)
        .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    private fun export(): ByteArray = runBlocking {
        val out = ByteArrayOutputStream()
        manager.export(out, passphrase)
        out.toByteArray()
    }

    private fun gpsJpeg(name: String): File {
        val file = File(mediaDir.apply { mkdirs() }, name)
        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.RED) }
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(file).apply {
            setLatLong(52.1601, 4.4970)
            setAttribute(ExifInterface.TAG_MAKE, "Google")
            saveAttributes()
        }
        assertTrue(ExifInterface(file).latLong != null)
        return file
    }

    private fun addLocatedPhoto(): Long {
        gpsJpeg("KIST_gps.jpg")
        val id = addMemory("koffie bij de Dom", media = null)
        dbHelper.writableDatabase.execSQL(
            "UPDATE raw_memories SET kind = 'IMAGE', media_rel_path = 'media/KIST_gps.jpg', exif_location = 'Leiden 52,16 N 4,49 E' WHERE id = ?",
            arrayOf(id)
        )
        dbHelper.writableDatabase.execSQL(
            "INSERT INTO memory_fts(memory_id, raw_text, ocr_text, summary, structured_facts, tags, exif_location) VALUES (?, 'koffie', '', '', '', '', 'Leiden 52,16 N 4,49 E')",
            arrayOf(id)
        )
        dbHelper.writableDatabase.execSQL(
            "INSERT INTO known_places (name, latitude, longitude, radius_m, created_at_iso) VALUES ('Home', 52.16, 4.50, 150, '2026-12-16T21:00:00')"
        )
        return id
    }

    private fun restoreFrom(backup: ByteArray) = runBlocking {
        manager.commitRestore(manager.prepareRestore(ByteArrayInputStream(backup), passphrase, null))
    }

    private fun scalar(sql: String): String? = dbHelper.readableDatabase.rawQuery(sql, null).use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }

    @Test
    fun `export then restore brings back memories, media and allowlisted settings`() = runBlocking {
        val photo = ByteArray(200_000) { (it % 251).toByte() }
        addMemory("fietsenmaker Jansen, band geplakt")
        addMemory("bonnetje AH", media = "KIST_20261216_210000_aaaaaa.jpg", bytes = photo)
        context.getSharedPreferences("kist_ui", Context.MODE_PRIVATE).edit()
            .putString("header_style", "PANEL")
            .putString("not_allowlisted", "x")
            .commit()
        val backup = export()

        // The vault changes after the backup.
        addMemory("later note", media = "KIST_20261216_220000_bbbbbb.jpg")
        dbHelper.writableDatabase.delete("raw_memories", "raw_text LIKE 'fietsenmaker%'", null)
        File(mediaDir, "KIST_20261216_210000_aaaaaa.jpg").delete()
        context.getSharedPreferences("kist_ui", Context.MODE_PRIVATE).edit().putString("header_style", "STRIP").commit()

        val preview = manager.prepareRestore(ByteArrayInputStream(backup), passphrase, backup.size.toLong())
        assertEquals(2, preview.manifest.memoryCount)
        assertEquals(1, preview.manifest.mediaCount)
        assertEquals(2, preview.currentMemoryCount)
        assertEquals(0, preview.missingMediaCount)
        assertEquals(context.packageName, preview.manifest.sourceAppId)
        // Preparing changes nothing yet.
        assertEquals(listOf("bonnetje AH", "later note"), texts())

        manager.commitRestore(preview)

        assertEquals(listOf("fietsenmaker Jansen, band geplakt", "bonnetje AH"), texts())
        assertArrayEquals(photo, File(mediaDir, "KIST_20261216_210000_aaaaaa.jpg").readBytes())
        assertFalse(File(mediaDir, "KIST_20261216_220000_bbbbbb.jpg").exists())
        assertEquals("PANEL", context.getSharedPreferences("kist_ui", Context.MODE_PRIVATE).getString("header_style", null))
        assertFalse(File(context.filesDir, "backup-restore-staging").exists())
        assertFalse(File(context.filesDir, "backup-restore-previous").exists())
    }

    /**
     * A backup made by Kist at database version 4 (the schema of commit 7bb1985, kept in
     * `backup/kist-v4-schema.sql`), written straight through the backup format so it is exactly what an old
     * phone would have produced. Restore must run every migration since, and keep the user's data intact.
     */
    private fun v4Backup(): ByteArray {
        val dir = File(context.cacheDir, "v4-vault").apply { deleteRecursively(); mkdirs() }
        val dbFile = File(dir, "kist.db")
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
            val schema = javaClass.classLoader!!.getResource("backup/kist-v4-schema.sql")!!.readText()
            schema.split(Regex("(?m)^;$")).map { sql -> sql.lines().filterNot { it.startsWith("--") }.joinToString("\n").trim() }
                .filter { it.isNotEmpty() }
                .forEach { db.execSQL(it) }
            db.execSQL(
                "INSERT INTO spaces (id, code, name, description, color_hex, created_at_iso) " +
                    "VALUES (1, 'INBOX', 'Inbox', 'Uncategorized captures', 4284637274, '2026-12-16T00:00:00')"
            )
            db.execSQL(
                "INSERT INTO spaces (id, code, name, description, color_hex, created_at_iso) " +
                    "VALUES (2, 'FIETS', 'Fiets', 'Alles over de fiets', 4278255360, '2026-12-16T09:00:00')"
            )
            // 1: a photo with GPS in the v4 label format, an AI summary, a user edit and a user type.
            db.execSQL(
                "INSERT INTO raw_memories (id, kind, raw_text, media_rel_path, captured_at_iso, captured_date, captured_time, exif_location, media_name) " +
                    "VALUES (1, 'IMAGE', 'band geplakt bij Jansen', 'media/KIST_20261210_101500_aaaaaa.jpg', " +
                    "'2026-12-10T10:15:00', '2026-12-10', '10:15', '52,1601° N, 4,4970° E', 'IMG_1234.jpg')"
            )
            db.execSQL("INSERT INTO memory_user_edits VALUES (1, 'band geplakt bij Jansen, € 12,50', '2026-12-11T08:00:00')")
            db.execSQL("INSERT INTO memory_user_types VALUES (1, 'RECEIPT', '2026-12-11T08:01:00')")
            db.execSQL(
                "INSERT INTO derived_enrichments VALUES (1, 2, 1, 'JANSEN TWEEWIELERS 12,50', 'Bonnetje fietsenmaker', " +
                    "NULL, '[\"fiets\"]', 3, 'kist-local-hash-256d', 'ENRICHED', '2026-12-10T10:16:00', 'RECEIPT', 'abc', NULL)"
            )
            db.execSQL(
                "INSERT INTO memory_vectors VALUES (1, 4, 'kist-local-hash-256d', ?)",
                arrayOf(ByteArray(16) { it.toByte() })
            )
            db.execSQL(
                "INSERT INTO memory_fts (memory_id, raw_text, ocr_text, summary, structured_facts, tags, exif_location) " +
                    "VALUES ('1', 'band geplakt bij Jansen', 'JANSEN TWEEWIELERS', 'Bonnetje fietsenmaker', '', 'fiets', '52,1601° N, 4,4970° E')"
            )
            // 2: a plain note.
            db.execSQL(
                "INSERT INTO raw_memories (id, kind, raw_text, captured_at_iso, captured_date, captured_time) " +
                    "VALUES (2, 'NOTE', 'tandarts dinsdag 14:30', '2026-12-12T20:00:00', '2026-12-12', '20:00')"
            )
            db.execSQL(
                "INSERT INTO derived_enrichments (memory_id, space_id, tags_json, pipeline_version, model_id, status, updated_at_iso) " +
                    "VALUES (2, 1, '[]', 3, 'kist-local-hash-256d', 'ENRICHED', '2026-12-12T20:00:01')"
            )
            db.execSQL(
                "INSERT INTO memory_fts (memory_id, raw_text, ocr_text, summary, structured_facts, tags, exif_location) " +
                    "VALUES ('2', 'tandarts dinsdag 14:30', '', '', '', '', '')"
            )
            db.version = 4
        }
        val photo = File(dir, "KIST_20261210_101500_aaaaaa.jpg").apply { writeBytes(ByteArray(5_000) { (it % 7).toByte() }) }

        val out = ByteArrayOutputStream()
        BackupArchiveWriter(EncryptedBackupOutputStream.open(out, passphrase, iterations = 1_000)).use { w ->
            w.writeManifest(
                BackupManifest(
                    createdAtIso = "2026-12-16T21:40:00",
                    sourceAppId = "io.github.tebben.kist",
                    sourceAppVersion = "0.1.0",
                    databaseVersion = 4,
                    memoryCount = 2,
                    mediaCount = 1,
                    mediaBytes = photo.length()
                )
            )
            w.writeSettings(Properties().apply { setProperty("kist_ui/header_style", "s:PANEL") })
            w.writeDatabase(dbFile)
            w.writeMedia(photo)
        }
        return out.toByteArray()
    }

    @Test
    fun `backup from database version 4 restores and upgrades to the current schema`() = runBlocking {
        addMemory("this vault gets replaced")
        val preview = manager.prepareRestore(ByteArrayInputStream(v4Backup()), passphrase, null)
        assertEquals(4, preview.manifest.databaseVersion)
        assertEquals(0, preview.missingMediaCount)

        manager.commitRestore(preview)

        assertEquals(KistDatabaseHelper.DATABASE_VERSION.toString(), scalar("PRAGMA user_version"))
        assertEquals("ok", scalar("PRAGMA integrity_check"))
        // Raw captures and the user's own overlays come back untouched.
        assertEquals(listOf("band geplakt bij Jansen", "tandarts dinsdag 14:30"), texts())
        assertEquals("band geplakt bij Jansen, € 12,50", scalar("SELECT edited_text FROM memory_user_edits WHERE memory_id = 1"))
        assertEquals("RECEIPT", scalar("SELECT media_type FROM memory_user_types WHERE memory_id = 1"))
        assertEquals("IMG_1234.jpg", scalar("SELECT media_name FROM raw_memories WHERE id = 1"))
        assertEquals("FIETS", scalar("SELECT s.code FROM derived_enrichments d JOIN spaces s ON s.id = d.space_id WHERE d.memory_id = 1"))
        assertEquals("1", scalar("SELECT space_user_locked FROM derived_enrichments WHERE memory_id = 1"))
        // v6: the old GPS label became a real location row.
        assertEquals("52.1601", scalar("SELECT printf('%.4f', latitude) FROM memory_locations WHERE memory_id = 1"))
        assertEquals("4.4970", scalar("SELECT printf('%.4f', longitude) FROM memory_locations WHERE memory_id = 1"))
        // v7: search rows are keyed by memory id and still match.
        assertEquals("1", scalar("SELECT docid FROM memory_fts WHERE memory_fts MATCH 'fietsenmaker'"))
        assertEquals("2", scalar("SELECT docid FROM memory_fts WHERE memory_fts MATCH 'tandarts'"))
        // v8: the vector survived the per-model table rebuild.
        assertEquals("1", scalar("SELECT COUNT(*) FROM memory_vectors WHERE memory_id = 1 AND model_id = 'kist-local-hash-256d'"))
        // v17: the photo is the memory's first file, with its place and what was read from it.
        assertEquals("media/KIST_20261210_101500_aaaaaa.jpg", scalar("SELECT media_rel_path FROM memory_files WHERE memory_id = 1 AND position = 0"))
        assertEquals("52.1601", scalar("SELECT printf('%.4f', latitude) FROM memory_files WHERE memory_id = 1"))
        assertEquals("JANSEN TWEEWIELERS 12,50", scalar("SELECT ocr_text FROM memory_file_readings WHERE file_id = (SELECT id FROM memory_files)"))
        // Media and settings.
        assertArrayEquals(ByteArray(5_000) { (it % 7).toByte() }, File(mediaDir, "KIST_20261210_101500_aaaaaa.jpg").readBytes())
        assertEquals("PANEL", context.getSharedPreferences("kist_ui", Context.MODE_PRIVATE).getString("header_style", null))
    }

    @Test
    fun `wrong passphrase and damaged files leave the vault untouched`() = runBlocking {
        addMemory("one", media = "KIST_a.jpg")
        val backup = export()
        addMemory("two")

        try {
            manager.prepareRestore(ByteArrayInputStream(backup), "verkeerd wachtwoord".toCharArray(), null)
            fail("expected WrongPassphrase")
        } catch (_: BackupException.WrongPassphrase) {
        }
        val damaged = backup.copyOf().also { it[it.size - 100] = (it[it.size - 100].toInt() xor 1).toByte() }
        try {
            manager.prepareRestore(ByteArrayInputStream(damaged), passphrase, null)
            fail("expected Corrupt")
        } catch (_: BackupException.Corrupt) {
        }
        try {
            manager.prepareRestore(ByteArrayInputStream(backup.copyOf(backup.size / 2)), passphrase, null)
            fail("expected Corrupt")
        } catch (_: BackupException.Corrupt) {
        }
        assertEquals(listOf("one", "two"), texts())
        assertTrue(File(mediaDir, "KIST_a.jpg").exists())
        assertFalse(File(context.filesDir, "backup-restore-staging").exists())
    }

    @Test
    fun `backup from a newer schema is refused`() = runBlocking {
        addMemory("from the future")
        dbHelper.writableDatabase.version = KistDatabaseHelper.DATABASE_VERSION + 1
        val backup = try {
            export()
        } finally {
            dbHelper.writableDatabase.version = KistDatabaseHelper.DATABASE_VERSION
        }
        try {
            manager.prepareRestore(ByteArrayInputStream(backup), passphrase, null)
            fail("expected UnsupportedVersion")
        } catch (_: BackupException.UnsupportedVersion) {
        }
    }

    @Test
    fun `missing media is counted, not fatal`() = runBlocking {
        val id = addMemory("one of three photos gone", media = "KIST_first.jpg")
        addFile(id, "KIST_missing.jpg", position = 1)
        File(mediaDir, "KIST_third.jpg").writeText("third")
        addFile(id, "KIST_third.jpg", position = 2)
        val backup = export()
        val preview = manager.prepareRestore(ByteArrayInputStream(backup), passphrase, null)
        assertEquals(1, preview.missingMediaCount)
        manager.discardRestore()
        assertFalse(File(context.filesDir, "backup-restore-staging").exists())
    }

    @Test
    fun `interrupted swap is rolled back at start-up`() {
        addMemory("keep me", media = "KIST_keep.jpg")
        dbHelper.close()
        val dbFile = context.getDatabasePath(KistDatabaseHelper.DATABASE_NAME)
        val previous = File(context.filesDir, "backup-restore-previous").apply { mkdirs() }
        // Simulate a crash right after the live vault was moved aside and a half restore was placed.
        assertTrue(dbFile.renameTo(File(previous, dbFile.name)))
        File(dbFile.path + "-wal").let { if (it.exists()) it.renameTo(File(previous, it.name)) }
        assertTrue(mediaDir.renameTo(File(previous, "media")))
        dbFile.writeBytes(ByteArray(10))
        // A half-placed backup left its own media behind, so media/ exists and is not empty.
        File(mediaDir.apply { mkdirs() }, "KIST_from_backup.jpg").writeBytes(ByteArray(3))

        manager.cleanUpLeftovers()

        assertFalse(
            "left in previous: " + previous.walkTopDown().map { it.relativeTo(previous).path + ":" + it.length() }.toList(),
            previous.exists()
        )
        assertEquals(listOf("keep me"), texts())
        assertTrue(File(mediaDir, "KIST_keep.jpg").exists())
        assertFalse(File(mediaDir, "KIST_from_backup.jpg").exists())
    }

    /**
     * A worker or screen asking for the database while restore has the live vault moved aside used to get a fresh,
     * empty kist.db created at the live path. Now it waits and then reads the restored vault.
     */
    @Test
    fun `database requests during a restore swap wait for the restored vault`() {
        addMemory("from the backup")
        val backup = export()
        addMemory("only in the live vault")
        val preview = runBlocking { manager.prepareRestore(ByteArrayInputStream(backup), passphrase, null) }

        val seen = java.util.concurrent.LinkedBlockingQueue<Any>()
        manager.beforePlacingForTest = {
            val reader = Thread {
                seen += runCatching { texts() }.getOrElse { it }
            }.apply { start() }
            // Without the hold, the reader would answer here with an empty, newly created vault.
            reader.join(300)
            assertTrue("read the vault mid-swap: $seen", seen.isEmpty())
        }
        runBlocking { manager.commitRestore(preview) }
        manager.beforePlacingForTest = null

        assertEquals(listOf("from the backup"), seen.poll(10, java.util.concurrent.TimeUnit.SECONDS))
        assertEquals(listOf("from the backup"), texts())
    }

    @Test
    fun `restore stops every worker that touches the vault`() {
        assertEquals(
            setOf("kist-enrichment-queue", "kist-heavy-enrichment", "kist-place-resolve", "kist-geocode-backfill", "kist-geocode-new"),
            VaultBackupManager.VAULT_WORK_NAMES.toSet()
        )
    }

    @Test
    fun `completed swap leftovers are just deleted`() {
        addMemory("restored")
        val previous = File(context.filesDir, "backup-restore-previous").apply { mkdirs() }
        File(previous, KistDatabaseHelper.DATABASE_NAME).writeBytes(ByteArray(10))
        File(previous, "COMMITTED").createNewFile()
        manager.cleanUpLeftovers()
        assertFalse(previous.exists())
        assertEquals(listOf("restored"), texts())
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `location, places and photo GPS all survive a round trip`() {
        addLocatedPhoto()
        val backup = export()
        restoreFrom(backup)
        assertEquals("Leiden 52,16 N 4,49 E", scalar("SELECT exif_location FROM raw_memories"))
        assertEquals("1", scalar("SELECT COUNT(*) FROM known_places"))
        assertTrue(ExifInterface(File(mediaDir, "KIST_gps.jpg")).latLong != null)
        assertEquals("1", scalar("SELECT COUNT(*) FROM memory_fts WHERE memory_fts MATCH 'Leiden'"))
    }

    @Test
    fun `file name says which app made it`() {
        val name = manager.suggestedFileName(java.time.LocalDateTime.of(2026, 12, 16, 21, 40))
        assertTrue(name, name.matches(Regex("kist(-dev)?-backup-2026-12-16-2140\\.kistbackup")))
    }
}
