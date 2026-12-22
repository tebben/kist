package io.github.tebben.kist.core.data

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** The place of the backup is gone. */
class BackupFolderUnreachable(cause: Throwable? = null) : IOException("the folder cannot be reached", cause)

/** Where a backup lives: Google Drive in the app (`drive/DriveBackupFolder`), a plain directory in tests. */
interface BackupFolder {
    /** [size] is `null` when the storage does not say. */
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

/** A stream that can be dropped, so that what was written never becomes a file. */
interface AbortableOutput {
    fun abort()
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
