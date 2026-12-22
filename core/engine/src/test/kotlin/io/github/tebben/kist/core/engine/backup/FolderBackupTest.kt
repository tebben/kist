package io.github.tebben.kist.core.engine.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime

class FolderBackupTest {
    private val key = ByteArray(32) { it.toByte() }

    private fun seal(plain: ByteArray, context: String): ByteArray = ByteArrayOutputStream().also { out ->
        EncryptedBackupOutputStream.openWithFolderKey(out, key, context).use { it.write(plain) }
    }.toByteArray()

    private fun open(sealed: ByteArray, context: String, folderKey: ByteArray = key): ByteArray =
        EncryptedBackupInputStream.openWithFolderKey(ByteArrayInputStream(sealed), folderKey, context).use { it.readBytes() }

    @Test
    fun `a file comes back, and its size is known beforehand`() {
        val mib = BackupHeader.DEFAULT_CHUNK_SIZE
        for (size in listOf(0, 1, mib - 1, mib, mib + 1, 2 * mib)) {
            val plain = ByteArray(size) { (it % 251).toByte() }
            val sealed = seal(plain, "a")
            assertEquals(EncryptedBackupOutputStream.encryptedSize(size.toLong()), sealed.size.toLong())
            assertArrayEquals(plain, open(sealed, "a"))
        }
    }

    @Test
    fun `a file under another name or key is refused`() {
        val sealed = seal(byteArrayOf(1), "a")
        assertThrows(BackupException.Corrupt::class.java) { open(sealed, "b") }
        assertThrows(BackupException.Corrupt::class.java) { open(sealed, "a", ByteArray(32)) }
        assertThrows(BackupException.PartOfFolderBackup::class.java) {
            EncryptedBackupInputStream.open(ByteArrayInputStream(sealed), "long passphrase".toCharArray())
        }
    }

    @Test
    fun `the folder key opens with its passphrase only`() {
        val sealed = FolderBackup.sealKey(key, "fiets regen dijk".toCharArray(), iterations = 1_000)
        assertArrayEquals(key, FolderBackup.openKey(sealed, "fiets regen dijk".toCharArray()))
        assertThrows(BackupException.WrongPassphrase::class.java) { FolderBackup.openKey(sealed, "fiets regen dak".toCharArray()) }
    }

    @Test
    fun `stored names are stable and give nothing away`() {
        val file = BackupFileRef("KIST_20261216_210000_aaaaaa.jpg", 10)
        val name = FolderBackup.storedName(key, file)
        assertTrue(FolderBackup.isStoredName(name))
        assertEquals(name, FolderBackup.storedName(key, file.copy()))
        assertNotEquals(name, FolderBackup.storedName(key, file.copy(size = 11)))
        assertNotEquals(name, FolderBackup.storedName(ByteArray(32), file))
        assertFalse(FolderBackup.isStoredName("holiday.jpg"))
    }

    @Test
    fun `version names round trip and other files are ignored`() {
        val at = LocalDateTime.of(2026, 12, 22, 3, 15, 7)
        val name = FolderBackup.versionName(at, 1234)
        assertEquals("kist-2026-12-22-031507-1234.kistversion", name)
        assertEquals(FolderBackupVersion(name, at, 1234), FolderBackup.parseVersion(name))
        assertNull(FolderBackup.parseVersion("kist-2026-13-45-031507-1234.kistversion"))
        assertNull(FolderBackup.parseVersion("kist-backup-2026-12-22-0315.kistbackup"))
    }

    @Test
    fun `file list refuses names outside media`() {
        val files = listOf(BackupFileRef("a.jpg", 1), BackupFileRef("b.pdf", 0))
        assertEquals(files, BackupFileRef.decode(BackupFileRef.encode(files)))
        for (bad in listOf("../kist.db\t1\n", "a.jpg\n", "a.jpg\tx\n", "a/b.jpg\t1\n")) {
            assertThrows(BackupException.Corrupt::class.java) { BackupFileRef.decode(bad.toByteArray()) }
        }
    }

    private fun version(day: Int, hour: Int = 3, month: Int = 12) =
        LocalDateTime.of(2026, month, day, hour, 0).let { FolderBackupVersion(FolderBackup.versionName(it, 1), it, 1) }

    @Test
    fun `keeps today, seven days and four weeks`() {
        // 22 December 2026 is a Tuesday.
        val daily = (1..22).map { version(it) }
        val kept = FolderBackupRetention.keep(daily + version(22, hour = 9) + version(21, hour = 9))
        assertEquals(
            listOf(version(6), version(13), version(16), version(17), version(18), version(19), version(20)) +
                listOf(version(21, 9), version(22), version(22, 9)),
            kept.sortedBy { it.at }
        )
    }

    @Test
    fun `versions made by hand stay and do not push automatic ones out`() {
        val at = LocalDateTime.of(2026, 1, 1, 12, 0)
        val name = FolderBackup.versionName(at, 5, byHand = true)
        val hand = FolderBackup.parseVersion(name)!!
        assertEquals("kist-2026-01-01-120000-5-hand.kistversion", name)
        assertTrue(hand.byHand)
        val daily = (1..22).map { version(it) }
        assertEquals(FolderBackupRetention.keep(daily) + hand, FolderBackupRetention.keep(daily + hand))
    }

    @Test
    fun `old versions stay when there are no newer ones`() {
        val old = listOf(version(1, month = 3), version(2, month = 6))
        assertEquals(old.toSet(), FolderBackupRetention.keep(old))
        assertEquals(emptySet<FolderBackupVersion>(), FolderBackupRetention.keep(emptyList()))
    }
}
