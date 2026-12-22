package io.github.tebben.kist.backup

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.core.data.AbortableOutput
import io.github.tebben.kist.core.data.BackupFolder
import io.github.tebben.kist.core.data.SecretWrapper
import io.github.tebben.kist.core.data.drive.DriveAuth
import io.github.tebben.kist.core.data.drive.DriveBackupFolder
import io.github.tebben.kist.core.data.drive.DriveClient
import io.github.tebben.kist.core.data.drive.DriveEndpoints
import io.github.tebben.kist.core.data.drive.DriveFull
import io.github.tebben.kist.core.data.drive.DriveSignInStep
import io.github.tebben.kist.core.data.drive.DriveSignedOut
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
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
import java.io.IOException

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class DriveBackupFolderTest {
    private val drive = FakeDrive()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val endpoints = DriveEndpoints(drive.url, drive.url, "${drive.url}/upload")
    private var time = 0L
    private val pauses = ArrayList<Long>()

    private object NoWrapper : SecretWrapper {
        override fun wrap(secret: ByteArray) = secret.reversedArray()
        override fun unwrap(wrapped: ByteArray) = wrapped.reversedArray()
    }

    private val auth = DriveAuth(context, "id", "secret", NoWrapper, endpoints) { time }
    private val folder get() = DriveBackupFolder(DriveClient(auth, endpoints) { pauses += it })

    @Before
    fun setUp() {
        assertEquals(DriveSignInStep.Done("someone@example.com"), auth.checkSignIn(auth.startSignIn()))
    }

    @After
    fun tearDown() = drive.close()

    private fun bytes(size: Int) = ByteArray(size) { (it % 251).toByte() }

    @Test
    fun `signing in waits for the user and keeps the account`() {
        auth.signOut()
        assertTrue(drive.revoked)
        assertNull(auth.account)
        assertThrows(DriveSignedOut::class.java) { folder.list() }
        drive.revoked = false

        val code = auth.startSignIn()
        assertEquals("GQVQ-JKEC", code.userCode)
        drive.pending += listOf("authorization_pending", "slow_down", "access_denied")
        assertEquals(DriveSignInStep.Waiting, auth.checkSignIn(code))
        assertEquals(DriveSignInStep.SlowDown, auth.checkSignIn(code))
        assertEquals(DriveSignInStep.Refused, auth.checkSignIn(code))
        drive.grantedScope = "openid"
        assertEquals("the box for Drive was left empty", DriveSignInStep.Refused, auth.checkSignIn(code))
        assertNull(auth.account)
        drive.grantedScope = "https://www.googleapis.com/auth/drive.file"
        assertEquals(DriveSignInStep.Done("someone@example.com"), auth.checkSignIn(code))
        assertEquals("someone@example.com", auth.account)
    }

    @Test
    fun `an old token is renewed, a revoked one is reported`() {
        time += 3_600_000
        drive.validToken = "access-2"
        folder.list()
        // Refused before its time: renewed once.
        drive.validToken = "access-3"
        folder.list()
        drive.validToken = "access-4"
        drive.revoked = true
        assertThrows(DriveSignedOut::class.java) { folder.list() }
    }

    @Test
    fun `files of any size come back, in pieces of 8 MiB`() {
        val mib = 1024 * 1024
        for (size in listOf(0, 1, 8 * mib, 8 * mib + 1, 17 * mib)) {
            val data = bytes(size)
            folder.create("$size").use { it.write(data) }
            assertArrayEquals(data, folder.open("$size").use { it.readBytes() })
        }
        assertEquals(5, folder.list().size)
        assertEquals(BackupFolder.Entry("1", 1), folder.list().first { it.name == "1" })
    }

    @Test
    fun `an upload goes on after a dropped connection and a piece kept in part`() {
        val data = bytes(20 * 1024 * 1024)
        var puts = 0
        drive.intercept = { r ->
            val isPiece = r.path.startsWith("/session/") && r.body.isNotEmpty()
            if (isPiece && ++puts == 2) FakeDrive.Answer(FakeDrive.DROP) else null
        }
        drive.keepOnly = 512 * 1024
        folder.create("video").use { it.write(data) }
        assertArrayEquals(data, folder.open("video").use { it.readBytes() })
        assertTrue(pauses.isNotEmpty())
    }

    @Test
    fun `an answer that got lost does not upload the file twice`() {
        val data = bytes(1000)
        var lost = false
        drive.loseAnswer = { r -> (r.path.startsWith("/session/") && !lost).also { if (it) lost = true } }
        folder.create("a").use { it.write(data) }
        assertEquals(1, drive.files.values.count { it.name == "a" })
    }

    @Test
    fun `an upload that is given up leaves nothing`() {
        val out = folder.create("a")
        out.write(bytes(9 * 1024 * 1024))
        (out as AbortableOutput).abort()
        out.close()
        assertEquals(emptyList<BackupFolder.Entry>(), folder.list())
    }

    @Test
    fun `lists every page, and deletes or replaces all files of a name`() {
        drive.pageSize = 2
        val root = folder
        repeat(3) { drive.add("same", "root", false, bytes(it)) }
        drive.add("other", "root", false, bytes(1))
        assertEquals(setOf("same", "other"), root.list().map { it.name }.toSet())
        root.create("same").use { it.write(bytes(7)) }
        assertEquals(listOf(7), drive.files.values.filter { it.name == "same" }.map { it.bytes.size })
        root.delete("same")
        assertEquals(listOf("other"), root.list().map { it.name })
    }

    @Test
    fun `a folder is made once and found again`() {
        assertNull(folder.folder("Kist backup", create = false))
        folder.folder("Kist backup", create = true)!!.create("x").use { it.write(1) }
        assertNotNull(folder.folder("Kist backup", create = true))
        assertEquals(1, drive.files.values.count { it.isFolder })
        assertFalse(folder.list().any { it.name == "Kist backup" })
    }

    @Test
    fun `waits when Google is busy, and gives up in the end`() {
        var left = 2
        drive.intercept = { if (left-- > 0) drive.error(403, "userRateLimitExceeded") else null }
        folder.list()
        assertEquals(listOf(2000L, 4000L), pauses)
        drive.intercept = { FakeDrive.Answer(500) }
        assertThrows(IOException::class.java) { folder.list() }
    }

    @Test
    fun `a full Drive is said as such`() {
        drive.intercept = { r -> if (r.path == "/upload/files") drive.error(403, "storageQuotaExceeded") else null }
        assertThrows(DriveFull::class.java) { folder.create("a").use { it.write(1) } }
    }
}
