package io.github.tebben.kist.backup

import android.content.ContentValues
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.data.KistDatabaseHelper
import io.github.tebben.kist.core.data.VaultBackupManager
import io.github.tebben.kist.core.engine.backup.BackupException
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
        manager = VaultBackupManager(
            context = context,
            dbHelper = dbHelper,
            settingsAllowlist = mapOf("kist_ui" to setOf("header_style")),
            appVersion = "test",
            iterations = 1_000
        )
        context.getSharedPreferences("kist_ui", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun addMemory(text: String, media: String? = null, bytes: ByteArray? = null): Long {
        if (media != null) File(mediaDir.apply { mkdirs() }, media).writeBytes(bytes ?: text.toByteArray())
        return dbHelper.writableDatabase.insert("raw_memories", null, ContentValues().apply {
            put("kind", if (media == null) "NOTE" else "IMAGE")
            put("raw_text", text)
            put("media_rel_path", media?.let { "media/$it" })
            put("captured_at_iso", "2026-12-16T21:00:00")
            put("captured_date", "2026-12-16")
            put("captured_time", "21:00")
        })
    }

    private fun texts(): List<String> = dbHelper.readableDatabase
        .rawQuery("SELECT raw_text FROM raw_memories ORDER BY id", null)
        .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    private fun export(includeLocation: Boolean = false): ByteArray = runBlocking {
        val out = ByteArrayOutputStream()
        manager.export(out, passphrase, includeLocation = includeLocation)
        out.toByteArray()
    }

    private fun gpsJpeg(name: String): File {
        val file = File(mediaDir.apply { mkdirs() }, name)
        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.RED) }
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(file).apply {
            setLatLong(52.0907, 5.1214)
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
            "UPDATE raw_memories SET kind = 'IMAGE', media_rel_path = 'media/KIST_gps.jpg', exif_location = 'Utrecht 52,09 N 5,12 E' WHERE id = ?",
            arrayOf(id)
        )
        dbHelper.writableDatabase.execSQL(
            "INSERT INTO memory_fts(memory_id, raw_text, ocr_text, summary, structured_facts, tags, exif_location) VALUES (?, 'koffie', '', '', '', '', 'Utrecht 52,09 N 5,12 E')",
            arrayOf(id)
        )
        dbHelper.writableDatabase.execSQL("CREATE TABLE IF NOT EXISTS known_places (id INTEGER PRIMARY KEY, name TEXT, latitude REAL, longitude REAL)")
        dbHelper.writableDatabase.execSQL("INSERT INTO known_places (name, latitude, longitude) VALUES ('Home', 52.09, 5.12)")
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
        addMemory("photo gone")
        dbHelper.writableDatabase.execSQL("UPDATE raw_memories SET media_rel_path = 'media/KIST_missing.jpg'")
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
        mediaDir.mkdirs()

        manager.cleanUpLeftovers()

        assertFalse(previous.exists())
        assertEquals(listOf("keep me"), texts())
        assertTrue(File(mediaDir, "KIST_keep.jpg").exists())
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
    fun `location is stripped by default from database, search index and photo EXIF`() {
        addLocatedPhoto()
        val backup = export()
        // The live vault keeps its location; only the backup copy is stripped.
        assertEquals("Utrecht 52,09 N 5,12 E", scalar("SELECT exif_location FROM raw_memories"))
        assertTrue(ExifInterface(File(mediaDir, "KIST_gps.jpg")).latLong != null)
        // Nothing in the decrypted archive mentions the place any more.
        val staging = java.io.File(context.cacheDir, "inspect").apply { deleteRecursively(); mkdirs() }
        io.github.tebben.kist.core.engine.backup.EncryptedBackupInputStream.open(ByteArrayInputStream(backup), passphrase).use {
            io.github.tebben.kist.core.engine.backup.BackupArchiveReader.extract(it, staging)
        }
        val dbBytes = File(staging, "kist.db").readBytes()
        assertFalse(String(dbBytes, Charsets.ISO_8859_1).contains("Utrecht"))

        restoreFrom(backup)

        assertNull(scalar("SELECT exif_location FROM raw_memories"))
        assertEquals("0", scalar("SELECT COUNT(*) FROM known_places"))
        assertEquals("0", scalar("SELECT COUNT(*) FROM memory_fts WHERE memory_fts MATCH 'Utrecht'"))
        val photo = ExifInterface(File(mediaDir, "KIST_gps.jpg"))
        assertNull(photo.latLong)
        assertEquals("Google", photo.getAttribute(ExifInterface.TAG_MAKE))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `location is kept when the user includes it`() {
        addLocatedPhoto()
        val backup = export(includeLocation = true)
        restoreFrom(backup)
        assertEquals("Utrecht 52,09 N 5,12 E", scalar("SELECT exif_location FROM raw_memories"))
        assertEquals("1", scalar("SELECT COUNT(*) FROM known_places"))
        assertTrue(ExifInterface(File(mediaDir, "KIST_gps.jpg")).latLong != null)
    }

    @Test
    fun `file name says which app made it`() {
        val name = manager.suggestedFileName(java.time.LocalDateTime.of(2026, 12, 16, 21, 40))
        assertTrue(name, name.matches(Regex("kist(-dev)?-backup-2026-12-16-2140\\.kistbackup")))
    }
}
