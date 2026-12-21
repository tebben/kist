package io.github.tebben.kist.core.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import io.github.tebben.kist.core.model.KistClock
import java.time.format.DateTimeFormatter

/** SQL for `memory_links` (schema v16, ADR 0028). Callers handle threading, transactions and the write lock. */
internal class MemoryLinkStore(private val dbHelper: KistDatabaseHelper) {

    fun linkedIds(memoryId: Long): List<Long> = dbHelper.readableDatabase.rawQuery(
        """
        SELECT high_id FROM memory_links WHERE low_id = ? AND status = '$LINKED'
        UNION ALL
        SELECT low_id FROM memory_links WHERE high_id = ? AND status = '$LINKED'
        """.trimIndent(),
        arrayOf(memoryId.toString(), memoryId.toString())
    ).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }

    /** Every memory the user linked to [memoryId] or said does not belong with it. */
    fun decidedIds(memoryId: Long): Set<Long> = dbHelper.readableDatabase.rawQuery(
        "SELECT high_id FROM memory_links WHERE low_id = ? UNION SELECT low_id FROM memory_links WHERE high_id = ?",
        arrayOf(memoryId.toString(), memoryId.toString())
    ).use { c -> buildSet { while (c.moveToNext()) add(c.getLong(0)) } }

    /** Every link, listed from both of its memories. */
    fun all(): Map<Long, List<Long>> {
        val links = HashMap<Long, MutableList<Long>>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT low_id, high_id FROM memory_links WHERE status = '$LINKED' ORDER BY low_id, high_id", null
        ).use { c ->
            while (c.moveToNext()) {
                val low = c.getLong(0)
                val high = c.getLong(1)
                links.getOrPut(low) { mutableListOf() } += high
                links.getOrPut(high) { mutableListOf() } += low
            }
        }
        return links
    }

    fun set(db: SQLiteDatabase, a: Long, b: Long, status: String) {
        db.replaceOrThrow("memory_links", null, ContentValues().apply {
            put("low_id", minOf(a, b))
            put("high_id", maxOf(a, b))
            put("status", status)
            put("set_at_iso", KistClock.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
        })
    }

    companion object {
        const val LINKED = "LINKED"
        /** The user took the pair apart; kept so Kist never proposes it again. */
        const val DISMISSED = "DISMISSED"
    }
}
