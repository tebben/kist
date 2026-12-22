package io.github.tebben.kist.core.data

import android.content.ContentValues
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.FileReading
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryFile
import io.github.tebben.kist.core.model.MemoryKind
import java.time.format.DateTimeFormatter

/**
 * SQL for `memory_files` and `memory_file_readings` (schema v17, ADR 0030): the photos and files of a memory, and what
 * was read from each. Callers handle threading and transactions.
 */
internal class MemoryFileStore(private val dbHelper: KistDatabaseHelper) {

    fun insert(db: SQLiteDatabase, memoryId: Long, file: MemoryFile): Long =
        db.insertOrThrow("memory_files", null, ContentValues().apply {
            put("memory_id", memoryId)
            put("position", file.position)
            put("kind", file.kind.name)
            put("media_rel_path", file.relPath)
            put("media_name", file.name)
            put("media_modified_iso", file.modifiedIso)
            put("taken_at_iso", file.takenAtIso)
            put("latitude", file.latitude)
            put("longitude", file.longitude)
            put("added_at_iso", nowIso())
        })

    /** Takes a file off its memory, with what was read from it (by cascade) and its search vectors. */
    fun delete(db: SQLiteDatabase, fileId: Long) {
        val arg = arrayOf(fileId.toString())
        db.delete(KistDatabaseHelper.VECTOR_TABLE, "file_id = ?", arg)
        db.delete("memory_files", "id = ?", arg)
    }

    fun move(db: SQLiteDatabase, fileId: Long, position: Int) {
        db.update("memory_files", ContentValues().apply { put("position", position) }, "id = ?", arrayOf(fileId.toString()))
    }

    /** Gives a file, with what was read from it and its search vectors, to another memory. */
    fun moveTo(db: SQLiteDatabase, fileId: Long, memoryId: Long, position: Int) {
        val arg = arrayOf(fileId.toString())
        db.update("memory_files", ContentValues().apply {
            put("memory_id", memoryId)
            put("position", position)
        }, "id = ?", arg)
        db.update(KistDatabaseHelper.VECTOR_TABLE, ContentValues().apply { put("memory_id", memoryId) }, "file_id = ?", arg)
    }

    /**
     * Leaves [memoryId], whose files are now [files], to be read again. Reading an unfinished memory skips files with a
     * complete reading. The words of files that left are gone at once, not only after that read.
     */
    fun markUnread(db: SQLiteDatabase, memoryId: Long, files: List<MemoryFile>, readings: Map<Long, FileReading>) {
        db.update(
            "derived_enrichments",
            ContentValues().apply {
                put("status", EnrichmentStatus.PENDING.name)
                put("ocr_text", MemoryFile.mergeTexts(files.map { readings[it.id]?.ocrText }))
                put("media_sha256", files.firstOrNull()?.let { readings[it.id]?.sha256 })
            },
            "memory_id = ?",
            arrayOf(memoryId.toString())
        )
    }

    /**
     * Files of [memoryIds] (every memory when `null`) in the user's order. Memories with several files get each
     * file's reading too.
     */
    fun byMemory(memoryIds: List<Long>?): Map<Long, List<MemoryFile>> {
        if (memoryIds != null && memoryIds.size > MAX_SQL_ARGS) {
            return memoryIds.chunked(MAX_SQL_ARGS).map(::byMemory).fold(HashMap()) { all, part -> all.apply { putAll(part) } }
        }
        if (memoryIds?.isEmpty() == true) return emptyMap()
        val where = memoryIds?.let { "WHERE memory_id IN (${it.joinToString(",")})" }.orEmpty()
        val files = LinkedHashMap<Long, MutableList<MemoryFile>>()
        dbHelper.readableDatabase.rawQuery(
            """
            SELECT memory_id, id, kind, media_rel_path, media_name, media_modified_iso, taken_at_iso, latitude, longitude
            FROM memory_files $where ORDER BY memory_id, position, id
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                val list = files.getOrPut(c.getLong(0)) { mutableListOf() }
                list += MemoryFile(
                    id = c.getLong(1),
                    position = list.size,
                    kind = if (c.getString(2) == MemoryKind.FILE.name) MemoryKind.FILE else MemoryKind.IMAGE,
                    relPath = c.getString(3),
                    name = c.getString(4),
                    modifiedIso = c.getString(5),
                    takenAtIso = c.getString(6),
                    latitude = if (c.isNull(7)) null else c.getDouble(7),
                    longitude = if (c.isNull(8)) null else c.getDouble(8)
                )
            }
        }
        val several = files.filterValues { it.size > 1 }.keys.toList()
        if (several.isEmpty()) return files
        val readings = several.chunked(MAX_SQL_ARGS).fold(HashMap<Long, FileReading>()) { all, part -> all.apply { putAll(readings(part)) } }
        return files.mapValues { (_, list) ->
            if (list.size < 2) list else list.map { it.copy(reading = readings[it.id]) }
        }
    }

    /** What was read from each file of [memoryIds], by file id. */
    fun readings(memoryIds: List<Long>): Map<Long, FileReading> {
        val out = HashMap<Long, FileReading>()
        dbHelper.readableDatabase.rawQuery(
            """
            SELECT x.file_id, x.ocr_text, x.caption, x.media_type, x.media_sha256, x.ocr_model_id, x.is_complete
            FROM memory_file_readings x JOIN memory_files f ON f.id = x.file_id
            WHERE f.memory_id IN (${memoryIds.joinToString(",")})
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                out[c.getLong(0)] = FileReading(
                    ocrText = c.getString(1),
                    caption = c.getString(2),
                    mediaType = MediaType.fromName(c.getString(3)),
                    sha256 = c.getString(4),
                    ocrModelId = c.getString(5),
                    isComplete = c.getInt(6) != 0
                )
            }
        }
        return out
    }

    /** Stores what was read from [fileId]. Ignored when the file was deleted meanwhile. */
    fun writeReading(db: SQLiteDatabase, fileId: Long, reading: FileReading) {
        try {
            db.replaceOrThrow("memory_file_readings", null, ContentValues().apply {
                put("file_id", fileId)
                put("ocr_text", reading.ocrText)
                put("caption", reading.caption)
                put("media_type", reading.mediaType?.name)
                put("media_sha256", reading.sha256)
                put("ocr_model_id", reading.ocrModelId)
                put("is_complete", if (reading.isComplete) 1 else 0)
                put("pipeline_version", KistDatabaseHelper.PIPELINE_VERSION)
                put("updated_at_iso", nowIso())
            })
        } catch (_: SQLiteConstraintException) {
            // The foreign key refuses a reading of a file that is gone.
        }
    }

    /** Gives a photo the coordinates of its original, found after it was saved; never replaces its own. */
    fun fillLocation(db: SQLiteDatabase, fileId: Long, latitude: Double, longitude: Double) {
        db.execSQL(
            "UPDATE memory_files SET latitude = ?, longitude = ? WHERE id = ? AND latitude IS NULL",
            arrayOf<Any>(latitude, longitude, fileId)
        )
    }

    /** Memories other than [memoryId] that hold one of the same files, byte for byte. */
    fun memoriesSharingAFileWith(memoryId: Long): List<Long> = dbHelper.readableDatabase.rawQuery(
        """
        SELECT DISTINCT other.memory_id FROM memory_files mine
        JOIN memory_file_readings r ON r.file_id = mine.id
        JOIN memory_file_readings o ON o.media_sha256 = r.media_sha256
        JOIN memory_files other ON other.id = o.file_id
        WHERE mine.memory_id = ?1 AND other.memory_id != ?1
        ORDER BY other.memory_id
        """.trimIndent(),
        arrayOf(memoryId.toString())
    ).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }

    private fun nowIso(): String = KistClock.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

    private companion object {
        const val MAX_SQL_ARGS = 900
    }
}
