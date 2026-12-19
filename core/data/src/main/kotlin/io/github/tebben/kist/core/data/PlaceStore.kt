package io.github.tebben.kist.core.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import io.github.tebben.kist.core.engine.LocatedMemory
import io.github.tebben.kist.core.model.GeoMath
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.core.model.MemoryLocation
import io.github.tebben.kist.core.model.PlaceStats
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** SQL for `memory_locations`, `known_places` and `memory_places` (ADR 0013). Callers handle threading. */
internal class PlaceStore(private val dbHelper: KistDatabaseHelper) {

    /** Stores capture coordinates once; an existing row (EXIF from the file) always wins. */
    fun insertLocation(db: SQLiteDatabase, memoryId: Long, location: MemoryLocation): Boolean {
        if (!GeoMath.isValid(location.latitude, location.longitude)) return false
        return db.insertWithOnConflict("memory_locations", null, ContentValues().apply {
            put("memory_id", memoryId)
            put("latitude", location.latitude)
            put("longitude", location.longitude)
            put("accuracy_m", location.accuracyMeters)
            put("source", location.source.name)
            put("recorded_at_iso", nowIso())
        }, SQLiteDatabase.CONFLICT_IGNORE) != -1L
    }

    fun upsertPlace(
        memoryId: Long,
        knownPlaceId: Long?,
        offlineLabel: String?,
        geocoderLabel: String?,
        geocodedAtIso: String?
    ) {
        dbHelper.writableDatabase.replaceOrThrow("memory_places", null, ContentValues().apply {
            put("memory_id", memoryId)
            put("known_place_id", knownPlaceId)
            put("offline_label", offlineLabel)
            put("geocoder_label", geocoderLabel)
            put("geocoded_at_iso", geocodedAtIso)
            put("pipeline_version", KistDatabaseHelper.PLACE_PIPELINE_VERSION)
            put("resolved_at_iso", nowIso())
        })
    }

    /** Located memories whose place row is missing or was built by older rules. */
    fun unresolvedIds(): List<Long> = ids(
        """
        SELECT l.memory_id FROM memory_locations l
        LEFT JOIN memory_places p ON p.memory_id = l.memory_id
        WHERE p.memory_id IS NULL OR p.pipeline_version < ?
        ORDER BY l.memory_id DESC
        """.trimIndent(),
        arrayOf(KistDatabaseHelper.PLACE_PIPELINE_VERSION.toString())
    )

    fun locatedIds(): List<Long> = ids("SELECT memory_id FROM memory_locations ORDER BY memory_id DESC", null)

    /**
     * Memories the Android Geocoder may name: located, outside every known place, never asked before.
     * Newest first, so a cancelled backfill has already named the memories most likely to be looked up.
     */
    fun geocodeCandidateIds(): List<Long> = ids(
        """
        SELECT l.memory_id FROM memory_locations l
        JOIN memory_places p ON p.memory_id = l.memory_id
        WHERE p.known_place_id IS NULL AND p.geocoded_at_iso IS NULL
        ORDER BY l.memory_id DESC
        """.trimIndent(),
        null
    )

    fun stats(): PlaceStats {
        val db = dbHelper.readableDatabase
        fun count(sql: String) = db.rawQuery(sql, null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        return PlaceStats(
            locatedCount = count("SELECT COUNT(*) FROM memory_locations"),
            inKnownPlaceCount = count("SELECT COUNT(*) FROM memory_places WHERE known_place_id IS NOT NULL"),
            geocodableCount = count(
                """
                SELECT COUNT(*) FROM memory_locations l LEFT JOIN memory_places p ON p.memory_id = l.memory_id
                WHERE p.memory_id IS NULL OR (p.known_place_id IS NULL AND p.geocoded_at_iso IS NULL)
                """.trimIndent()
            )
        )
    }

    fun locationPoints(): List<Pair<Double, Double>> {
        val points = mutableListOf<Pair<Double, Double>>()
        dbHelper.readableDatabase.rawQuery("SELECT latitude, longitude FROM memory_locations", null).use { c ->
            while (c.moveToNext()) points += c.getDouble(0) to c.getDouble(1)
        }
        return points
    }

    /**
     * Located memories outside every known place, with their place labels, for nearby search. Memories inside
     * Home, Work and other known places are left out, like their labels are left out of the search text.
     */
    fun locatedForSearch(spaceId: Long?): List<LocatedMemory> {
        val located = mutableListOf<LocatedMemory>()
        val sql = buildString {
            append("SELECT l.memory_id, l.latitude, l.longitude, p.offline_label, p.geocoder_label ")
            append("FROM memory_locations l LEFT JOIN memory_places p ON p.memory_id = l.memory_id ")
            if (spaceId != null) append("JOIN derived_enrichments d ON d.memory_id = l.memory_id ")
            append("WHERE p.known_place_id IS NULL")
            if (spaceId != null) append(" AND d.space_id = ?")
        }
        dbHelper.readableDatabase.rawQuery(sql, spaceId?.let { arrayOf(it.toString()) }).use { c ->
            while (c.moveToNext()) {
                val latitude = c.getDouble(1)
                val longitude = c.getDouble(2)
                if (!GeoMath.isValid(latitude, longitude)) continue
                located += LocatedMemory(
                    memoryId = c.getLong(0),
                    latitude = latitude,
                    longitude = longitude,
                    placeLabels = listOfNotNull(c.getString(3), c.getString(4)).filter { it.isNotBlank() }
                )
            }
        }
        return located
    }

    fun knownPlaces(): List<KnownPlace> {
        val places = mutableListOf<KnownPlace>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, name, latitude, longitude, radius_m FROM known_places ORDER BY id ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                places += KnownPlace(c.getLong(0), c.getString(1), c.getDouble(2), c.getDouble(3), c.getInt(4))
            }
        }
        return places
    }

    fun insertKnownPlace(name: String, latitude: Double, longitude: Double, radiusMeters: Int): Long =
        dbHelper.writableDatabase.insertOrThrow("known_places", null, ContentValues().apply {
            put("name", name)
            put("latitude", latitude)
            put("longitude", longitude)
            put("radius_m", radiusMeters)
            put("created_at_iso", nowIso())
        })

    fun updateKnownPlace(
        id: Long,
        name: String,
        radiusMeters: Int,
        latitude: Double? = null,
        longitude: Double? = null
    ): Boolean =
        dbHelper.writableDatabase.update(
            "known_places",
            ContentValues().apply {
                put("name", name)
                put("radius_m", radiusMeters)
                if (latitude != null && longitude != null) {
                    put("latitude", latitude)
                    put("longitude", longitude)
                }
            },
            "id = ?",
            arrayOf(id.toString())
        ) > 0

    /**
     * Deletes a known place and the derived place rows inside it, so the next resolve names those memories
     * afresh and puts them back into search.
     */
    fun deleteKnownPlace(id: Long): Boolean {
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            db.delete("memory_places", "known_place_id = ?", arrayOf(id.toString()))
            val deleted = db.delete("known_places", "id = ?", arrayOf(id.toString())) > 0
            db.setTransactionSuccessful()
            return deleted
        } finally {
            db.endTransaction()
        }
    }

    private fun ids(sql: String, args: Array<String>?): List<Long> {
        val ids = mutableListOf<Long>()
        dbHelper.readableDatabase.rawQuery(sql, args).use { c -> while (c.moveToNext()) ids += c.getLong(0) }
        return ids
    }

    companion object {
        fun nowIso(): String = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
    }
}
