package io.github.tebben.kist.core.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import io.github.tebben.kist.core.model.EnrichmentStage
import io.github.tebben.kist.core.model.KistClock
import java.time.format.DateTimeFormatter

/** SQL for `enrichment_failures` (schema v13): why a memory could not be read or AI-enriched. Callers handle threading. */
internal class EnrichmentFailureStore(private val dbHelper: KistDatabaseHelper) {

    /** Keeps an INDEX failure over a later AI one: a memory that could not be read is the bigger problem. */
    fun record(memoryId: Long, stage: EnrichmentStage, reason: String) {
        val db = dbHelper.writableDatabase
        if (stage == EnrichmentStage.AI) {
            val hasIndexFailure = db.rawQuery(
                "SELECT 1 FROM enrichment_failures WHERE memory_id = ? AND stage = ?",
                arrayOf(memoryId.toString(), EnrichmentStage.INDEX.name)
            ).use { it.moveToFirst() }
            if (hasIndexFailure) return
        }
        // The memory may have been deleted meanwhile; the foreign key then refuses the row, which is fine.
        runCatching {
            db.replaceOrThrow("enrichment_failures", null, ContentValues().apply {
                put("memory_id", memoryId)
                put("stage", stage.name)
                put("reason", reason.take(MAX_FAILURE_REASON))
                put("failed_at_iso", KistClock.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
            })
        }
    }

    fun clear(db: SQLiteDatabase, memoryId: Long, stages: List<EnrichmentStage>) {
        if (stages.isEmpty()) return
        db.delete(
            "enrichment_failures",
            "memory_id = ? AND stage IN (${stages.joinToString(",") { "?" }})",
            arrayOf(memoryId.toString()) + stages.map { it.name }
        )
    }

    fun failedIds(): List<Long> {
        val ids = mutableListOf<Long>()
        dbHelper.readableDatabase.rawQuery("SELECT memory_id FROM enrichment_failures ORDER BY memory_id", null).use { c ->
            while (c.moveToNext()) ids += c.getLong(0)
        }
        return ids
    }

    fun count(): Int = dbHelper.readableDatabase.rawQuery("SELECT COUNT(*) FROM enrichment_failures", null)
        .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    companion object {
        private const val MAX_FAILURE_REASON = 160

        /** One line for the Inspector: the exception's class and the first line of its message. */
        fun reasonOf(e: Exception): String {
            val name = e::class.simpleName ?: "Error"
            val message = e.message?.lineSequence()?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
            return if (message != null) "$name: $message" else name
        }
    }
}
