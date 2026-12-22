package io.github.tebben.kist.core.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.FtsRanker
import io.github.tebben.kist.core.model.MemoryMarkdown
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.core.model.QueryTokenizer

/**
 * The `memory_fts` full-text table (FTS4). Every write goes through [upsertRow], which keeps `docid = memory_id`
 * (schema v7). Callers handle threading and transactions.
 */
internal object FtsIndex {

    fun upsertRow(
        db: SQLiteDatabase,
        memoryId: Long,
        rawText: String,
        ocrText: String,
        summary: String,
        structuredFacts: String,
        tags: String,
        exifLocation: String
    ) {
        // docid = memory_id (schema v7): a docid lookup, not a scan of the whole full-text table.
        db.delete(KistDatabaseHelper.FTS_TABLE, "docid = ?", arrayOf(memoryId.toString()))
        db.insertOrThrow(KistDatabaseHelper.FTS_TABLE, null, ContentValues().apply {
            put("docid", memoryId)
            put("memory_id", memoryId)
            put("raw_text", rawText)
            put("ocr_text", ocrText)
            put("summary", summary)
            put("structured_facts", structuredFacts)
            put("tags", tags)
            put("exif_location", exifLocation)
        })
    }

    /**
     * Rewrites [record]'s row from what is stored, with new [tags], [structuredFacts] or [placeText] where those
     * changed; everything else comes from the record as read.
     */
    fun rewriteRow(
        db: SQLiteDatabase,
        record: MemoryRecord,
        tags: List<String> = record.derived.tags,
        structuredFacts: String = record.derived.structuredFacts.orEmpty(),
        placeText: String = PlaceLabels.searchable(record).orEmpty()
    ) = upsertRow(
        db = db,
        memoryId = record.raw.id,
        rawText = rawText(record.raw.text, record.fileNames),
        ocrText = record.derived.ocrText.orEmpty(),
        summary = summaryText(record.derived.summary, record.photoCaptions),
        structuredFacts = structuredFacts,
        tags = tags.joinToString(" "),
        exifLocation = placeText
    )

    fun deleteRow(db: SQLiteDatabase, memoryId: Long) {
        db.delete(KistDatabaseHelper.FTS_TABLE, "docid = ?", arrayOf(memoryId.toString()))
    }

    /**
     * FTS `raw_text`: the effective text plus the original file name, so `factuur coolblue` finds the PDF. Markdown
     * symbols are dropped first ([MemoryMarkdown.toPlainText]) so `**` or `#` never reach the index, and neither does
     * a "Captured image" placeholder, which would make every photo without a note match "image".
     */
    fun rawText(text: String, mediaName: String?): String =
        listOfNotNull(MemoryMarkdown.toPlainText(text).takeUnless { CapturePlaceholders.isPlaceholder(text) }, mediaName)
            .joinToString(" ")

    /** FTS `summary`: the summary, and what each photo shows when a memory has several. */
    fun summaryText(summary: String?, photoCaptions: List<String>): String =
        (listOfNotNull(summary) + photoCaptions).joinToString("\n")

    /** Best-scoring memory ids for [query]'s content words (prefix match), recency breaking ties. */
    fun searchIds(db: SQLiteDatabase, query: String, spaceId: Long?, limit: Int): List<Long> {
        val tokens = QueryTokenizer.contentTerms(query, minLength = 2)
            .distinct()
            .take(8)
        if (tokens.isEmpty()) return emptyList()

        val ftsExpr = tokens.joinToString(" OR ") { "$it*" }
        // FTS4 has no ranking of its own, so a bare LIMIT returned the first rows SQLite found (the oldest
        // memories). Score every match from its matchinfo and keep the best; recency breaks ties.
        val sql = buildString {
            append("SELECT f.docid, matchinfo(${KistDatabaseHelper.FTS_TABLE}, 'pcnx') FROM ${KistDatabaseHelper.FTS_TABLE} f ")
            if (spaceId != null) append("JOIN derived_enrichments d ON d.memory_id = f.docid ")
            append("WHERE ${KistDatabaseHelper.FTS_TABLE} MATCH ? ")
            if (spaceId != null) append("AND d.space_id = ? ")
        }
        val args = if (spaceId != null) arrayOf(ftsExpr, spaceId.toString()) else arrayOf(ftsExpr)

        val scored = mutableListOf<Pair<Long, Double>>()
        runCatching {
            db.rawQuery(sql, args).use { c ->
                while (c.moveToNext()) {
                    scored += c.getLong(0) to FtsRanker.score(FtsRanker.decode(c.getBlob(1)), FTS_COLUMN_WEIGHTS)
                }
            }
        }
        return scored.sortedWith(compareByDescending<Pair<Long, Double>> { it.second }.thenByDescending { it.first })
            .take(limit)
            .map { it.first }
    }

    /**
     * [FtsRanker] weight per `memory_fts` column: memory_id (not indexed), raw_text, ocr_text, summary,
     * structured_facts, tags, exif_location. What the user wrote counts most; long OCR text least.
     */
    private val FTS_COLUMN_WEIGHTS = doubleArrayOf(0.0, 2.0, 0.8, 1.0, 1.0, 1.5, 1.0)
}
