package io.github.tebben.kist.backup

import android.content.ContentValues
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkManager
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.data.BackupFolder
import io.github.tebben.kist.core.data.BackupFolderTaken
import io.github.tebben.kist.core.data.FileBackupFolder
import io.github.tebben.kist.core.data.FolderBackupManager
import io.github.tebben.kist.core.data.FolderBackupStore
import io.github.tebben.kist.core.data.KistDatabaseHelper
import io.github.tebben.kist.core.data.PlaceResolveWorker
import io.github.tebben.kist.core.data.SecretWrapper
import io.github.tebben.kist.core.data.VaultBackupManager
import io.github.tebben.kist.core.data.drive.DriveAuth
import io.github.tebben.kist.core.data.drive.DriveBackupFolder
import io.github.tebben.kist.core.data.drive.DriveClient
import io.github.tebben.kist.core.data.drive.DriveEndpoints
import io.github.tebben.kist.core.data.drive.DriveSignedOut
import io.github.tebben.kist.core.engine.backup.BackupException
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.Clock
import java.time.Duration

/** The automatic backup on a real (Robolectric native) SQLite vault, with a plain directory as the folder. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class FolderBackupManagerTest {
    private lateinit var context: Context
    private lateinit var dbHelper: KistDatabaseHelper
    private lateinit var vault: VaultBackupManager
    private lateinit var store: FolderBackupStore
    private lateinit var manager: FolderBackupManager
    private lateinit var tree: File
    private lateinit var pinned: Clock
    private val pass get() = "fiets regen dijk koffie".toCharArray()

    private val mediaDir get() = File(context.filesDir, "media").apply { mkdirs() }
    private val backupDir get() = tree.listFiles()!!.single { it.isDirectory }
    private val storedFiles get() = File(backupDir, "files").listFiles()!!.sortedBy { it.name }
    private val versions get() = backupDir.listFiles()!!.filter { it.name.endsWith(".kistversion") }.sortedBy { it.name }

    /** The Android Keystore does not exist on the JVM. */
    private object FlipWrapper : SecretWrapper {
        override fun wrap(secret: ByteArray) = ByteArray(secret.size) { (secret[it].toInt() xor 0x5A).toByte() }
        override fun unwrap(wrapped: ByteArray) = wrap(wrapped)
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbHelper = (context as KistApplication).container.dbHelper
        val work = WorkManager.getInstance(context)
        val deadline = System.currentTimeMillis() + 10_000
        while (work.getWorkInfosForUniqueWork(PlaceResolveWorker.UNIQUE_WORK_NAME).get().any { !it.state.isFinished }) {
            check(System.currentTimeMillis() < deadline) { "place-resolve worker did not finish" }
            Thread.sleep(20)
        }
        pinned = KistClock.clock
        vault = VaultBackupManager(context, dbHelper, emptyMap(), "test", iterations = 1_000)
        tree = File(context.cacheDir, "picked").apply { deleteRecursively(); mkdirs() }
        store = FolderBackupStore(context, FlipWrapper)
        manager = manager()
    }

    @After
    fun tearDown() = KistClock.use(pinned)

    private fun manager(open: () -> BackupFolder = { FileBackupFolder(tree) }) =
        FolderBackupManager(context, vault, store, iterations = 1_000, openRoot = open)

    private fun addMemory(text: String, media: String? = null, bytes: ByteArray = text.toByteArray()) {
        media?.let { File(mediaDir, it).writeBytes(bytes) }
        val id = dbHelper.writableDatabase.insert("raw_memories", null, ContentValues().apply {
            put("kind", if (media == null) "NOTE" else "IMAGE")
            put("raw_text", text)
            put("media_rel_path", media?.let { "media/$it" })
            put("captured_at_iso", "2026-12-16T21:00:00")
            put("captured_date", "2026-12-16")
            put("captured_time", "21:00")
        })
        if (media != null) dbHelper.writableDatabase.execSQL(
            "INSERT INTO memory_files (memory_id, position, kind, media_rel_path, added_at_iso) VALUES (?, 0, 'IMAGE', ?, 'x')",
            arrayOf<Any>(id, "media/$media")
        )
    }

    private fun deleteMemory(text: String, media: String) {
        dbHelper.writableDatabase.execSQL("DELETE FROM memory_files WHERE media_rel_path = ?", arrayOf("media/$media"))
        dbHelper.writableDatabase.execSQL("DELETE FROM raw_memories WHERE raw_text = ?", arrayOf(text))
        File(mediaDir, media).delete()
    }

    private fun texts(): List<String> = dbHelper.readableDatabase
        .rawQuery("SELECT raw_text FROM raw_memories ORDER BY id", null)
        .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    private fun turnOn() = runBlocking { manager.setUp(pass) }
    private fun run(byHand: Boolean = false) = runBlocking { manager.run(byHand) }
    private fun nextDay() = KistClock.use(Clock.offset(KistClock.clock, Duration.ofDays(1)))

    private fun restore(index: Int = 0) = runBlocking {
        manager.refresh()
        vault.commitRestore(manager.prepareRestore(store.status.value!!.history[index].name))
    }

    @Test
    fun `later runs write only new files`() {
        addMemory("photo one", "one.jpg", ByteArray(3_000_000) { (it % 251).toByte() })
        turnOn()
        assertEquals(1, run().newFiles)
        val first = storedFiles.single()
        first.setLastModified(1_000_000)

        nextDay()
        addMemory("photo two", "two.jpg")
        val result = run()

        assertEquals(1, result.newFiles)
        assertEquals(2, result.fileCount)
        assertEquals(2, storedFiles.size)
        assertEquals(1_000_000, first.lastModified())
        assertEquals(2, versions.size)
        assertEquals("2026-12-17T10:30", store.status.value?.history?.first()?.atIso)
    }

    @Test
    fun `a day without changes writes nothing`() {
        addMemory("note")
        turnOn()
        assertTrue(run().versionWritten)
        nextDay()
        assertFalse(run().versionWritten)
        assertEquals(1, versions.size)
        assertEquals("2026-12-16T10:30", store.status.value?.history?.first()?.atIso)
        assertEquals("2026-12-17T10:30", store.status.value?.lastRunIso)
        // Someone emptied the folder: back up again although nothing changed here.
        versions.single().delete()
        assertTrue(run().versionWritten)
    }

    @Test
    fun `an older version restores with its photos`() {
        val photo = ByteArray(2_500_000) { (it % 249).toByte() }
        addMemory("photo one", "one.jpg", photo)
        turnOn()
        run()
        nextDay()
        deleteMemory("photo one", "one.jpg")
        addMemory("later")
        run()

        restore(index = 1)

        assertEquals(listOf("photo one"), texts())
        assertArrayEquals(photo, File(mediaDir, "one.jpg").readBytes())
        // The backup itself goes on after a restore.
        assertNotNull(store.status.value)
        assertTrue(run().versionWritten)
    }

    @Test
    fun `every photo of a memory comes back, in order`() {
        addMemory("holiday", "a.jpg")
        fun addPhoto(name: String, position: Int) {
            File(mediaDir, name).writeText(name)
            dbHelper.writableDatabase.execSQL(
                "INSERT INTO memory_files (memory_id, position, kind, media_rel_path, added_at_iso) SELECT id, ?, 'IMAGE', ?, 'x' FROM raw_memories",
                arrayOf<Any>(position, "media/$name")
            )
        }
        addPhoto("c.jpg", 1)
        addPhoto("b.jpg", 2)
        turnOn()
        assertEquals(3, run().newFiles)
        nextDay()
        // A photo added to the memory later is the only new file; one taken out stays in the older version.
        addPhoto("d.jpg", 3)
        dbHelper.writableDatabase.execSQL("DELETE FROM memory_files WHERE media_rel_path = 'media/c.jpg'")
        File(mediaDir, "c.jpg").delete()
        val second = run()
        assertEquals(1, second.newFiles)
        assertEquals(3, second.fileCount)

        restore(index = 1)

        val files = dbHelper.readableDatabase.rawQuery("SELECT media_rel_path FROM memory_files ORDER BY position", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0).removePrefix("media/")) } }
        assertEquals(listOf("a.jpg", "c.jpg", "b.jpg"), files)
        assertEquals("c.jpg", File(mediaDir, "c.jpg").readText())
        assertEquals("b.jpg", File(mediaDir, "b.jpg").readText())
    }

    @Test
    fun `a deleted photo leaves the folder with the last version that has it`() {
        addMemory("keep", "keep.jpg")
        addMemory("gone", "gone.jpg")
        turnOn()
        run()
        deleteMemory("gone", "gone.jpg")
        File(backupDir, "mine.txt").writeText("not Kist's")
        File(backupDir, "files/holiday.jpg").writeText("not Kist's")
        repeat(40) {
            nextDay()
            addMemory("day $it")
            run()
            if (it == 0) assertEquals(3, storedFiles.size)
        }
        assertEquals(2, storedFiles.size) // keep.jpg and the user's own file.
        assertTrue(File(backupDir, "files/holiday.jpg").exists())
        assertTrue(File(backupDir, "mine.txt").exists())
        assertTrue("${versions.size} versions", versions.size in 9..10)
        restore()
        assertTrue(File(mediaDir, "keep.jpg").exists())
    }

    @Test
    fun `a stopped run leaves no half file and goes on later`() {
        addMemory("one", "one.jpg")
        addMemory("two", "two.jpg")
        turnOn()
        var filesLeft = 1
        class Failing(val inner: BackupFolder) : BackupFolder by inner {
            override fun folder(name: String, create: Boolean) = inner.folder(name, create)?.let(::Failing)
            override fun create(name: String): OutputStream {
                if (filesLeft-- > 0) return inner.create(name)
                val out = inner.create(name)
                return object : OutputStream() {
                    override fun write(b: Int) = throw IOException("write failed: ENOSPC (No space left on device)")
                    override fun close() = out.close()
                }
            }
        }
        assertThrows(IOException::class.java) { runBlocking { manager { Failing(FileBackupFolder(tree)) }.run(false) } }
        assertEquals(1, storedFiles.size)
        assertEquals(0, versions.size)
        assertEquals("There is no space left on this phone.", store.status.value?.problem)

        assertEquals(1, run().newFiles)
        assertEquals(2, storedFiles.size)
        assertNull(store.status.value?.problem)
    }

    @Test
    fun `cut-off files and versions are written again, not trusted`() {
        addMemory("one", "one.jpg", ByteArray(5000))
        turnOn()
        run()
        storedFiles.single().let { it.writeBytes(it.readBytes().copyOf(100)) }
        versions.single().let { it.writeBytes(it.readBytes().copyOf(100)) }
        val result = run()
        assertEquals(1, result.newFiles)
        assertTrue(result.versionWritten)
        assertEquals(1, versions.size)
        restore()
        assertEquals(5000, File(mediaDir, "one.jpg").length())
    }

    @Test
    fun `a damaged photo is counted, the rest comes back`() {
        addMemory("one", "one.jpg")
        addMemory("two", "two.jpg")
        turnOn()
        run()
        storedFiles.first().let { file -> file.writeBytes(file.readBytes().also { it[70] = (it[70] + 1).toByte() }) }
        val preview = runBlocking {
            manager.prepareRestore(store.status.value!!.history.single().name)
        }
        assertEquals(1, preview.missingMediaCount)
        assertEquals(2, preview.manifest.memoryCount)
    }

    @Test
    fun `a folder with a backup is carried on with its own passphrase`() {
        addMemory("one", "one.jpg")
        assertFalse(runBlocking { manager.hasBackup() })
        turnOn()
        run()
        runBlocking { manager.disconnect() }
        assertNull(store.status.value)
        assertTrue(runBlocking { manager.hasBackup() })
        assertThrows(BackupException.WrongPassphrase::class.java) {
            runBlocking { manager.setUp("another passphrase".toCharArray()) }
        }
        assertNull(store.status.value)
        turnOn()
        assertEquals(0, run().newFiles)
    }

    @Test
    fun `a backup made by hand is kept until it is deleted`() {
        addMemory("gone", "gone.jpg", ByteArray(1000))
        turnOn()
        run()
        // Nothing changed, but this one is meant to stay.
        assertTrue(run(byHand = true).versionWritten)
        assertFalse(run(byHand = true).versionWritten)
        deleteMemory("gone", "gone.jpg")
        repeat(40) { nextDay(); addMemory("day $it"); run() }

        val hand = store.status.value!!.history.single { it.byHand }
        assertEquals("2026-12-16T10:30", hand.atIso)
        assertEquals(1, storedFiles.size)
        val oldest = store.status.value!!.history.last()
        assertEquals(hand, oldest)

        runBlocking { manager.delete(hand.name) }
        assertEquals(0, storedFiles.size)
        assertTrue(store.status.value!!.history.none { it.byHand })
        restore()
        assertEquals(40, texts().size)
    }

    @Test
    fun `the list says what each version added`() {
        addMemory("one", "one.jpg", ByteArray(1000))
        addMemory("two", "two.jpg", ByteArray(500))
        turnOn()
        run()
        nextDay()
        addMemory("only text")
        run()
        val (second, first) = store.status.value!!.history
        assertEquals(2, first.newFiles)
        assertEquals(1500 + versions.first().length(), first.newBytes)
        assertEquals(0, second.newFiles)
        // Another phone reads the same list from the backup itself.
        val seen = store.status.value!!.history
        turnOn()
        assertEquals(seen, store.status.value!!.history)
    }

    @Test
    fun `the whole way over Google Drive and back on a new phone`() = FakeDrive().use { drive ->
        val endpoints = DriveEndpoints(drive.url, drive.url, "${drive.url}/upload")
        val auth = DriveAuth(context, "id", "secret", FlipWrapper, endpoints)
        auth.checkSignIn(auth.startSignIn())
        manager = manager { DriveBackupFolder(DriveClient(auth, endpoints) {}) }
        val photo = ByteArray(9_000_000) { (it % 241).toByte() }
        addMemory("photo", "one.jpg", photo)
        assertFalse(runBlocking { manager.hasBackup() })
        turnOn()
        run(byHand = true)
        assertTrue("nothing readable on Drive", drive.files.values.none { "one.jpg" in it.name || it.bytes.decodeToString().contains("photo") })

        // The new phone: no key, an empty vault, the same account.
        runBlocking { manager.disconnect() }
        deleteMemory("photo", "one.jpg")
        assertTrue(runBlocking { manager.hasBackup() })
        turnOn()
        restore()
        assertEquals(listOf("photo"), texts())
        assertArrayEquals(photo, File(mediaDir, "one.jpg").readBytes())

        drive.revoked = true
        drive.validToken = "another"
        assertThrows(DriveSignedOut::class.java) { run() }
        assertTrue(store.status.value!!.signedOut)
    }

    @Test
    fun `an empty vault never pushes out old versions`() {
        turnOn()
        assertFalse(run().versionWritten)
        assertEquals(0, versions.size)
    }

    @Test
    fun `a lost key file is put back and a swapped one is reported`() {
        addMemory("one")
        turnOn()
        run()
        val key = File(backupDir, "key.kistkey")
        val ours = key.readBytes()
        key.delete()
        run()
        assertArrayEquals(ours, key.readBytes())
        key.writeBytes(ByteArray(ours.size))
        assertThrows(BackupFolderTaken::class.java) { run() }
    }

    @Test
    fun `an exported file in the same folder is left alone`() {
        addMemory("one", "one.jpg")
        turnOn()
        val export = File(backupDir, "kist-backup-2026-12-01-1200.kistbackup")
        runBlocking { vault.export(export.outputStream(), pass) }
        val before = export.readBytes()
        repeat(40) { nextDay(); addMemory("day $it"); run() }
        assertArrayEquals(before, export.readBytes())
    }
}
