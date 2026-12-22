package io.github.tebben.kist.core.data

import android.content.ContentValues
import android.net.Uri
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.LocationSource
import io.github.tebben.kist.core.model.MemoryFile
import io.github.tebben.kist.core.model.MemoryLocation
import io.github.tebben.kist.core.model.MemoryRecord

/** One place in the list of files the user wants a memory to have: one it already holds, or a new one. */
sealed interface FileSlot {
    data class Kept(val fileId: Long) : FileSlot
    data class Added(val uri: Uri) : FileSlot
}

/** The memory after an edit of its files (`null` when it could not be done), and how many new files were not saved. */
data class FilesEditResult(val record: MemoryRecord?, val missedFiles: Int)

/**
 * Adds, removes and reorders the photos and files of a memory (ADR 0030). What Kist read from the files that stay is
 * kept, so only new ones are read. Callers handle threading and the write lock.
 */
internal class MemoryFileEditor(
    private val dbHelper: KistDatabaseHelper,
    private val store: MemoryFileStore,
    private val places: PlaceStore,
    private val importer: AttachmentImporter
) {
    /** [slots] with the new files copied into the vault. */
    class Prepared(val slots: List<Pair<FileSlot, MemoryFile?>>, val missed: Int) {
        val added: List<MemoryFile> = slots.mapNotNull { it.second }
    }

    /** Copies the new files; one past the limit, unsupported or unreadable is left out and counted. */
    fun prepare(slots: List<FileSlot>): Prepared {
        var room = MemoryFile.MAX_PER_MEMORY - slots.count { it is FileSlot.Kept }
        val copied = slots.map { slot ->
            slot to (slot as? FileSlot.Added)?.takeIf { room > 0 }?.let { importer.import(listOf(it.uri)).firstOrNull() }?.also { room-- }
        }
        val usable = copied.filter { (slot, file) -> slot is FileSlot.Kept || file != null }
        return Prepared(usable, slots.size - usable.size)
    }

    fun discard(prepared: Prepared) = importer.discard(prepared.added)

    /**
     * Stores [prepared] as the files of [record], and leaves the memory to be read again. Returns `false`, with
     * nothing changed, when that would leave a memory without files and without words. The vault copies of removed
     * files are deleted once the change is stored.
     */
    fun apply(record: MemoryRecord, prepared: Prepared): Boolean {
        val memoryId = record.raw.id
        val byId = record.files.associateBy { it.id }
        val files = prepared.slots.mapNotNull { (slot, file) -> if (slot is FileSlot.Kept) byId[slot.fileId] else file }.distinctBy { it.relPath }
        if (files.isEmpty() && CapturePlaceholders.isPlaceholder(record.raw.text)) return false
        val kept = files.map { it.id }.toSet()
        val removed = record.files.filter { it.id !in kept }

        val db = dbHelper.writableDatabase
        val readings = store.readings(listOf(memoryId))
        db.beginTransaction()
        try {
            removed.forEach { store.delete(db, it.id) }
            files.forEachIndexed { index, file ->
                if (file.id == 0L) store.insert(db, memoryId, file.copy(position = index)) else store.move(db, file.id, index)
            }
            if (record.location == null) {
                files.firstOrNull { it.id == 0L && it.latitude != null && it.longitude != null }?.let {
                    places.insertLocation(db, memoryId, MemoryLocation(it.latitude!!, it.longitude!!, source = LocationSource.EXIF))
                }
            }
            db.update(
                "derived_enrichments",
                ContentValues().apply {
                    // Reading an unfinished memory skips the files that were read before.
                    put("status", EnrichmentStatus.PENDING.name)
                    // The words of a removed file are gone at once, not only after the next read.
                    put("ocr_text", MemoryFile.mergeTexts(files.map { readings[it.id]?.ocrText }))
                    put("media_sha256", files.firstOrNull()?.let { readings[it.id]?.sha256 })
                },
                "memory_id = ?",
                arrayOf(memoryId.toString())
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        importer.discard(removed)
        return true
    }
}
