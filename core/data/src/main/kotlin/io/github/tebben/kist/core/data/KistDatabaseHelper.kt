package io.github.tebben.kist.core.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import io.github.tebben.kist.core.model.DefaultSpaces

/**
 * Local SQLite schema separating immutable raw user memories from rebuildable
 * derived enrichments, vector BLOBs, and built-in Android FTS4 full-text indexes.
 */
class KistDatabaseHelper(context: Context) :
    SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {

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
                media_name TEXT
            )
            """.trimIndent()
        )

        createUserEditsTable(db)
        createUserTypesTable(db)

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

        db.execSQL(
            """
            CREATE TABLE memory_vectors (
                memory_id INTEGER PRIMARY KEY REFERENCES raw_memories(id) ON DELETE CASCADE,
                dimensions INTEGER NOT NULL,
                model_id TEXT NOT NULL,
                vector_blob BLOB NOT NULL
            )
            """.trimIndent()
        )

        // Android AOSP SQLite includes FTS4 natively across API 29-36 without external SQLite AARs.
        db.execSQL(
            """
            CREATE VIRTUAL TABLE memory_fts USING fts4(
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
        const val DATABASE_VERSION = 4
        const val PIPELINE_VERSION = 3
    }
}
