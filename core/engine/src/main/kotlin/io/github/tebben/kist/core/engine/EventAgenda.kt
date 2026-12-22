package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryEvent
import io.github.tebben.kist.core.model.MemoryRecord
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** One row of the Vault DATES view: a memory, its event, and how many copies of the same event it stands for. */
data class DatedMemory(
    val record: MemoryRecord,
    val event: MemoryEvent,
    /** Ticket PDF + screenshot of the same concert fold into one row: `×2`. */
    val copies: Int = 1
)

/** A group bar of the DATES view and its rows. */
data class AgendaSection(val key: String, val title: String, val isToday: Boolean, val rows: List<DatedMemory>)

/**
 * Builds the DATES view: past events above today (oldest at the top), then TODAY, TOMORROW, THIS WEEK, NEXT WEEK and
 * months with their year. Within a day, all-day items come first, then by time. A multi-day event that is running
 * today sits under TODAY.
 */
object EventAgenda {

    fun resolveAll(records: List<MemoryRecord>, today: LocalDate): List<DatedMemory> = foldCopies(
        records.mapNotNull { record -> EventResolver.resolve(record, today)?.let { DatedMemory(record, it) } }
    )

    /**
     * Folds memories that are the same event (same day and time, and a shared word in their text) into one row. The
     * ticket, else the memory with the user's own note, stands for the group.
     */
    fun foldCopies(rows: List<DatedMemory>): List<DatedMemory> {
        val out = mutableListOf<DatedMemory>()
        rows.groupBy { it.event.start }.forEach { (start, group) ->
            if (start.time == null || group.size == 1) {
                out += group
                return@forEach
            }
            val left = group.toMutableList()
            while (left.isNotEmpty()) {
                val seed = left.removeAt(0)
                val words = significantWords(seed.record)
                val same = left.filter { other -> significantWords(other.record).any { it in words } }
                left.removeAll(same)
                val all = listOf(seed) + same
                val lead = all.sortedWith(
                    compareByDescending<DatedMemory> { it.record.mediaType == MediaType.TICKET }
                        .thenByDescending { ownText(it.record) != null }
                        .thenBy { it.record.raw.id }
                ).first()
                out += lead.copy(copies = all.size)
            }
        }
        return out
    }

    private val wordPattern = Regex("""[\p{L}\d]{4,}""")
    private val commonWords = setOf(
        "datum", "date", "tijd", "time", "aanvang", "start", "ticket", "tickets", "entree", "deur", "deuren", "open",
        "zaal", "locatie", "location", "venue", "naam", "name", "prijs", "price", "totaal", "total", "voor", "with",
        "from", "naar", "door", "deze", "your", "jouw", "zaterdag", "zondag", "maandag", "dinsdag", "woensdag",
        "donderdag", "vrijdag"
    )

    /** The user's note; the "Captured image" Kist fills in for a photo without one says nothing about the event. */
    private fun ownText(record: MemoryRecord): String? =
        record.raw.text.takeUnless { it.isBlank() || CapturePlaceholders.isPlaceholder(it) }

    private fun significantWords(record: MemoryRecord): Set<String> =
        wordPattern.findAll(listOfNotNull(ownText(record), record.derived.summary, record.derived.ocrText?.take(400)).joinToString(" "))
            .map { it.value.lowercase() }
            .filter { it !in commonWords && it.any(Char::isLetter) }
            .toSet()

    fun sections(rows: List<DatedMemory>, today: LocalDate): List<AgendaSection> {
        val tomorrow = today.plusDays(1)
        val weekEnd = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
        val nextWeekEnd = weekEnd.plusDays(7)
        fun bucket(row: DatedMemory): Pair<String, String> {
            val event = row.event
            val d = event.start.date
            return when {
                event.lastDate.isBefore(today) -> "p-${d.year}-${d.monthValue}" to monthTitle(d)
                event.isOn(today) -> TODAY_KEY to "TODAY"
                d == tomorrow -> "tomorrow" to "TOMORROW"
                !d.isAfter(weekEnd) -> "this-week" to "THIS WEEK"
                !d.isAfter(nextWeekEnd) -> "next-week" to "NEXT WEEK"
                else -> "f-${d.year}-${d.monthValue}" to monthTitle(d)
            }
        }
        val sorted = rows.sortedWith(
            compareBy<DatedMemory> { it.event.start.date }
                .thenBy { it.event.start.time != null }
                .thenBy { it.event.start.time ?: LocalTime.MIN }
                .thenBy { it.record.raw.id }
        )
        val (past, ahead) = sorted.partition { it.event.lastDate.isBefore(today) }
        val sections = linkedMapOf<String, Pair<String, MutableList<DatedMemory>>>()
        past.forEach { row -> bucket(row).let { (k, t) -> sections.getOrPut(k) { t to mutableListOf() }.second.add(row) } }
        sections.getOrPut(TODAY_KEY) { "TODAY" to mutableListOf() }
        ahead.forEach { row -> bucket(row).let { (k, t) -> sections.getOrPut(k) { t to mutableListOf() }.second.add(row) } }
        return sections.map { (k, v) -> AgendaSection(k, v.first, k == TODAY_KEY, v.second) }
    }

    const val TODAY_KEY = "today"

    private fun monthTitle(d: LocalDate): String =
        "${d.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).uppercase()} ${d.year}"
}
