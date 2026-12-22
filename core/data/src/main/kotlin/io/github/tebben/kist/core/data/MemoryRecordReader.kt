package io.github.tebben.kist.core.data

import android.database.Cursor
import io.github.tebben.kist.core.engine.AiSummaryText
import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.EnrichmentFailure
import io.github.tebben.kist.core.model.EnrichmentStage
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.LocationSource
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryFile
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryLocation
import io.github.tebben.kist.core.model.MemoryPlace
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.core.model.UserEvent
import io.github.tebben.kist.core.model.VaultFilter
import org.json.JSONArray

/**
 * Read-side SQL for [MemoryRecord]s: the wide record select with every overlay (user text, type, day, event),
 * place and failure joined in, and the Stream / Vault order. Callers handle threading.
 */
internal class MemoryRecordReader(
    private val dbHelper: KistDatabaseHelper,
    private val files: MemoryFileStore = MemoryFileStore(dbHelper)
) {

    fun byIds(ids: List<Long>): List<MemoryRecord> {
        // Android 10 and 11 allow at most 999 arguments in one query.
        if (ids.size > MAX_SQL_ARGS) return ids.chunked(MAX_SQL_ARGS).flatMap(::byIds)
        if (ids.isEmpty()) return emptyList()
        val placeholders = ids.joinToString(",") { "?" }
        val sql = "$BASE_RECORD_SELECT WHERE r.id IN ($placeholders)"
        val args = ids.map { it.toString() }.toTypedArray()
        return query(sql, args)
    }

    /** Runs [sql] (a [BASE_RECORD_SELECT]) and gives every record its files. */
    private fun query(sql: String, args: Array<String>?): List<MemoryRecord> {
        val records = mutableListOf<MemoryRecord>()
        dbHelper.readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) records += readRecord(c)
        }
        // A list of the whole vault reads the file table once instead of naming every id.
        val byMemory = files.byMemory(records.map { it.raw.id }.takeIf { it.size <= MAX_SQL_ARGS })
        return records.map { record -> withFiles(record, byMemory[record.raw.id].orEmpty()) }
    }

    /**
     * `memory_files` says which files there are, and so what the memory is; the kind and media columns of
     * `raw_memories` only say what came first at capture.
     */
    private fun withFiles(record: MemoryRecord, files: List<MemoryFile>): MemoryRecord {
        val first = files.firstOrNull()
        val raw = record.raw.copy(
            kind = MemoryFile.kindOf(record.raw.kind, files, hadFile = record.raw.mediaRelPath != null),
            mediaRelPath = first?.relPath,
            mediaName = first?.name,
            mediaModifiedIso = first?.modifiedIso
        )
        return record.copy(raw = raw, files = files)
    }

    fun spaces(): List<Space> {
        val spaces = mutableListOf<Space>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, code, name, description, color_hex FROM spaces ORDER BY id ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                spaces += Space(
                    id = c.getLong(0),
                    code = c.getString(1),
                    name = c.getString(2),
                    description = c.getString(3),
                    colorHex = c.getLong(4)
                )
            }
        }
        return spaces
    }

    /** Where memory [id] sits in the Stream order (0 = newest), or `null` when it is not listed. */
    fun streamPositionOf(id: Long): Int? {
        val db = dbHelper.readableDatabase
        val (date, time) = db.rawQuery(
            "SELECT $EFFECTIVE_DATE, $EFFECTIVE_TIME FROM raw_memories r " +
                "JOIN derived_enrichments d ON d.memory_id = r.id JOIN spaces s ON s.id = d.space_id " +
                "LEFT JOIN memory_user_dates ud ON ud.memory_id = r.id WHERE r.id = ?",
            arrayOf(id.toString())
        ).use { c -> if (c.moveToFirst()) c.getString(0) to c.getString(1) else return null }
        return db.rawQuery(
            "SELECT COUNT(*) FROM raw_memories r " +
                "JOIN derived_enrichments d ON d.memory_id = r.id JOIN spaces s ON s.id = d.space_id " +
                "LEFT JOIN memory_user_dates ud ON ud.memory_id = r.id " +
                "WHERE $EFFECTIVE_DATE > ?1 OR ($EFFECTIVE_DATE = ?1 AND $EFFECTIVE_TIME > ?2) " +
                "OR ($EFFECTIVE_DATE = ?1 AND $EFFECTIVE_TIME = ?2 AND r.id > ?3)",
            arrayOf(date, time, id.toString())
        ).use { c -> c.moveToFirst(); c.getInt(0) }
    }

    /**
     * [receiptsOnly] narrows in SQL to rows that can be receipts (detected, picked by the user, or an old RECEIPT
     * kind); callers still apply [MediaType.effective], which also honours "keep as plain note".
     */
    fun ordered(
        spaceId: Long?,
        limit: Int? = null,
        receiptsOnly: Boolean = false,
        filter: VaultFilter? = null,
        knownPlaceId: Long? = null,
        locatedOnly: Boolean = false
    ): List<MemoryRecord> {
        val args = mutableListOf<String>()
        val where = mutableListOf<String>()
        if (spaceId != null) {
            where += "d.space_id = ?"
            args += spaceId.toString()
        }
        if (receiptsOnly) where += typeCandidates(MediaType.RECEIPT)
        filter?.let { where += filterCandidates(it) }
        if (knownPlaceId != null) {
            where += "p.known_place_id = ?"
            args += knownPlaceId.toString()
        }
        if (locatedOnly) where += "loc.latitude IS NOT NULL"
        val whereSql = if (where.isNotEmpty()) " WHERE ${where.joinToString(" AND ")} " else ""
        val sql = buildString {
            append(BASE_RECORD_SELECT)
            if (limit == null) {
                append(whereSql)
            } else {
                // A day the user picked sorts by an expression the index cannot serve; picking the window's ids first
                // keeps SQLite from reading every row's OCR text into the sorter just to keep the newest [limit].
                append(" WHERE r.id IN (SELECT r.id FROM raw_memories r $ORDER_JOINS $whereSql $STREAM_ORDER LIMIT $limit)")
            }
            append(" $STREAM_ORDER")
        }
        return query(sql, args.toTypedArray().ifEmpty { null })
    }

    /**
     * Memories whose effective date (`COALESCE(ud.captured_date, r.captured_date)`, ADR 0022) falls in
     * [startDateIso]..[endDateIso] inclusive, newest first, bounded by [limit].
     */
    fun byCapturedDateRange(
        startDateIso: String,
        endDateIso: String,
        spaceId: Long?,
        limit: Int
    ): List<MemoryRecord> {
        val safeLimit = limit.coerceAtLeast(1)
        val args = mutableListOf(startDateIso, endDateIso)
        val where = mutableListOf("$EFFECTIVE_DATE BETWEEN ? AND ?")
        if (spaceId != null) {
            where += "d.space_id = ?"
            args += spaceId.toString()
        }
        val whereSql = " WHERE ${where.joinToString(" AND ")} "
        val sql = "$BASE_RECORD_SELECT WHERE r.id IN (" +
            "SELECT r.id FROM raw_memories r $ORDER_JOINS $whereSql $STREAM_ORDER LIMIT $safeLimit" +
            ") $STREAM_ORDER"
        return query(sql, args.toTypedArray())
    }

    /**
     * Memories that may resolve to dated events via `EventResolver`: user-set events, rows with extracted
     * `event_dates`, tickets, and plain `FACT` notes (so relative-date notes like "tandarts morgen 10:00"
     * are never missed). Rows the user explicitly marked "not an event" (`NONE`) are skipped in SQL.
     */
    fun eventCandidates(spaceId: Long?): List<MemoryRecord> {
        val args = mutableListOf<String>()
        val where = mutableListOf(
            "(ue.status IS NULL OR ue.status != '$USER_EVENT_NONE')",
            "(ue.status = '$USER_EVENT_SET' " +
                "OR (d.event_dates IS NOT NULL AND d.event_dates != '' AND d.event_dates != '[]') " +
                "OR ut.media_type = '${MediaType.TICKET.name}' " +
                "OR d.media_type = '${MediaType.TICKET.name}' " +
                "OR r.kind = '${MemoryKind.FACT.name}' OR NOT $HAS_FILES)"
        )
        if (spaceId != null) {
            where += "d.space_id = ?"
            args += spaceId.toString()
        }
        val sql = "$BASE_RECORD_SELECT WHERE ${where.joinToString(" AND ")} $STREAM_ORDER"
        return query(sql, args.toTypedArray().ifEmpty { null })
    }

    /**
     * SQL that keeps every row [filter] could match (a superset), so a filtered Vault reads only candidates instead
     * of the whole archive; [VaultFilter.matches] still decides, which keeps "keep as plain note" and the kind
     * fallbacks of [MediaType.effective] in one place.
     */
    private fun filterCandidates(filter: VaultFilter): String = when (filter) {
        // Only notes can end up without a type (see MediaType.resolve).
        VaultFilter.NOTES -> "NOT $HAS_FILES"
        VaultFilter.PHOTOS -> typeCandidates(MediaType.PHOTO)
        VaultFilter.SCREENSHOTS -> typeCandidates(MediaType.SCREENSHOT)
        VaultFilter.RECEIPTS -> typeCandidates(MediaType.RECEIPT)
        VaultFilter.TICKETS -> typeCandidates(MediaType.TICKET)
        VaultFilter.RECIPES -> typeCandidates(MediaType.RECIPE)
        VaultFilter.DOCUMENTS -> typeCandidates(MediaType.DOCUMENT)
    }

    /** Rows whose effective type can be [type]: the user's pick, the detected type, or a kind that defaults to it. */
    private fun typeCandidates(type: MediaType): String {
        val defaultKinds = MemoryKind.entries.filter { MediaType.resolve(it, null) == type }
        val kinds = defaultKinds.joinToString(",") { "'${it.name}'" }
        // A note that got a photo later is still captured as a note, so its files are asked too.
        val byKind = if (defaultKinds.isEmpty()) "" else
            " OR r.kind IN ($kinds) OR EXISTS (SELECT 1 FROM memory_files mf WHERE mf.memory_id = r.id AND mf.kind IN ($kinds))"
        return "(ut.media_type = '${type.name}' OR d.media_type = '${type.name}'$byKind)"
    }

    /** `NONE` = "not an event"; `EVENT` with a token = the user's date; anything unreadable = no overlay. */
    private fun readUserEvent(status: String?, token: String?): UserEvent? = when (status) {
        USER_EVENT_NONE -> UserEvent(null)
        USER_EVENT_SET -> token?.let { EventDate.parse(it) }?.let { UserEvent(it) }
        else -> null
    }

    private fun readRecord(c: Cursor): MemoryRecord {
        val id = c.getLong(0)
        val kind = runCatching { MemoryKind.valueOf(c.getString(1)) }.getOrDefault(MemoryKind.FACT)
        // ADR 0022: a day the user picked replaces the saved day everywhere; the saved one stays in originalDate.
        val redated = !c.isNull(38)
        val raw = RawMemory(
            id = id,
            code = EuropeanFormat.formatMemoryCode(id),
            kind = kind,
            rawText = c.getString(2),
            mediaRelPath = c.getString(3),
            capturedAtIso = c.getString(4),
            capturedDate = if (redated) c.getString(38) else c.getString(5),
            capturedTime = if (redated) c.getString(39) else c.getString(6),
            originalDate = if (redated) c.getString(5) else null,
            originalTime = if (redated) c.getString(6) else null,
            mediaModifiedIso = c.getString(40),
            userEvent = readUserEvent(c.getString(44), c.getString(45)),
            exifLocation = c.getString(7),
            editedText = c.getString(22),
            editedAtIso = c.getString(23),
            mediaName = c.getString(25),
            userMediaType = MediaType.fromName(c.getString(28)),
            userKeepsNote = c.getString(28) == MediaType.USER_TYPE_NOTE
        )
        val location = if (c.isNull(29) || c.isNull(30)) {
            null
        } else {
            MemoryLocation(
                latitude = c.getDouble(29),
                longitude = c.getDouble(30),
                accuracyMeters = if (c.isNull(31)) null else c.getDouble(31),
                source = LocationSource.fromName(c.getString(32)) ?: LocationSource.EXIF
            )
        }
        val place = if (c.isNull(33)) {
            null
        } else {
            MemoryPlace(
                offlineLabel = c.getString(34),
                geocoderLabel = c.getString(35),
                knownPlaceId = if (c.isNull(36)) null else c.getLong(36),
                knownPlaceName = c.getString(37)
            )
        }
        val tags = parseTagsJson(c.getString(13))
        val status = runCatching { EnrichmentStatus.valueOf(c.getString(16)) }.getOrDefault(EnrichmentStatus.PENDING)
        val derived = DerivedEnrichment(
            memoryId = id,
            spaceId = c.getLong(8),
            isSpaceUserLocked = c.getInt(9) != 0,
            ocrText = c.getString(10),
            // Rows written before the caption-paraphrase check can hold a reworded copy of the caption.
            summary = c.getString(11)?.let { if (status == EnrichmentStatus.LLM_INDEXED) AiSummaryText.collapse(it) else it },
            structuredFacts = c.getString(12),
            tags = tags,
            pipelineVersion = c.getInt(14),
            modelId = c.getString(15),
            status = status,
            mediaType = MediaType.fromName(c.getString(24)),
            mediaSha256 = c.getString(26),
            eventDates = parseTagsJson(c.getString(27)).mapNotNull { EventDate.parse(it) },
            failure = EnrichmentStage.fromName(c.getString(41))?.let { stage ->
                EnrichmentFailure(stage = stage, reason = c.getString(42).orEmpty(), failedAtIso = c.getString(43).orEmpty())
            }
        )
        val space = Space(
            id = c.getLong(17),
            code = c.getString(18),
            name = c.getString(19),
            description = c.getString(20),
            colorHex = c.getLong(21)
        )
        return MemoryRecord(raw = raw, derived = derived, space = space, location = location, place = place)
    }

    private fun parseTagsJson(json: String?): List<String> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            List(arr.length()) { idx -> arr.getString(idx) }
        }.getOrDefault(emptyList())
    }

    companion object {
        /** `memory_user_events.status` values (ADR 0023). */
        const val USER_EVENT_NONE = "NONE"
        const val USER_EVENT_SET = "EVENT"
        private const val MAX_SQL_ARGS = 900

        private const val HAS_FILES = "EXISTS (SELECT 1 FROM memory_files mf WHERE mf.memory_id = r.id)"

        /** The day a memory shows: the user's pick (ADR 0022), otherwise the day it was saved. */
        private const val EFFECTIVE_DATE = "COALESCE(ud.captured_date, r.captured_date)"
        private const val EFFECTIVE_TIME = "COALESCE(ud.captured_time, r.captured_time)"

        /** Stream / Vault order; [streamPositionOf] counts with the same order. */
        private const val STREAM_ORDER = "ORDER BY $EFFECTIVE_DATE DESC, $EFFECTIVE_TIME DESC, r.id DESC"

        /** Every table an [ordered] filter or the order may name, without the wide columns. */
        private val ORDER_JOINS = """
            JOIN derived_enrichments d ON d.memory_id = r.id
            JOIN spaces s ON s.id = d.space_id
            LEFT JOIN memory_locations loc ON loc.memory_id = r.id
            LEFT JOIN memory_places p ON p.memory_id = r.id
            LEFT JOIN memory_user_types ut ON ut.memory_id = r.id
            LEFT JOIN memory_user_dates ud ON ud.memory_id = r.id
        """.trimIndent().replace('\n', ' ')

        private val BASE_RECORD_SELECT = """
            SELECT
                r.id, r.kind, r.raw_text, r.media_rel_path,
                r.captured_at_iso, r.captured_date, r.captured_time, r.exif_location,
                d.space_id, d.space_user_locked, d.ocr_text, d.summary, d.structured_facts,
                d.tags_json, d.pipeline_version, d.model_id, d.status,
                s.id, s.code, s.name, s.description, s.color_hex,
                e.edited_text, e.edited_at_iso,
                d.media_type, r.media_name,
                d.media_sha256, d.event_dates, ut.media_type,
                loc.latitude, loc.longitude, loc.accuracy_m, loc.source,
                p.memory_id, p.offline_label, p.geocoder_label, p.known_place_id, kp.name,
                ud.captured_date, ud.captured_time, r.media_modified_iso,
                f.stage, f.reason, f.failed_at_iso,
                ue.status, ue.event_token
            FROM raw_memories r
            JOIN derived_enrichments d ON d.memory_id = r.id
            JOIN spaces s ON s.id = d.space_id
            LEFT JOIN memory_user_edits e ON e.memory_id = r.id
            LEFT JOIN memory_user_types ut ON ut.memory_id = r.id
            LEFT JOIN memory_locations loc ON loc.memory_id = r.id
            LEFT JOIN memory_places p ON p.memory_id = r.id
            LEFT JOIN known_places kp ON kp.id = p.known_place_id
            LEFT JOIN memory_user_dates ud ON ud.memory_id = r.id
            LEFT JOIN enrichment_failures f ON f.memory_id = r.id
            LEFT JOIN memory_user_events ue ON ue.memory_id = r.id
        """.trimIndent()
    }
}
