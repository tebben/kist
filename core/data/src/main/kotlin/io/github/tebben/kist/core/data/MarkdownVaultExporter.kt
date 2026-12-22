package io.github.tebben.kist.core.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import io.github.tebben.kist.core.engine.export.MarkdownExport
import io.github.tebben.kist.core.model.MemoryRecord
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDate

/** A folder the plain export writes into: the folder the user picked (SAF) on the phone, a plain [File] in tests. */
interface ExportFolder {
    fun folder(name: String): ExportFolder
    fun openFile(name: String, mimeType: String): OutputStream

    /** Removes this folder and what was written to it; used when an export stops halfway. */
    fun deleteQuietly()
}

class FileExportFolder(val dir: File) : ExportFolder {
    init { dir.mkdirs() }
    override fun folder(name: String): ExportFolder = FileExportFolder(File(dir, name))
    override fun openFile(name: String, mimeType: String): OutputStream = File(dir, name).outputStream()
    override fun deleteQuietly() { dir.deleteRecursively() }
}

/** A Storage Access Framework folder: [documentUri] is a document inside a tree the user granted. */
class SafExportFolder(private val resolver: ContentResolver, val documentUri: Uri) : ExportFolder {
    override fun folder(name: String): ExportFolder {
        val uri = DocumentsContract.createDocument(resolver, documentUri, DocumentsContract.Document.MIME_TYPE_DIR, name)
            ?: throw IOException("could not create the folder $name")
        return SafExportFolder(resolver, uri)
    }

    override fun openFile(name: String, mimeType: String): OutputStream {
        val uri = DocumentsContract.createDocument(resolver, documentUri, mimeType, name)
            ?: throw IOException("could not create $name")
        return resolver.openOutputStream(uri, "w") ?: throw FileNotFoundException(name)
    }

    override fun deleteQuietly() {
        runCatching { DocumentsContract.deleteDocument(resolver, documentUri) }
    }

    companion object {
        /** The picked tree's top folder, from an `ACTION_OPEN_DOCUMENT_TREE` result. */
        fun fromTree(resolver: ContentResolver, treeUri: Uri): SafExportFolder =
            SafExportFolder(
                resolver,
                DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
            )
    }
}

data class MarkdownExportResult(val memoryCount: Int, val mediaCount: Int, val missingMediaCount: Int, val bytes: Long)

/**
 * Writes the whole vault as plain Markdown + media (ADR 0024) into one new folder inside [ExportFolder]. Reads only;
 * the vault is never changed. If anything fails, the half-written export folder is removed.
 */
class MarkdownVaultExporter(
    private val loadRecords: suspend () -> List<MemoryRecord>,
    private val mediaFile: (String?) -> File?,
    private val loadLinks: suspend () -> Map<Long, List<Long>> = { emptyMap() }
) {
    suspend fun export(
        target: ExportFolder,
        folderName: String,
        exportedAt: String,
        today: LocalDate,
        appName: String = "Kist",
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): MarkdownExportResult {
        val records = loadRecords()
        val all = records.flatMap { it.files }
        val files = all.associate { it.relPath to mediaFile(it.relPath)?.takeIf { f -> f.isFile } }
        val entries = MarkdownExport.entries(records, today, loadLinks()) { files[it.relPath] != null }
        val root = target.folder(folderName)
        try {
            val folders = HashMap<String, ExportFolder>()
            fun folderFor(path: List<String>): ExportFolder {
                var current = root
                for (i in path.indices) {
                    val parent = current
                    current = folders.getOrPut(path.take(i + 1).joinToString("/")) { parent.folder(path[i]) }
                }
                return current
            }
            var bytes = 0L
            var media = 0
            onProgress(0, entries.size)
            entries.forEachIndexed { i, entry ->
                currentCoroutineContext().ensureActive()
                val dir = folderFor(entry.folder)
                val note = entry.markdown.toByteArray(Charsets.UTF_8)
                dir.openFile(entry.noteName, MIME_MARKDOWN).use { it.write(note) }
                bytes += note.size
                for ((file, name) in entry.media) {
                    currentCoroutineContext().ensureActive()
                    val source = files[file.relPath] ?: continue
                    dir.openFile(name, mimeFor(name)).use { out ->
                        source.inputStream().use { input -> bytes += input.copyTo(out) }
                    }
                    media++
                }
                onProgress(i + 1, entries.size)
            }
            val index = MarkdownExport.index(entries, exportedAt, media, appName).toByteArray(Charsets.UTF_8)
            root.openFile(MarkdownExport.INDEX_NAME, MIME_MARKDOWN).use { it.write(index) }
            bytes += index.size
            val missing = all.count { files[it.relPath] == null }
            return MarkdownExportResult(entries.size, media, missing, bytes)
        } catch (e: Throwable) {
            root.deleteQuietly()
            throw e
        }
    }

    companion object {
        const val MIME_MARKDOWN = "text/markdown"

        fun mimeFor(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "heic", "heif" -> "image/heic"
            "gif" -> "image/gif"
            "avif" -> "image/avif"
            "pdf" -> "application/pdf"
            "txt" -> "text/plain"
            "md" -> MIME_MARKDOWN
            else -> "application/octet-stream"
        }
    }
}
