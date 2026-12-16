package io.github.tebben.kist.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import android.widget.Toast
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.MemoryRecord
import java.time.ZoneId

/**
 * Opens the user's calendar app with a pre-filled event for a date found in a memory. Uses the standard
 * `ACTION_INSERT` hand-off, so Kist needs no calendar permission and never writes events itself; the user
 * reviews and saves in their calendar app.
 */
object CalendarHandoff {

    private const val TITLE_MAX_CHARS = 80
    private const val TIMED_EVENT_MINUTES = 60L

    fun addEvent(context: Context, record: MemoryRecord, date: EventDate) {
        val zone = ZoneId.systemDefault()
        val start = date.time?.let { date.date.atTime(it) } ?: date.date.atStartOfDay()
        val startMillis = start.atZone(zone).toInstant().toEpochMilli()
        val intent = Intent(Intent.ACTION_INSERT)
            .setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, titleFor(record))
            .putExtra(CalendarContract.Events.DESCRIPTION, "From Kist ${record.raw.code}")
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMillis)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (date.time == null) {
            intent.putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
        } else {
            val end = start.plusMinutes(TIMED_EVENT_MINUTES).atZone(zone).toInstant().toEpochMilli()
            intent.putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
        }
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No calendar app installed", Toast.LENGTH_SHORT).show()
        }
    }

    private fun titleFor(record: MemoryRecord): String {
        val text = record.raw.text.takeUnless { CapturePlaceholders.isPlaceholder(it) }
            ?: record.derived.summary
            ?: record.raw.mediaName
            ?: record.raw.code
        val firstSentence = text.lineSequence().first().substringBefore(". ").trim()
        return if (firstSentence.length <= TITLE_MAX_CHARS) firstSentence else firstSentence.take(TITLE_MAX_CHARS - 1) + "…"
    }
}
