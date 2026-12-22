package io.github.tebben.kist.backup

import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.core.data.BackupFolder
import io.github.tebben.kist.core.data.BackupFolderUnreachable
import io.github.tebben.kist.core.data.SafBackupFolder
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/** [SafBackupFolder] against a small documents provider over a real directory, as a storage app on the phone would be. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class SafBackupFolderTest {
    private val root = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "saf")
    private lateinit var provider: DirectoryProvider
    private lateinit var folder: BackupFolder

    @Before
    fun setUp() {
        root.deleteRecursively()
        root.mkdirs()
        val info = ProviderInfo().apply {
            authority = AUTHORITY
            exported = true
            grantUriPermissions = true
            readPermission = android.Manifest.permission.MANAGE_DOCUMENTS
            writePermission = android.Manifest.permission.MANAGE_DOCUMENTS
        }
        provider = Robolectric.buildContentProvider(DirectoryProvider::class.java).create(info).get()
        provider.root = root
        folder = open()
    }

    private fun open() = SafBackupFolder.fromTree(
        ApplicationProvider.getApplicationContext<Context>().contentResolver,
        DocumentsContract.buildTreeDocumentUri(AUTHORITY, "root")
    )

    @Test
    fun `writes, lists, replaces, reads and deletes`() {
        folder.create("a.kistfile").use { it.write(ByteArray(10)) }
        folder.create("a.kistfile").use { it.write(byteArrayOf(1, 2, 3)) }
        assertEquals(listOf(BackupFolder.Entry("a.kistfile", 3)), folder.list())
        assertArrayEquals(byteArrayOf(1, 2, 3), open().apply { list() }.open("a.kistfile").use { it.readBytes() })
        folder.delete("a.kistfile")
        assertEquals(emptyList<BackupFolder.Entry>(), folder.list())
        assertThrows(FileNotFoundException::class.java) { folder.open("a.kistfile") }
    }

    @Test
    fun `a subfolder is made once and found again`() {
        assertNull(folder.folder("files", create = false))
        folder.folder("files", create = true)!!.create("x").use { it.write(1) }
        assertNotNull(open().folder("files", create = true))
        assertEquals(1, root.listFiles()!!.size)
        assertTrue(File(root, "files/x").isFile)
        assertEquals("subfolders are not listed as files", 0, folder.list().size)
    }

    @Test
    fun `a storage app that renames files is refused`() {
        provider.rename = true
        assertThrows(IOException::class.java) { folder.create("a.kistfile") }
        assertEquals(0, root.listFiles()!!.size)
    }

    @Test
    fun `a folder that is gone is unreachable`() {
        root.deleteRecursively()
        assertThrows(BackupFolderUnreachable::class.java) { folder.list() }
    }

    class DirectoryProvider : DocumentsProvider() {
        lateinit var root: File
        var rename = false

        override fun onCreate() = true
        private fun file(id: String) = if (id == "root") root else File(root, id.removePrefix("root/"))
        private fun MatrixCursor.add(id: String) = file(id).let { f ->
            newRow().add(Document.COLUMN_DOCUMENT_ID, id).add(Document.COLUMN_DISPLAY_NAME, f.name)
                .add(Document.COLUMN_MIME_TYPE, if (f.isDirectory) Document.MIME_TYPE_DIR else "application/octet-stream")
                .add(Document.COLUMN_SIZE, f.length())
        }

        override fun queryRoots(projection: Array<String>?): Cursor = MatrixCursor(projection ?: emptyArray())
        override fun queryDocument(id: String, projection: Array<String>?): Cursor = MatrixCursor(projection!!).apply { add(id) }
        override fun queryChildDocuments(id: String, projection: Array<String>?, sortOrder: String?): Cursor {
            val children = file(id).listFiles() ?: throw FileNotFoundException(id)
            return MatrixCursor(projection!!).apply { children.forEach { add("$id/${it.name}") } }
        }

        override fun isChildDocument(parentId: String, id: String) = id.startsWith(parentId)
        override fun createDocument(parentId: String, mimeType: String, name: String): String {
            val stored = if (rename) "$name.bin" else name
            File(file(parentId), stored).let { if (mimeType == Document.MIME_TYPE_DIR) it.mkdir() else it.createNewFile() }
            return "$parentId/$stored"
        }

        override fun deleteDocument(id: String) { file(id).deleteRecursively() }
        override fun openDocument(id: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor =
            ParcelFileDescriptor.open(file(id), ParcelFileDescriptor.parseMode(mode))
    }

    private companion object { const val AUTHORITY = "io.github.tebben.kist.test.documents" }
}
