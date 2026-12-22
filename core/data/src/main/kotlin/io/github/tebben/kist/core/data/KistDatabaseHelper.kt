package io.github.tebben.kist.core.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.DefaultSpaces
import io.github.tebben.kist.core.model.GeoMath
import io.github.tebben.kist.core.model.LocationSource
import io.github.tebben.kist.core.model.VectorKind
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Local SQLite schema separating immutable raw user memories from rebuildable
 * derived enrichments, vector BLOBs, and built-in Android FTS4 full-text indexes.
 */
class KistDatabaseHelper(
    context: Context,
    /** The vault is [DATABASE_NAME]; the debug-only Ask eval (`just eval`) builds its own `kist_eval.db` beside it. */
    name: String = DATABASE_NAME
) : SQLiteOpenHelper(context, name, null, DATABASE_VERSION) {

    private val swapLock = ReentrantLock()
    private val swapDone = swapLock.newCondition()

    init {
        // Real WAL with a connection pool. Without this call Android falls back to "compatibility WAL", which
        // keeps a single connection: every Stream/Vault read then queued behind enrichment and vector writes,
        // so the UI lagged while photos were processed. Backups already copy and fold the -wal file.
        setWriteAheadLoggingEnabled(true)
    }

    /** Thread replacing the database files right now (restore), or `null`. */
    @Volatile
    private var swapOwner: Thread? = null

    /**
     * Waits while a restore swaps the database files. Without this, a worker or screen asking for the database in
     * the moment `kist.db` is moved aside made SQLite create an empty vault at the live path (or open a half-placed
     * file, which the corruption handler deletes and replaces with an empty one).
     */
    override fun getWritableDatabase(): SQLiteDatabase {
        awaitSwap()
        return super.getWritableDatabase()
    }

    override fun getReadableDatabase(): SQLiteDatabase {
        awaitSwap()
        return super.getReadableDatabase()
    }

    /**
     * Runs [block] with the database closed and every other thread's [getWritableDatabase] / [getReadableDatabase]
     * held until it returns; the calling thread can still open it (to run the upgrade on a restored file). [block]
     * must not suspend or hop threads. Connections already handed out before were closed by [close] and throw.
     */
    fun <T> withDatabaseSwap(block: () -> T): T {
        swapLock.withLock {
            check(swapOwner == null) { "a database swap is already running" }
            swapOwner = Thread.currentThread()
        }
        try {
            close()
            return block()
        } finally {
            close()
            swapLock.withLock {
                swapOwner = null
                swapDone.signalAll()
            }
        }
    }

    private fun awaitSwap() {
        val owner = swapOwner ?: return
        if (owner === Thread.currentThread()) return
        swapLock.withLock {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(SWAP_WAIT_SECONDS)
            while (swapOwner != null && swapOwner !== Thread.currentThread()) {
                val left = deadline - System.nanoTime()
                check(left > 0) { "database is being replaced by a restore" }
                swapDone.awaitNanos(left)
            }
        }
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE spaces (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                code TEXT NOT NULL UNIQUE,
                name TEXT NOT NULL,
                description TEXT NOT NULL DEFAULT '',
                color_hex INTEGER NOT NULL,
                created_at_iso TEXT NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE raw_memories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                kind TEXT NOT NULL,
                raw_text TEXT NOT NULL,
                media_rel_path TEXT,
                captured_at_iso TEXT NOT NULL,
                captured_date TEXT NOT NULL,
                captured_time TEXT NOT NULL,
                exif_location TEXT,
                media_name TEXT,
                media_modified_iso TEXT
            )
            """.trimIndent()
        )

        createUserEditsTable(db)
        createUserTypesTable(db)
        createUserDatesTable(db)
        createUserEventsTable(db)
        createLinksTable(db)
        createEnrichmentFailuresTable(db)
        createLocationTables(db)

        db.execSQL(
            """
            CREATE TABLE derived_enrichments (
                memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
                space_id INTEGER NOT NULL REFERENCES spaces(id),
                space_user_locked INTEGER NOT NULL DEFAULT 0,
                ocr_text TEXT,
                summary TEXT,
                structured_facts TEXT,
                tags_json TEXT NOT NULL,
                pipeline_version INTEGER NOT NULL,
                model_id TEXT NOT NULL,
                status TEXT NOT NULL,
                updated_at_iso TEXT NOT NULL,
                media_type TEXT,
                media_sha256 TEXT,
                event_dates TEXT
            )
            """.trimIndent()
        )

        createMemoryFileTables(db)
        createVectorTable(db, VECTOR_TABLE)
        createVectorIndex(db)

        // Android AOSP SQLite includes FTS4 natively across API 29-36 without external SQLite AARs.
        createFtsTable(db, FTS_TABLE)
        createIndexes(db)

        db.execSQL(
            """
            CREATE TABLE chat_space_scopes (
                chat_id TEXT NOT NULL,
                space_id INTEGER NOT NULL REFERENCES spaces(id) ON DELETE CASCADE,
                PRIMARY KEY (chat_id, space_id)
            )
            """.trimIndent()
        )

        seedDefaultSpaces(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.beginTransaction()
        try {
            if (oldVersion < 2) {
                db.execSQL("ALTER TABLE spaces ADD COLUMN description TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "ALTER TABLE derived_enrichments ADD COLUMN space_user_locked INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO spaces (code, name, description, color_hex, created_at_iso)
                    VALUES ('INBOX', 'Inbox', 'Uncategorized captures', ${DefaultSpaces.Inbox.colorHex}, '2026-12-16T00:00:00')
                    """.trimIndent()
                )
            }
            if (oldVersion < 3) {
                createUserEditsTable(db)
            }
            if (oldVersion < 4) {
                // Detected media type (PHOTO / SCREENSHOT / RECEIPT / DOCUMENT); filled by the next enrichment.
                db.execSQL("ALTER TABLE derived_enrichments ADD COLUMN media_type TEXT")
                // Original attachment file name, written once at capture like the rest of raw_memories.
                db.execSQL("ALTER TABLE raw_memories ADD COLUMN media_name TEXT")
                db.execSQL("ALTER TABLE derived_enrichments ADD COLUMN media_sha256 TEXT")
                db.execSQL("ALTER TABLE derived_enrichments ADD COLUMN event_dates TEXT")
                createUserTypesTable(db)
            }
            // Version 5 was reserved for the performance change below; it landed as version 7 so installs
            // already on version 6 (places) still get it.
            if (oldVersion < 6) {
                createLocationTables(db)
                copyLegacyExifLocations(db)
            }
            if (oldVersion < 7) {
                createIndexes(db)
                rebuildFtsWithMemoryIdDocids(db)
            }
            if (oldVersion < 8) {
                rebuildVectorsPerModel(db)
            }
            if (oldVersion < 9) {
                clearNonReceiptFacts(db)
            }
            if (oldVersion < 10) {
                // v10: indexes only (duplicate check by file hash, Vault "at Home/Work" filter); no data changes.
                createIndexes(db)
            }
            if (oldVersion < 11) {
                // v11 (ADR 0020): compact legacy float32 vector BLOBs in-place to symmetric int8 (~4× smaller).
                compactFloat32Vectors(db)
            }
            if (oldVersion < 12) {
                // v12 (ADR 0022): the user may move a memory to another day; the shared file's own date is kept
                // at capture (like media_name) to suggest one. Older memories have no file date.
                addColumnIfMissing(db, "raw_memories", "media_modified_iso", "TEXT")
                createUserDatesTable(db)
            }
            if (oldVersion < 13) {
                // v13: failed reads / AI passes are recorded instead of swallowed; nothing to backfill.
                createEnrichmentFailuresTable(db)
            }
            if (oldVersion < 14) {
                // v14 (ADR 0023): the user can fix a memory's event (another date, or "not an event").
                createUserEventsTable(db)
            }
            if (oldVersion < 15) {
                // v15: "Captured image" and the like leave the full-text index; only derived rows change.
                clearPlaceholderText(db)
            }
            if (oldVersion < 16) {
                // v16 (ADR 0028): memories the user linked to each other; starts empty.
                createLinksTable(db)
            }
            if (oldVersion < 17) {
                // v17 (ADR 0030): a memory can hold several files; the one it had becomes its first.
                createMemoryFileTables(db)
                copySingleMediaToFiles(db)
                rebuildVectorsPerFile(db)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * User-authored text overlay. Written only by explicit user edits; enrichment and **Re-index vault**
     * read it but never write it, and the original `raw_memories.raw_text` stays untouched.
     */
    private fun createUserEditsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS memory_user_edits (
                memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
                edited_text TEXT NOT NULL,
                edited_at_iso TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    /**
     * User-picked media type overriding detection (ADR 0010). Like `memory_user_edits` it is written only by
     * an explicit user action and survives **Re-index vault**.
     */
    private fun createUserTypesTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS memory_user_types (
                memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
                media_type TEXT NOT NULL,
                set_at_iso TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    private fun addColumnIfMissing(db: SQLiteDatabase, table: String, column: String, type: String) {
        val exists = db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            generateSequence { if (c.moveToNext()) c.getString(1) else null }.any { it == column }
        }
        if (!exists) db.execSQL("ALTER TABLE $table ADD COLUMN $column $type")
    }

    /**
     * User-picked day (and time) for a memory (ADR 0022), e.g. an old receipt saved today. Like `memory_user_edits`
     * it is written only by an explicit user action and survives **Re-index vault**; `raw_memories.captured_date`
     * keeps the day it was saved.
     */
    private fun createUserDatesTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS memory_user_dates (
                memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
                captured_date TEXT NOT NULL,
                captured_time TEXT NOT NULL,
                set_at_iso TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    /**
     * The user's fix of a memory's event in the Vault DATES view (ADR 0023): `status` `EVENT` with `event_token`
     * (`2027-01-09` or `2027-01-09T20:00`), or `NONE` for "not an event". Written only by the user; enrichment and
     * **Re-index vault** never touch it.
     */
    private fun createUserEventsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS memory_user_events (
                memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
                status TEXT NOT NULL,
                event_token TEXT,
                set_at_iso TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    /**
     * Two memories the user linked (ADR 0028), stored once with the lower id first because a link has no direction.
     * `status` is `LINKED`, or `DISMISSED` for a pair the user took apart. Written only by the user; enrichment and
     * **Re-index vault** never touch it, and deleting either memory removes the row.
     */
    private fun createLinksTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS memory_links (
                low_id INTEGER NOT NULL REFERENCES raw_memories(id) ON DELETE CASCADE,
                high_id INTEGER NOT NULL REFERENCES raw_memories(id) ON DELETE CASCADE,
                status TEXT NOT NULL,
                set_at_iso TEXT NOT NULL,
                PRIMARY KEY (low_id, high_id),
                CHECK (low_id < high_id)
            )
            """.trimIndent()
        )
        // The primary key finds a memory's links from the low side; this one finds them from the high side.
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_links_high ON memory_links(high_id)")
    }

    /**
     * Last failed enrichment step per memory (`INDEX` = OCR / text / vectors, `AI` = local LLM pass). Derived and
     * rebuildable like `derived_enrichments`: a successful pass deletes the row, **Re-index vault** retries every one.
     */
    private fun createEnrichmentFailuresTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS enrichment_failures (
                memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
                stage TEXT NOT NULL,
                reason TEXT NOT NULL,
                failed_at_iso TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    /**
     * `memory_fts` rows use `docid = memory_id`, so updating or deleting one memory's row is a docid lookup instead
     * of a scan of the whole full-text table (`memory_id` is a `notindexed` column, so `WHERE memory_id = ?`
     * read every row: about 7 ms per write at 10 000 memories, which made **Re-index vault** quadratic).
     */
    private fun createFtsTable(db: SQLiteDatabase, name: String) {
        db.execSQL(
            """
            CREATE VIRTUAL TABLE $name USING fts4(
                memory_id,
                raw_text,
                ocr_text,
                summary,
                structured_facts,
                tags,
                exif_location,
                notindexed=memory_id,
                tokenize=unicode61
            )
            """.trimIndent()
        )
    }

    /**
     * Location (ADR 0013). `memory_locations` is capture-time data, written once like `raw_memories`;
     * `known_places` is user-authored (Home, Work, ...); `memory_places` is derived and rebuildable.
     */
    private fun createLocationTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS memory_locations (
                memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
                latitude REAL NOT NULL,
                longitude REAL NOT NULL,
                accuracy_m REAL,
                source TEXT NOT NULL,
                recorded_at_iso TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS known_places (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                latitude REAL NOT NULL,
                longitude REAL NOT NULL,
                radius_m INTEGER NOT NULL,
                created_at_iso TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS memory_places (
                memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
                known_place_id INTEGER REFERENCES known_places(id) ON DELETE SET NULL,
                offline_label TEXT,
                geocoder_label TEXT,
                geocoded_at_iso TEXT,
                pipeline_version INTEGER NOT NULL,
                resolved_at_iso TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    /**
     * One row per memory, embedding model and [VectorKind] (ADR 0016), isolating vectors from different models
     * (e.g. fallback hash vs EmbeddingGemma 2). `kind` is `TEXT` (the memory's words) or `IMAGE` (the photo's pixels).
     * Like every derived table it can be rebuilt from `raw_memories`.
     */
    private fun createVectorTable(db: SQLiteDatabase, name: String) {
        db.execSQL(
            """
            CREATE TABLE $name (
                memory_id INTEGER NOT NULL REFERENCES raw_memories(id) ON DELETE CASCADE,
                model_id TEXT NOT NULL,
                kind TEXT NOT NULL DEFAULT 'TEXT',
                file_id INTEGER NOT NULL DEFAULT 0,
                dimensions INTEGER NOT NULL,
                vector_blob BLOB NOT NULL,
                PRIMARY KEY (memory_id, model_id, kind, file_id)
            )
            """.trimIndent()
        )
    }

    /** Search scans every vector of one model and kind. */
    private fun createVectorIndex(db: SQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_vectors_model_kind ON $VECTOR_TABLE(model_id, kind)")
    }

    /**
     * v17 (ADR 0030): one row per photo or file, the first one included, and what was read from each. `memory_files` is
     * capture data; `memory_file_readings` is derived and rebuilt by the next read.
     */
    private fun createMemoryFileTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS memory_files (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                memory_id INTEGER NOT NULL REFERENCES raw_memories(id) ON DELETE CASCADE,
                position INTEGER NOT NULL,
                kind TEXT NOT NULL,
                media_rel_path TEXT NOT NULL,
                media_name TEXT,
                media_modified_iso TEXT,
                taken_at_iso TEXT,
                latitude REAL,
                longitude REAL,
                added_at_iso TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_files_memory ON memory_files(memory_id, position)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS memory_file_readings (
                file_id INTEGER PRIMARY KEY REFERENCES memory_files(id) ON DELETE CASCADE,
                ocr_text TEXT,
                caption TEXT,
                media_type TEXT,
                media_sha256 TEXT,
                ocr_model_id TEXT,
                is_complete INTEGER NOT NULL DEFAULT 0,
                pipeline_version INTEGER NOT NULL,
                updated_at_iso TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_readings_sha ON memory_file_readings(media_sha256)")
    }

    /** v17: the media columns of `raw_memories` stay as captured; from now on the file rows are what is read. */
    private fun copySingleMediaToFiles(db: SQLiteDatabase) {
        db.execSQL(
            """
            INSERT INTO memory_files
                (memory_id, position, kind, media_rel_path, media_name, media_modified_iso, latitude, longitude, added_at_iso)
            SELECT r.id, 0, CASE r.kind WHEN 'FILE' THEN 'FILE' ELSE 'IMAGE' END, r.media_rel_path, r.media_name,
                r.media_modified_iso, l.latitude, l.longitude, r.captured_at_iso
            FROM raw_memories r LEFT JOIN memory_locations l ON l.memory_id = r.id AND l.source = 'EXIF'
            WHERE r.media_rel_path IS NOT NULL AND r.media_rel_path != ''
            ORDER BY r.id
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO memory_file_readings
                (file_id, ocr_text, media_type, media_sha256, ocr_model_id, is_complete, pipeline_version, updated_at_iso)
            SELECT f.id, d.ocr_text, d.media_type, d.media_sha256,
                CASE WHEN d.model_id LIKE '%$OCR_MODEL_ID%' THEN '$OCR_MODEL_ID' END,
                d.model_id LIKE '%$OCR_MODEL_ID%' OR (f.kind = 'FILE' AND d.ocr_text IS NOT NULL),
                d.pipeline_version, d.updated_at_iso
            FROM memory_files f JOIN derived_enrichments d ON d.memory_id = f.memory_id
            WHERE d.status NOT IN ('PENDING', 'FAILED')
            """.trimIndent()
        )
    }

    /** v17: a photo's vector belongs to its file, so a memory can have one per photo. Text vectors stay as they are. */
    private fun rebuildVectorsPerFile(db: SQLiteDatabase) {
        val staging = "${VECTOR_TABLE}_v17"
        db.execSQL("DROP TABLE IF EXISTS $staging")
        createVectorTable(db, staging)
        db.execSQL(
            """
            INSERT INTO $staging (memory_id, model_id, kind, file_id, dimensions, vector_blob)
            SELECT v.memory_id, v.model_id, v.kind, CASE v.kind WHEN 'IMAGE' THEN f.id ELSE 0 END, v.dimensions, v.vector_blob
            FROM $VECTOR_TABLE v LEFT JOIN memory_files f ON f.memory_id = v.memory_id
            WHERE v.kind != 'IMAGE' OR f.id IS NOT NULL
            """.trimIndent()
        )
        db.execSQL("DROP TABLE $VECTOR_TABLE")
        db.execSQL("ALTER TABLE $staging RENAME TO $VECTOR_TABLE")
        createVectorIndex(db)
    }

    /**
     * v9: only receipts keep `structured_facts`. Every other memory held a cut-off copy of its note or OCR text plus a
     * date, which repeated what the index already has in full; clear it in the table and in the FTS index.
     */
    private fun clearNonReceiptFacts(db: SQLiteDatabase) {
        val nonReceipt = "(media_type IS NULL OR media_type != 'RECEIPT') AND structured_facts IS NOT NULL"
        db.execSQL(
            """
            UPDATE $FTS_TABLE SET structured_facts = ''
            WHERE docid IN (SELECT memory_id FROM derived_enrichments WHERE $nonReceipt)
            """.trimIndent()
        )
        db.execSQL("UPDATE derived_enrichments SET structured_facts = NULL WHERE $nonReceipt")
    }

    /**
     * v15: a capture without a note is indexed on its file name alone, as [FtsIndex.rawText] writes it now. A memory
     * whose text the user edited is left as it is.
     */
    private fun clearPlaceholderText(db: SQLiteDatabase) {
        createUserEditsTable(db)
        val names = CapturePlaceholders.all.toTypedArray()
        val placeholders = names.joinToString(",") { "?" }
        db.execSQL(
            """
            UPDATE $FTS_TABLE SET raw_text =
                COALESCE((SELECT r.media_name FROM raw_memories r WHERE r.id = $FTS_TABLE.docid), '')
            WHERE docid IN (
                SELECT id FROM raw_memories
                WHERE raw_text IN ($placeholders) AND id NOT IN (SELECT memory_id FROM memory_user_edits)
            )
            """.trimIndent(),
            names
        )
    }

    /**
     * v11 (ADR 0020): converts legacy float32 vector BLOBs (`dimensions * 4` bytes) in-place to symmetric int8
     * (`7 + dimensions` bytes), cutting `memory_vectors` roughly 4× on disk and in backups without re-embedding.
     * Paginated by `rowid` so large vaults upgrade in < 1 MB of heap.
     */
    private fun compactFloat32Vectors(db: SQLiteDatabase) {
        val update = db.compileStatement("UPDATE $VECTOR_TABLE SET vector_blob = ? WHERE rowid = ?")
        try {
            var lastRowId = 0L
            val batch = ArrayList<Pair<Long, ByteArray>>(VECTOR_COMPACT_BATCH)
            while (true) {
                batch.clear()
                var fetched = 0
                db.rawQuery(
                    """
                    SELECT rowid, dimensions, vector_blob FROM $VECTOR_TABLE
                    WHERE rowid > ? AND dimensions > 0 AND length(vector_blob) = dimensions * ${Float.SIZE_BYTES}
                    ORDER BY rowid LIMIT $VECTOR_COMPACT_BATCH
                    """.trimIndent(),
                    arrayOf(lastRowId.toString())
                ).use { c ->
                    while (c.moveToNext()) {
                        fetched++
                        val rowId = c.getLong(0)
                        val dims = c.getInt(1)
                        val blob = c.getBlob(2)
                        lastRowId = rowId
                        VectorCodec.compactLegacyBlob(blob, dims)?.let { compacted ->
                            batch += rowId to compacted
                        }
                    }
                }
                if (fetched == 0) break
                for ((rowId, compacted) in batch) {
                    update.clearBindings()
                    update.bindBlob(1, compacted)
                    update.bindLong(2, rowId)
                    update.executeUpdateDelete()
                }
            }
        } finally {
            update.close()
        }
    }

    /** v8: moves the one-vector-per-memory rows into the per-model table as `TEXT` vectors. */
    private fun rebuildVectorsPerModel(db: SQLiteDatabase) {
        val staging = "${VECTOR_TABLE}_v8"
        db.execSQL("DROP TABLE IF EXISTS $staging")
        createVectorTable(db, staging)
        val hasOld = db.rawQuery("SELECT 1 FROM sqlite_master WHERE name = ?", arrayOf(VECTOR_TABLE)).use { it.moveToFirst() }
        if (hasOld) {
            db.execSQL(
                """
                INSERT OR IGNORE INTO $staging (memory_id, model_id, kind, dimensions, vector_blob)
                SELECT memory_id, model_id, '${VectorKind.TEXT.name}', dimensions, vector_blob FROM $VECTOR_TABLE
                WHERE memory_id IN (SELECT id FROM raw_memories)
                """.trimIndent()
            )
            db.execSQL("DROP TABLE $VECTOR_TABLE")
        }
        db.execSQL("ALTER TABLE $staging RENAME TO $VECTOR_TABLE")
    }

    /** Stream / Vault order (newest first) and the enrichment queue's status lookups. */
    private fun createIndexes(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE INDEX IF NOT EXISTS idx_raw_memories_captured
            ON raw_memories(captured_date DESC, captured_time DESC, id DESC)
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_derived_status ON derived_enrichments(status)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_derived_space ON derived_enrichments(space_id)")
        // v10: the Inspector's "same file" duplicate check, and browsing one known place.
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_derived_sha ON derived_enrichments(media_sha256)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_places_known ON memory_places(known_place_id)")
    }

    /** v7: copies the derived FTS rows into a table keyed by `docid = memory_id`, keeping the newest row per memory. */
    private fun rebuildFtsWithMemoryIdDocids(db: SQLiteDatabase) {
        val hasFts = db.rawQuery("SELECT 1 FROM sqlite_master WHERE name = ?", arrayOf(FTS_TABLE)).use { it.moveToFirst() }
        if (!hasFts) {
            createFtsTable(db, FTS_TABLE)
            return
        }
        val staging = "${FTS_TABLE}_v7"
        db.execSQL("DROP TABLE IF EXISTS $staging")
        createFtsTable(db, staging)
        db.execSQL(
            """
            INSERT INTO $staging (docid, memory_id, raw_text, ocr_text, summary, structured_facts, tags, exif_location)
            SELECT CAST(f.memory_id AS INTEGER), f.memory_id, f.raw_text, f.ocr_text, f.summary, f.structured_facts,
                   f.tags, f.exif_location
            FROM $FTS_TABLE f
            WHERE f.docid IN (SELECT MAX(docid) FROM $FTS_TABLE GROUP BY memory_id)
              AND CAST(f.memory_id AS INTEGER) IN (SELECT id FROM raw_memories)
            """.trimIndent()
        )
        db.execSQL("DROP TABLE $FTS_TABLE")
        db.execSQL("ALTER TABLE $staging RENAME TO $FTS_TABLE")
    }

    /** Version 6: EXIF coordinates were only kept as formatted text; parse them into `memory_locations`. */
    private fun copyLegacyExifLocations(db: SQLiteDatabase) {
        db.rawQuery(
            "SELECT id, exif_location, captured_at_iso FROM raw_memories WHERE exif_location IS NOT NULL",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val (lat, lon) = GeoMath.parseCoordinates(c.getString(1)) ?: continue
                db.insertWithOnConflict("memory_locations", null, ContentValues().apply {
                    put("memory_id", c.getLong(0))
                    put("latitude", lat)
                    put("longitude", lon)
                    put("source", LocationSource.EXIF.name)
                    put("recorded_at_iso", c.getString(2))
                }, SQLiteDatabase.CONFLICT_IGNORE)
            }
        }
    }

    private fun seedDefaultSpaces(db: SQLiteDatabase) {
        val nowIso = "2026-12-16T00:00:00"
        val inbox = DefaultSpaces.Inbox
        val values = ContentValues().apply {
            put("id", inbox.id)
            put("code", inbox.code)
            put("name", inbox.name)
            put("description", inbox.description)
            put("color_hex", inbox.colorHex)
            put("created_at_iso", nowIso)
        }
        db.insert("spaces", null, values)
    }

    companion object {
        const val DATABASE_NAME = "kist.db"

        /** A restore swap is renames plus one open; anything waiting longer gives up with an exception. */
        private const val SWAP_WAIT_SECONDS = 60L
        private const val VECTOR_COMPACT_BATCH = 256
        const val DATABASE_VERSION = 17
        /** Written out, not taken from the catalog: the v17 upgrade must keep meaning the model of its day. */
        private const val OCR_MODEL_ID = "paddleocr-v5-mobile"
        const val FTS_TABLE = "memory_fts"
        const val VECTOR_TABLE = "memory_vectors"
        const val PIPELINE_VERSION = 6

        /** Version of the place-label rules in `memory_places`; bump to re-resolve every memory. */
        const val PLACE_PIPELINE_VERSION = 1
    }
}
