package io.github.tebben.kist.core.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import io.github.tebben.kist.core.engine.SpaceTagging
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.GeoMath
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.LocationSource
import io.github.tebben.kist.core.model.MemoryFile
import io.github.tebben.kist.core.model.MemoryLocation
import io.github.tebben.kist.core.model.MemoryRecord
import java.time.format.DateTimeFormatter
import org.json.JSONArray

/**
 * Splits a memory with several files into one memory each, and puts such memories together again (ADR 0030). Files
 * move with what was read from them and their search vectors, so nothing is read twice. Callers handle threading and
 * the write lock, and have the memories indexed afterwards: they are left `PENDING`.
 */
internal class MemoryRegrouper(private val dbHelper: KistDatabaseHelper, private val store: MemoryFileStore, private val places: PlaceStore) {

    /**
     * Gives every file of [record] but the first its own memory, in the same Space. A photo keeps its own time and
     * place; without them it gets the day of the memory it was in and no place. [repeatText] gives all of them the
     * words of the memory; otherwise those stay with the first. Returns the ids in the order of the files, the
     * original first.
     */
    fun split(record: MemoryRecord, repeatText: Boolean): List<Long> {
        val db = dbHelper.writableDatabase
        val readings = store.readings(listOf(record.raw.id))
        db.beginTransaction()
        try {
            val others = record.files.drop(1).map { file ->
                val id = insertMemory(db, record, file, repeatText)
                store.moveTo(db, file.id, id, position = 0)
                store.markUnread(db, id, listOf(file), readings)
                id
            }
            store.markUnread(db, record.raw.id, record.files.take(1), readings)
            db.setTransactionSuccessful()
            return listOf(record.raw.id) + others
        } finally {
            db.endTransaction()
        }
    }

    private fun insertMemory(db: SQLiteDatabase, from: MemoryRecord, file: MemoryFile, repeatText: Boolean): Long {
        val words = from.raw.text.takeIf { repeatText && !CapturePlaceholders.isPlaceholder(it) } ?: CapturePlaceholders.forKind(file.kind)
        val taken = file.takenAtIso
        val date = taken?.take(10) ?: from.raw.capturedDate
        val time = taken?.substring(11, 16) ?: from.raw.capturedTime
        val lat = file.latitude
        val lon = file.longitude
        val coordinates = if (lat != null && lon != null) GeoMath.formatCoordinates(lat, lon) else null
        val id = db.insertOrThrow("raw_memories", null, ContentValues().apply {
            put("kind", file.kind.name)
            put("raw_text", words)
            put("media_rel_path", file.relPath)
            put("media_name", file.name)
            put("media_modified_iso", file.modifiedIso)
            put("captured_at_iso", "${date}T$time:00")
            put("captured_date", date)
            put("captured_time", time)
            put("exif_location", coordinates)
        })
        if (lat != null && lon != null) places.insertLocation(db, id, MemoryLocation(lat, lon, source = LocationSource.EXIF))
        val tags = SpaceTagging.structuralTags(null, from.space)
        db.insertOrThrow("derived_enrichments", null, ContentValues().apply {
            put("memory_id", id)
            put("space_id", from.derived.spaceId)
            put("space_user_locked", if (from.derived.isSpaceUserLocked) 1 else 0)
            put("tags_json", JSONArray(tags).toString())
            put("pipeline_version", KistDatabaseHelper.PIPELINE_VERSION)
            put("model_id", from.derived.modelId)
            put("status", EnrichmentStatus.PENDING.name)
            put("updated_at_iso", KistClock.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
        })
        FtsIndex.upsertRow(
            db = db,
            memoryId = id,
            rawText = FtsIndex.rawText(words, file.name),
            ocrText = "",
            summary = "",
            structuredFacts = "",
            tags = tags.joinToString(" "),
            exifLocation = coordinates.orEmpty()
        )
        return id
    }

    /**
     * Moves the files of [others] behind those of [first] and removes the emptied memories. Returns `false`, with
     * nothing changed, when that would lose words only one of them has or give a memory too many files.
     */
    fun join(first: MemoryRecord, others: List<MemoryRecord>): Boolean {
        val losesWords = others.any { !CapturePlaceholders.isPlaceholder(it.raw.text) && it.raw.text != first.raw.text }
        val files = first.files + others.flatMap { it.files }
        if (losesWords || files.size > MemoryFile.MAX_PER_MEMORY) return false
        val db = dbHelper.writableDatabase
        val readings = store.readings((others + first).map { it.raw.id })
        db.beginTransaction()
        try {
            files.forEachIndexed { index, file -> store.moveTo(db, file.id, first.raw.id, index) }
            if (first.location == null) others.firstNotNullOfOrNull { it.location }?.let { places.insertLocation(db, first.raw.id, it) }
            others.forEach {
                FtsIndex.deleteRow(db, it.raw.id)
                db.delete("raw_memories", "id = ?", arrayOf(it.raw.id.toString()))
            }
            store.markUnread(db, first.raw.id, files, readings)
            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
    }
}
