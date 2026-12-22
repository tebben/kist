package io.github.tebben.kist.core.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** The picked folder is gone, or Android no longer lets Kist into it. */
class BackupFolderUnreachable(cause: Throwable? = null) : IOException("the folder cannot be reached", cause)

/** The folder an automatic backup lives in: the Storage Access Framework in the app, a plain directory in tests. */
interface BackupFolder {
    /** [size] is `null` when the storage app does not say. */
    data class Entry(val name: String, val size: Long?)

    /** Files only, without subfolders. */
    fun list(): List<Entry>

    /** Creates [name], replacing a file that is already there. */
    fun create(name: String): OutputStream
    fun open(name: String): InputStream
    fun delete(name: String)

    /** The subfolder [name]; made when missing if [create], else `null`. */
    fun folder(name: String, create: Boolean): BackupFolder?
}

class FileBackupFolder(private val dir: File) : BackupFolder {
    override fun list(): List<BackupFolder.Entry> =
        (dir.listFiles() ?: throw BackupFolderUnreachable()).filter { it.isFile }.map { BackupFolder.Entry(it.name, it.length()) }

    override fun create(name: String): OutputStream = File(dir, name).outputStream()
    override fun open(name: String): InputStream = File(dir, name).inputStream()
    override fun delete(name: String) {
        if (!File(dir, name).delete()) throw IOException("could not delete $name")
    }

    override fun folder(name: String, create: Boolean): BackupFolder? {
        val child = File(dir, name)
        if (create) child.mkdirs()
        return if (child.isDirectory) FileBackupFolder(child) else null
    }
}

/** A folder inside a tree the user granted. Storage apps throw all kinds of exceptions; they leave here as [IOException]. */
class SafBackupFolder private constructor(
    private val resolver: ContentResolver,
    private val treeUri: Uri,
    private val folderUri: Uri
) : BackupFolder {
    private class Child(val name: String, val uri: Uri, val isFolder: Boolean, val size: Long?)

    /** Kept after the first look: a folder can hold thousands of files, and only Kist changes it during a run. */
    private var children: MutableMap<String, Child>? = null

    private fun children(refresh: Boolean = false): MutableMap<String, Child> {
        children?.let { if (!refresh) return it }
        val found = LinkedHashMap<String, Child>()
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, DocumentsContract.getDocumentId(folderUri))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
        try {
            val cursor = resolver.query(uri, columns, null, null) ?: throw BackupFolderUnreachable()
            cursor.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    found[name] = Child(
                        name = name,
                        uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, c.getString(0)),
                        isFolder = c.getString(2) == Document.MIME_TYPE_DIR,
                        size = if (c.isNull(3)) null else c.getLong(3)
                    )
                }
            }
        } catch (e: BackupFolderUnreachable) {
            throw e
        } catch (e: Exception) {
            throw BackupFolderUnreachable(e)
        }
        children = found
        return found
    }

    override fun list(): List<BackupFolder.Entry> =
        children(refresh = true).values.filterNot { it.isFolder }.map { BackupFolder.Entry(it.name, it.size) }

    override fun create(name: String): OutputStream {
        if (name in children()) delete(name)
        val uri = make(name, "application/octet-stream")
        return storage("could not write $name") { resolver.openOutputStream(uri, "w") }
    }

    override fun open(name: String): InputStream {
        val child = children()[name] ?: throw FileNotFoundException(name)
        return storage("could not read $name") { resolver.openInputStream(child.uri) }
    }

    override fun delete(name: String) {
        val child = children()[name] ?: return
        storage("could not delete $name") { DocumentsContract.deleteDocument(resolver, child.uri).takeIf { it } }
        children().remove(name)
    }

    override fun folder(name: String, create: Boolean): BackupFolder? {
        val child = children()[name]?.takeIf { it.isFolder }
        val uri = child?.uri ?: if (create) make(name, Document.MIME_TYPE_DIR) else return null
        return SafBackupFolder(resolver, treeUri, uri)
    }

    private fun make(name: String, mimeType: String): Uri {
        val uri = storage("could not create $name") { DocumentsContract.createDocument(resolver, folderUri, mimeType, name) }
        // A storage app may pick another name; Kist would never find that file again.
        val actual = storage("could not create $name") {
            resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }
        if (actual != name) {
            runCatching { DocumentsContract.deleteDocument(resolver, uri) }
            throw IOException("this folder does not keep file names")
        }
        children()[name] = Child(name, uri, mimeType == Document.MIME_TYPE_DIR, null)
        return uri
    }

    private fun <T : Any> storage(failure: String, block: () -> T?): T = try {
        block() ?: throw IOException(failure)
    } catch (e: SecurityException) {
        throw BackupFolderUnreachable(e)
    } catch (e: IOException) {
        throw e
    } catch (e: RuntimeException) {
        throw IOException(failure, e)
    }

    companion object {
        fun fromTree(resolver: ContentResolver, treeUri: Uri): SafBackupFolder = SafBackupFolder(
            resolver,
            treeUri,
            DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
        )
    }
}
