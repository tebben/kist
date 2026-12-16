package io.github.tebben.kist.core.engine.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Properties
import java.util.Random
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupArchiveTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val passphrase = "twee koffie en een stroopwafel".toCharArray()

    private val manifest = BackupManifest(
        createdAtIso = "2026-12-16T21:40:00",
        sourceAppId = "io.github.tebben.kist.debug",
        sourceAppVersion = "0.1.0",
        databaseVersion = 4,
        memoryCount = 12,
        mediaCount = 2,
        mediaBytes = 70_000
    )

    private fun file(name: String, size: Int, seed: Long): File =
        tmp.newFile(name).apply { writeBytes(ByteArray(size).also { Random(seed).nextBytes(it) }) }

    /** Writes a full encrypted backup the way the app does, returning the file bytes. */
    private fun backup(media: List<File>, m: BackupManifest = manifest.copy(mediaCount = media.size)): ByteArray {
        val db = file("kist.db", 20_000, 1)
        val settings = Properties().apply { setProperty("kist_ui/header_style", "s:PANEL") }
        val out = ByteArrayOutputStream()
        val enc = EncryptedBackupOutputStream.open(out, passphrase, iterations = 1_000, chunkSize = 4096)
        BackupArchiveWriter(enc).use { w ->
            w.writeManifest(m)
            w.writeSettings(settings)
            w.writeDatabase(db)
            media.forEach { w.writeMedia(it) }
        }
        return out.toByteArray()
    }

    private fun restore(bytes: ByteArray, pass: CharArray = passphrase): StagedBackup {
        val staging = tmp.newFolder()
        return EncryptedBackupInputStream.open(ByteArrayInputStream(bytes), pass).use { input ->
            BackupArchiveReader.extract(input, staging)
        }
    }

    @Test
    fun `full encrypted round trip restores database, media, settings and manifest`() {
        val photo = file("KIST_20261216_214000_ab12cd.jpg", 50_000, 2)
        val pdf = file("KIST_20261216_214100_ef34ab.pdf", 20_000, 3)
        val staged = restore(backup(listOf(photo, pdf)))

        assertEquals(manifest, staged.manifest)
        assertEquals("s:PANEL", staged.settings.getProperty("kist_ui/header_style"))
        assertArrayEquals(File(tmp.root, "kist.db").readBytes(), staged.databaseFile.readBytes())
        assertEquals(2, staged.mediaFiles)
        assertArrayEquals(photo.readBytes(), File(staged.mediaDir, photo.name).readBytes())
        assertArrayEquals(pdf.readBytes(), File(staged.mediaDir, pdf.name).readBytes())
    }

    @Test
    fun `progress reports every plaintext byte`() {
        val photo = file("KIST_a.jpg", 33_333, 4)
        var written = 0L
        val out = ByteArrayOutputStream()
        BackupArchiveWriter(EncryptedBackupOutputStream.open(out, passphrase, iterations = 1_000)).use { w ->
            w.writeManifest(manifest.copy(mediaCount = 1))
            w.writeDatabase(file("db", 1_000, 5)) { written += it }
            w.writeMedia(photo) { n -> written += n }
        }
        assertEquals(34_333L, written)
        var read = 0L
        EncryptedBackupInputStream.open(ByteArrayInputStream(out.toByteArray()), passphrase).use {
            BackupArchiveReader.extract(it, tmp.newFolder()) { n -> read += n }
        }
        assertEquals(34_333L, read)
    }

    @Test
    fun `wrong passphrase leaves the staging folder empty`() {
        val bytes = backup(emptyList())
        val staging = tmp.newFolder()
        assertThrows(BackupException.WrongPassphrase::class.java) {
            EncryptedBackupInputStream.open(ByteArrayInputStream(bytes), "nope nope nope".toCharArray()).use {
                BackupArchiveReader.extract(it, staging)
            }
        }
        assertEquals(0, staging.listFiles()!!.size)
    }

    @Test
    fun `cut-off backup fails even when the zip itself looks finished`() {
        val bytes = backup(listOf(file("KIST_b.jpg", 30_000, 6)))
        // Drop the final chunk: everything left still authenticates, but the end-of-file marker is gone.
        val sealed = 4096 + 16
        val chunks = (bytes.size - BackupHeader.SIZE + sealed - 1) / sealed
        val cut = bytes.copyOf(BackupHeader.SIZE + (chunks - 1) * sealed)
        assertThrows(BackupException.Corrupt::class.java) { restore(cut) }
    }

    @Test
    fun `flipped byte deep in the media fails`() {
        val bytes = backup(listOf(file("KIST_c.jpg", 30_000, 7)))
        bytes[bytes.size - 5000] = (bytes[bytes.size - 5000].toInt() xor 0x40).toByte()
        assertThrows(BackupException.Corrupt::class.java) { restore(bytes) }
    }

    @Test
    fun `media count must match the manifest`() {
        val bytes = backup(listOf(file("KIST_d.jpg", 100, 8)), manifest.copy(mediaCount = 3))
        assertThrows(BackupException.Corrupt::class.java) { restore(bytes) }
    }

    @Test
    fun `newer archive version is refused`() {
        val p = manifest.toProperties().apply { setProperty("archive_version", "2") }
        assertThrows(BackupException.UnsupportedVersion::class.java) { BackupManifest.fromProperties(p) }
    }

    @Test
    fun `location flag defaults to left out for older manifests`() {
        val p = manifest.copy(locationIncluded = true).toProperties()
        assertTrue(BackupManifest.fromProperties(p).locationIncluded)
        p.remove("location_included")
        assertFalse(BackupManifest.fromProperties(p).locationIncluded)
    }

    @Test
    fun `manifest without required keys is corrupt`() {
        val p = manifest.toProperties().apply { remove("memory_count") }
        assertThrows(BackupException.Corrupt::class.java) { BackupManifest.fromProperties(p) }
    }

    @Test
    fun `entry names are a closed set`() {
        assertTrue(BackupArchive.isAllowedEntry("manifest.properties"))
        assertTrue(BackupArchive.isAllowedEntry("db/kist.db"))
        assertTrue(BackupArchive.isAllowedEntry("media/KIST_20261216_214000_ab12cd.jpg"))
        listOf(
            "../kist.db", "/data/data/x", "media/../db/kist.db", "media/a/b.jpg", "media/.hidden",
            "media/", "db/other.db", "shared_prefs/kist_app_lock.xml", "media/a\\b.jpg", "media/..jpg",
            "models/gemma.litertlm"
        ).forEach { assertFalse(it, BackupArchive.isAllowedEntry(it)) }
        assertNull(BackupArchive.mediaFileName("media/x/../../y"))
    }

    private fun plainZip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, data) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun manifestBytes(m: BackupManifest = manifest.copy(mediaCount = 0)): ByteArray =
        ByteArrayOutputStream().also { m.toProperties().store(it, null) }.toByteArray()

    @Test
    fun `zip slip and unknown entries are refused without writing outside staging`() {
        val staging = tmp.newFolder("staging")
        listOf("../evil.txt", "media/../../evil.txt", "shared_prefs/x.xml").forEach { name ->
            val zip = plainZip("manifest.properties" to manifestBytes(), name to "x".toByteArray())
            assertThrows(name, BackupException.Corrupt::class.java) {
                BackupArchiveReader.extract(ByteArrayInputStream(zip), staging)
            }
        }
        assertFalse(File(tmp.root, "evil.txt").exists())
    }

    @Test
    fun `archives without manifest or database are refused`() {
        val noDb = plainZip("manifest.properties" to manifestBytes())
        assertThrows(BackupException.Corrupt::class.java) { BackupArchiveReader.extract(ByteArrayInputStream(noDb), tmp.newFolder()) }
        val noManifest = plainZip("db/kist.db" to ByteArray(10))
        assertThrows(BackupException.Corrupt::class.java) { BackupArchiveReader.extract(ByteArrayInputStream(noManifest), tmp.newFolder()) }
    }

    @Test
    fun `writer refuses media names it could not restore`() {
        val bad = tmp.newFile(".hidden")
        val w = BackupArchiveWriter(ByteArrayOutputStream())
        assertThrows(IllegalArgumentException::class.java) { w.writeMedia(bad) }
    }
}
