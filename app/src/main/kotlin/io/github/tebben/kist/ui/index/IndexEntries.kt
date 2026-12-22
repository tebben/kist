package io.github.tebben.kist.ui.index

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.core.model.MoneyText
import io.github.tebben.kist.core.engine.MemoryReceipts
import io.github.tebben.kist.core.engine.ReceiptFactExtractor
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.engine.EventResolver
import io.github.tebben.kist.core.model.DefaultSpaces
import io.github.tebben.kist.core.model.MemoryEvent
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryFile
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.ui.components.LocalMemoryThumbnail
import io.github.tebben.kist.ui.components.NoteKind
import io.github.tebben.kist.ui.components.noteKindOf
import io.github.tebben.kist.ui.components.reelBucketFor
import io.github.tebben.kist.ui.components.slotBodyText
import io.github.tebben.kist.ui.components.slotPreview
import io.github.tebben.kist.ui.components.splitReceiptTotal
import java.io.File
import java.time.LocalDate
import java.util.Locale

/**
 * What one entry says. [plain] means the first line is a sentence, not a name: it is set as running text instead of
 * a headline. [byKist] means Kist wrote it (a caption or summary), because the user wrote nothing.
 */
internal data class EntryText(
    val title: String, val sub: String?, val reading: Boolean, val plain: Boolean = false, val byKist: Boolean = false,
    /** What followed the event's date on the title's own line (`Dr. Kuipers`); also the start of [sub]. */
    val afterDate: String? = null
)

private val LONG_REFERENCE = Regex("""^[A-Z]{2}\d{2}[A-Z0-9]{8,}$|^[\d\s-]{10,}$""")

/** The longest first line that still reads as a title. */
internal const val TITLE_MAX = 64

/** Words that end in a full stop without ending the sentence, so `Dr. Jansen` is never cut in two. */
private val ABBREVIATIONS = setOf(
    "dr", "mr", "mrs", "ms", "prof", "st", "nr", "no", "vs", "etc", "ca", "incl", "excl", "tel", "mevr", "dhr", "ing",
    "drs", "ir", "bv", "nv", "ev", "o.a", "bijv", "e.g", "i.e", "approx", "min", "max", "art", "jr", "sr"
)

/** The receipt's printed total (`€ 20,50`), when the fast pass found one. */
internal fun receiptTotal(record: MemoryRecord): String? {
    if (record.mediaType != MediaType.RECEIPT) return null
    return splitReceiptTotal(record.derived.structuredFacts ?: record.raw.text).second
}

/** What the user wrote themselves, or `null` when the text is only the placeholder of a photo or file. */
internal fun userNoteOf(record: MemoryRecord): String? =
    record.raw.text.takeIf { it.isNotBlank() && !CapturePlaceholders.isPlaceholder(it) }

/**
 * The user's words as a title and the rest. One rule everywhere: the title is the first line, when it is short.
 * [gap] is what stood between the two (line breaks, or the space after a first sentence), so `title + gap + body`
 * is the note as it was written.
 */
internal data class NoteParts(val title: String?, val body: String, val gap: String = "") {
    /** Empty lines the user left between the title and the rest. */
    val blankLines: Int get() = (gap.count { it == '\n' } - 1).coerceAtLeast(0)

    /** The note after an edit of its [newTitle] and [newBody], with the space between them as it was. */
    fun rejoin(newTitle: String, newBody: String): String {
        if (newTitle == title.orEmpty() && newBody == body) return title.orEmpty() + gap + body
        val first = newTitle.trim()
        val rest = newBody.trim('\n').trimEnd()
        if (first.isEmpty() || rest.isBlank()) return first + rest.trim()
        // A first sentence only stays on the line of the rest while it is untouched; a new title gets its own line.
        return first + (if ('\n' in gap || (gap.isNotEmpty() && first == title)) gap else "\n") + rest
    }
}

/**
 * Splits a note into its title and body. A short first line is the title. A long first line gives up its first
 * sentence when that is short; otherwise the note has no title and is simply text.
 */
internal fun noteParts(text: String): NoteParts {
    val note = text.trim().replace("\r\n", "\n")
    val first = note.substringBefore('\n').trimEnd()
    if (first.isEmpty()) return NoteParts(null, note)
    val titleEnd = if (first.length <= TITLE_MAX) first.length else sentenceEnd(first)?.plus(1) ?: return NoteParts(null, note)
    val after = note.substring(titleEnd)
    val space = after.takeWhile(Char::isWhitespace)
    // The gap ends at its last line break: spaces after it indent the first line of the rest.
    val gap = if ('\n' in space) space.substring(0, space.lastIndexOf('\n') + 1) else space
    return NoteParts(note.substring(0, titleEnd), after.substring(gap.length), gap)
}

/** Index of the mark that ends the first sentence of [line], when that sentence is short enough to be a title. */
private fun sentenceEnd(line: String): Int? {
    var from = 0
    while (true) {
        val at = line.indexOfAny(charArrayOf('.', '!', '?'), from).takeIf { it >= 0 } ?: return null
        if (at > TITLE_MAX) return null
        val endsSentence = at + 1 < line.length && line[at + 1] == ' '
        val word = line.substring(0, at).substringAfterLast(' ').lowercase(Locale.ROOT)
        if (endsSentence && at >= 8 && word !in ABBREVIATIONS && !(word.length == 1 && word[0].isLetter())) return at
        from = at + 1
    }
}

private fun flat(text: String): String = slotPreview(text).lines().map(String::trim).filter(String::isNotEmpty).joinToString(" ")

/** [text] as an entry: its title and the rest, or all of it as running text when it has no title. */
private fun entryOf(text: String, byKist: Boolean = false): EntryText {
    val parts = noteParts(text)
    val body = flat(parts.body).ifEmpty { null }
    return if (parts.title != null) EntryText(flat(parts.title), body, false, byKist = byKist)
    else EntryText(body ?: "Untitled", null, false, plain = true, byKist = byKist)
}

internal fun entryText(record: MemoryRecord): EntryText {
    val userNote = userNoteOf(record)
    if (record.derived.status == EnrichmentStatus.PENDING && userNote == null) {
        return EntryText("Reading ${if (record.files.size > 1) "these" else "this"} ${mediaNoun(record)}…", null, reading = true)
    }
    if (record.mediaType == MediaType.RECEIPT) {
        val facts = splitReceiptTotal(record.derived.structuredFacts ?: record.raw.text).first
        val store = facts.split(" · ").map(String::trim)
            .filter { it.isNotEmpty() && it != record.raw.capturedDate && !LONG_REFERENCE.matches(it) }
            .joinToString(" · ")
            .ifBlank { facts }
        // Your own words name the receipt; the shop Kist read from it goes on the second line.
        if (userNote != null && record.raw.kind != MemoryKind.FACT) {
            val own = entryOf(userNote)
            val shop = store.takeIf { it.isNotBlank() && !own.title.contains(it, ignoreCase = true) }
            return own.copy(sub = listOfNotNull(own.sub, shop).joinToString(" · ").ifEmpty { null })
        }
        return EntryText(store.ifBlank { "Receipt" }, null, reading = false, byKist = record.raw.kind != MemoryKind.FACT)
    }
    if (userNote != null) return entryOf(userNote)
    if (record.raw.kind == MemoryKind.FILE) {
        val name = record.raw.mediaName
        val body = flat(slotBodyText(record))
        return if (name != null) EntryText(name, body.takeIf { it.isNotBlank() && it != name }, false) else entryOf(body, byKist = true)
    }
    return entryOf(slotBodyText(record), byKist = true)
}

private val EXPIRY_WORDS = Regex("""\b(expires?|expiry|valid until|valid thru|verloopt|vervalt|geldig tot|houdbaar tot)\b""", RegexOption.IGNORE_CASE)

/**
 * The event an entry's date tile shows: something to attend or a payment that is due. A date that only says when
 * a passport or card runs out is not an event, unless the user set it as one.
 */
internal fun entryEvent(record: MemoryRecord, today: LocalDate = KistClock.today()): MemoryEvent? {
    val event = EventResolver.resolve(record, today) ?: return null
    if (!event.isSetByUser && !event.isDue && record.mediaType != MediaType.TICKET && EXPIRY_WORDS.containsMatchIn(record.raw.text)) return null
    return event
}

private val DATE_IN_TITLE = Regex("""\s*(?:\b(?:on|op|at|om)\s+)?\d{4}-\d{2}-\d{2}(?:\s*(?:at|om)?\s*\d{1,2}[.:]\d{2})?""")

/** A note's own amount (`Paid € 34,50 for…`), shown as a figure on the right like a receipt total. */
internal fun noteAmount(record: MemoryRecord): String? {
    if (record.raw.kind != MemoryKind.FACT || CapturePlaceholders.isPlaceholder(record.raw.text)) return null
    val line = record.raw.text.lineSequence().firstOrNull { it.isNotBlank() } ?: return null
    // Two amounts on a line are a sum or a comparison, not one price to pull out.
    val found = MoneyText.find(line).singleOrNull()?.takeIf { it.currency == "€" } ?: return null
    val figure = EuropeanFormat.formatEuro(found.cents)
    val hasCents = Regex("""[.,]\d{2}(?!\d)""").containsMatchIn(line.substring(found.range))
    return if (hasCents) figure else figure.removeSuffix(",00")
}

/**
 * What the row shows once the tile and the figure carry the date and the amount: `Dentist appointment 2026-12-22
 * at 09:30, Dr. Kuipers` becomes `Dentist appointment` over `Dr. Kuipers`. Text that would not survive the cut
 * is left as it was.
 */
internal fun rowText(record: MemoryRecord, event: MemoryEvent?, amount: String?): EntryText {
    val shown = entryText(record)
    if (shown.reading) return shown
    var title = shown.title
    if (event != null) title = DATE_IN_TITLE.replaceFirst(title, "")
    if (amount != null && record.mediaType != MediaType.RECEIPT) MoneyText.find(title).firstOrNull()?.let { title = title.removeRange(it.range) }
    title = title.replace(Regex("""\s+"""), " ").replace(" ,", ",").trim().trim(',', ';', ':', '-').trim()
    if (title == shown.title || title.length < 4) return shown
    val comma = title.indexOf(", ")
    if (event != null && comma >= 4) {
        val afterDate = title.substring(comma + 2)
        val rest = listOfNotNull(afterDate, shown.sub).joinToString(" ")
        return EntryText(title.substring(0, comma), rest, false, byKist = shown.byKist, afterDate = afterDate)
    }
    return shown.copy(title = title)
}

/** The two lines of the time column: `09:30`, `Sat` over `21:40`, or `18 Dec` over the time or the year. */
internal fun entryStamp(record: MemoryRecord, ranked: Boolean, today: LocalDate = KistClock.today()): Pair<String, String?> {
    val day = IxDates.parse(record.raw.capturedDate) ?: return record.raw.capturedTime to null
    if (ranked) {
        return if (day == today) record.raw.capturedTime to "today" else IxDates.short(day) to day.year.toString()
    }
    return when (reelBucketFor(day, today).key) {
        "today", "yesterday" -> record.raw.capturedTime to null
        "this-week", "last-week" -> IxDates.weekday(day) to record.raw.capturedTime
        else -> IxDates.short(day) to if (day.year != today.year) day.year.toString() else record.raw.capturedTime
    }
}

/** Why a search hit matched when the word is not in its title: where it was found and the words around it. */
internal data class MatchReason(val where: String, val snippet: String?)

internal fun queryTerms(query: String): List<String> =
    query.lowercase(Locale.ROOT).split(Regex("""[^\p{L}\p{N}]+""")).filter { it.length >= 3 }

internal fun matchReason(record: MemoryRecord, shown: EntryText, terms: List<String>, matched: MemoryFile? = null): MatchReason? {
    if (terms.isEmpty()) return null
    val visible = shown.title + " " + shown.sub.orEmpty()
    if (terms.any { visible.contains(it, ignoreCase = true) }) return null
    fun snippetIn(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val flat = text.replace(Regex("""\s+"""), " ")
        val at = terms.firstNotNullOfOrNull { term -> flat.indexOf(term, ignoreCase = true).takeIf { it >= 0 } } ?: return null
        val from = (at - 28).coerceAtLeast(0)
        val to = (at + 52).coerceAtMost(flat.length)
        return (if (from > 0) "…" else "") + flat.substring(from, to).trim() + (if (to < flat.length) "…" else "")
    }
    if (matched != null) {
        val name = matchedName(record, matched)
        snippetIn(matched.reading?.ocrText)?.let { return MatchReason("In $name", it) }
        snippetIn(matched.reading?.caption)?.let { return MatchReason("Kist on $name", it) }
    }
    snippetIn(record.derived.ocrText)?.let { found ->
        val where = when {
            record.mediaType == MediaType.RECEIPT -> "On the receipt"
            else -> "In the ${mediaNoun(record)}"
        }
        return MatchReason(where, found)
    }
    snippetIn(record.raw.text)?.let { return MatchReason("In your note", it) }
    snippetIn(record.derived.summary)?.let { return MatchReason("In Kist's summary", it) }
    val tag = record.derived.tags.firstOrNull { tag -> terms.any { tag.lowercase(Locale.ROOT).contains(it) } }
    if (tag != null) return MatchReason("Tag", tag)
    // Found by meaning only: there are no words to show, so the row says nothing rather than filler. Which of several
    // photos looks like the question is worth a line.
    return matched?.let { MatchReason("In ${matchedName(record, it)}", null) }
}

/** `photo 3`, counted as on the memory page, or `file 2`. */
private fun matchedName(record: MemoryRecord, matched: MemoryFile): String {
    val alike = record.files.filter { it.isImage == matched.isImage }
    val noun = if (matched.isImage) "photo" else "file"
    return if (alike.size == 1) "the $noun" else "$noun ${alike.indexOf(matched) + 1}"
}

/** [text] with every query term inverted (ink on page becomes page on ink), the catalogue's highlighter. */
@Composable
internal fun highlighted(text: String, terms: List<String>): AnnotatedString {
    val c = LocalIndexColors.current
    return remember(text, terms, c) {
        buildAnnotatedString {
            if (terms.isEmpty()) {
                append(text)
                return@buildAnnotatedString
            }
            // Matched in the text itself: a lowercased copy can be longer ("İ"), and its positions would not fit.
            var i = 0
            while (i < text.length) {
                val hit = terms.mapNotNull { term -> text.indexOf(term, i, ignoreCase = true).takeIf { it >= 0 }?.let { it to term.length } }
                    .minByOrNull { it.first }
                if (hit == null) {
                    append(text.substring(i))
                    break
                }
                append(text.substring(i, hit.first))
                withStyle(SpanStyle(background = c.active, color = c.onActive)) { append(text.substring(hit.first, hit.first + hit.second)) }
                i = hit.first + hit.second
            }
        }
    }
}

/** Heading of a day group: `Today` with the date beside it, over a thick rule. */
@Composable
internal fun DayHeading(title: String, trailing: String?) {
    val c = LocalIndexColors.current
    Column(Modifier.fillMaxWidth().background(c.bg).padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 7.dp), verticalAlignment = Alignment.Bottom) {
            Text(title, style = Ix.heavy(38f), color = c.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (trailing != null) Text(trailing, style = Ix.label.copy(letterSpacing = 0.sp, fontSize = 12.5.sp), color = c.ink2, modifier = Modifier.padding(bottom = 5.dp))
        }
        IxRule()
    }
}

/** The day heading once its day has scrolled under the top edge: one line, so the list keeps its room. */
@Composable
internal fun DayHeadingCompact(title: String, trailing: String?) {
    val c = LocalIndexColors.current
    Column(Modifier.fillMaxWidth().background(c.bg)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = Ix.heavy(17f, -0.02f), color = c.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (trailing != null) Text(trailing, style = Ix.label.copy(letterSpacing = 0.sp), color = c.ink3)
        }
        IxRule(thick = 1.dp)
    }
}

/**
 * One catalogue entry: the time column, title and second line, an optional reason it matched a search, a mono meta
 * line, and a square tile on the right for the one thing worth seeing (photo, total, date, list count, format).
 */
@Composable
internal fun EntryRow(
    record: MemoryRecord,
    mediaFile: File?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    ranked: Boolean = false,
    terms: List<String> = emptyList(),
    showType: Boolean = false,
    divider: Boolean = true,
    /** The photo or file of several that a search is about; [mediaFile] is then that photo. */
    matched: MemoryFile? = null,
    /** Between the time column and the text; a memory's page sets its rows on its own text column. */
    columnGap: Dp = 12.dp
) {
    val c = LocalIndexColors.current
    val event = remember(record) { entryEvent(record) }
    val amount = remember(record) { receiptTotal(record) ?: noteAmount(record) }
    val shown = remember(record) { rowText(record, event, amount) }
    val stamp = remember(record, ranked) { entryStamp(record, ranked) }
    val reason = remember(record, terms, matched) { if (ranked) matchReason(record, shown, terms, matched) else null }
    val meta = remember(record, showType, event) { entryMeta(record, showType, event) }
    val work = memoryWork(record, LocalMemoryWork.current)
    Column(modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp)) {
        if (divider) IxRule(thick = 1.dp, color = c.hair)
        Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 11.dp)) {
            Column(Modifier.width(44.dp).padding(top = 2.dp)) {
                Text(stamp.first, style = Ix.mono.copy(fontSize = 12.5.sp), color = c.ink2, maxLines = 1, softWrap = false)
                stamp.second?.let { Text(it, style = Ix.label.copy(letterSpacing = 0.sp), color = c.ink3, maxLines = 1) }
            }
            Column(Modifier.weight(1f).padding(start = columnGap, end = 12.dp)) {
                Text(
                    text = highlighted(shown.title, terms),
                    // A name is set heavy; a sentence is set as the sentence it is.
                    style = if (shown.plain) Ix.body.copy(fontSize = 15.5.sp, lineHeight = 21.sp) else Ix.title,
                    color = if (shown.reading) c.ink3 else c.ink,
                    maxLines = if (shown.plain) 3 else 2,
                    overflow = TextOverflow.Ellipsis
                )
                shown.sub?.let {
                    Text(highlighted(it, terms), style = Ix.body, color = c.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
                }
                if (reason != null) {
                    Row(Modifier.padding(top = 6.dp).height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                        Box(Modifier.width(3.dp).fillMaxHeight().background(c.rule))
                        Column(Modifier.padding(start = 9.dp)) {
                            IxLabel(reason.where)
                            if (reason.snippet != null) Text(highlighted(reason.snippet, terms), style = Ix.body.copy(fontSize = 14.sp, lineHeight = 19.sp), color = c.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                // The work is shown in one place: on the tile while a picture or file is first read, else here.
                val workLabel = work != null && !(work == MemoryWork.READING && record.raw.mediaRelPath != null)
                if (meta.isNotEmpty() || workLabel) {
                    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (workLabel && work != null) IxWorkingWord(workWords(work, record))
                        if (record.space.id != DefaultSpaces.Inbox.id) Box(Modifier.size(8.dp).background(spaceTone(record.space.colorHex)))
                        if (meta.isNotEmpty()) IxLabel(meta)
                    }
                }
            }
            // The day and its time are read in one place: the time sits under the date it belongs to.
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                EntryTile(record, mediaFile, event = event, amount = amount, matched = matched)
                val time = event?.start?.time
                if (time != null && amount == null && showsEventTile(record, event)) {
                    Text(time.toString(), style = Ix.mono.copy(fontSize = 12.5.sp), color = c.ink, maxLines = 1, modifier = Modifier.padding(top = 3.dp))
                }
            }
        }
    }
}

/** Whether the row's tile is the date tile: a photo keeps its picture unless it is a ticket. */
private fun showsEventTile(record: MemoryRecord, event: MemoryEvent?): Boolean =
    event != null && (record.mediaType == MediaType.TICKET || !(record.raw.mediaRelPath != null && record.raw.kind != MemoryKind.FILE))

/**
 * `HOME · DEN HAAG`, with the type in front on search hits (`RECEIPT · MONEY`). Inbox is where everything starts,
 * so it is not worth a word; a row with nothing else to say gets no meta line at all. What the tile already shows
 * (a list's count, a date) is not repeated here.
 */
internal fun entryMeta(record: MemoryRecord, showType: Boolean, event: MemoryEvent? = null): String {
    val parts = mutableListOf<String>()
    if (showType) parts += typeWord(record)
    val space = record.space.name.takeIf { record.space.id != DefaultSpaces.Inbox.id }
    if (space != null) parts += space
    // A Space and a place with the same name (Home, Home) say one thing; it is said once.
    PlaceLabels.display(record)?.takeIf { !it.equals(space, ignoreCase = true) }?.let { parts += it }
    // A time shows under the date tile; only a row whose tile is something else (a photo, a total) says it here.
    if (!showsEventTile(record, event) || (receiptTotal(record) ?: noteAmount(record)) != null) event?.start?.time?.let { parts += "at $it" }
    return parts.joinToString(" · ")
}

internal fun typeWord(record: MemoryRecord): String = when (record.mediaType) {
    null -> "Note"
    MediaType.PHOTO -> "Photo"
    MediaType.SCREENSHOT -> "Screenshot"
    MediaType.RECEIPT -> "Receipt"
    MediaType.TICKET -> "Ticket"
    MediaType.RECIPE -> "Recipe"
    MediaType.DOCUMENT -> "Document"
}

/** Total as the tile shows it: `EUR` over `20,50` with small cents. */
internal fun moneyParts(total: String): Triple<String, String, String?> {
    val trimmed = total.trim()
    val symbol = trimmed.takeWhile { !it.isDigit() && it != '-' }.trim()
    val number = trimmed.removePrefix(symbol).trim().replace(" ", "")
    val comma = number.lastIndexOf(',')
    val label = when (symbol) {
        "€", "" -> "EUR"
        "$" -> "USD"
        "£" -> "GBP"
        else -> symbol.uppercase(Locale.ROOT).take(3)
    }
    return if (comma > 0 && number.length - comma == 3) Triple(label, number.substring(0, comma), number.substring(comma)) else Triple(label, number, null)
}

/** How many files there are, or on a search hit which photo is shown: `3/5`, as on the memory page. */
private fun cornerText(record: MemoryRecord, matched: MemoryFile?): String {
    if (matched?.isImage != true) return record.files.size.toString()
    val photos = record.files.filter { it.isImage }
    return "${photos.indexOf(matched) + 1}/${photos.size}"
}

@Composable
internal fun EntryTile(
    record: MemoryRecord,
    mediaFile: File?,
    size: androidx.compose.ui.unit.Dp = 56.dp,
    event: MemoryEvent? = entryEvent(record),
    amount: String? = receiptTotal(record) ?: noteAmount(record),
    matched: MemoryFile? = null
) {
    val c = LocalIndexColors.current
    val isImage = record.raw.mediaRelPath != null && record.raw.kind != MemoryKind.FILE
    // Only the first read hides the picture; while the AI describes it the photo is already worth seeing.
    val reading = memoryWork(record, LocalMemoryWork.current) == MemoryWork.READING && record.raw.mediaRelPath != null
    val noteKind = remember(record.raw.text) { if (record.raw.kind == MemoryKind.FACT) noteKindOf(record.raw.text) else NoteKind.Plain }
    val showsEvent = showsEventTile(record, event)
    when {
        // An amount is a figure set against the right edge, as in a ledger; it needs no box.
        amount != null -> Box(Modifier.heightIn(min = 40.dp), contentAlignment = Alignment.TopEnd) {
            val (label, whole, cents) = moneyParts(amount)
            Column(horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(whole, style = Ix.heavy(21f, -0.03f), color = c.ink, maxLines = 1)
                    if (cents != null) Text(cents, style = Ix.heavy(12.5f, 0f), color = c.ink, modifier = Modifier.padding(top = 2.dp))
                }
                Text(label, style = Ix.label.copy(fontSize = 11.sp, letterSpacing = 0.4.sp), color = c.ink3)
            }
        }
        showsEvent && event != null -> {
            val date = event.start.date
            val today = KistClock.today()
            val upcoming = event.isUpcoming(today)
            Box(
                Modifier.size(size).background(c.bg).border(TILE_FRAME, if (upcoming) c.accent else c.line),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val top = when {
                        event.isDue -> "DUE"
                        date.year != today.year -> "${IxDates.month(date).uppercase(Locale.ENGLISH)} ’${date.year % 100}"
                        else -> IxDates.month(date).uppercase(Locale.ENGLISH)
                    }
                    Text(top, style = Ix.label.copy(fontSize = 10.5.sp, fontWeight = FontWeight(600), letterSpacing = 0.6.sp), color = if (upcoming) c.accentInk else c.ink3, maxLines = 1)
                    Text(date.dayOfMonth.toString(), style = Ix.heavy(24f, -0.03f), color = c.ink)
                }
            }
        }
        // A photo sits in the same frame as a date or a list, so the right edge reads as one column of tiles.
        isImage && mediaFile != null -> Box(Modifier.size(size).background(c.sunk).border(TILE_FRAME, c.line).padding(TILE_FRAME)) {
            LocalMemoryThumbnail(file = mediaFile, modifier = Modifier.fillMaxSize())
            if (reading) ReadingVeil()
            if (record.files.size > 1) CountCorner(cornerText(record, matched), Modifier.align(Alignment.BottomEnd))
        }
        record.raw.kind == MemoryKind.FILE -> TileBox(size, reading) {
            GlyphTile(IxGlyph.FILE, record.raw.mediaExtension?.uppercase(Locale.ROOT) ?: "FILE")
            if (record.files.size > 1) CountCorner(record.files.size.toString(), Modifier.align(Alignment.BottomEnd).padding(TILE_FRAME))
        }
        noteKind is NoteKind.Checklist -> TileBox(size, false) {
            // Boxes to tick give a score; a plain list (a recipe, a packing list) only has a length.
            if (hasTickBoxes(record.raw.text)) GlyphTile(IxGlyph.LIST, "${noteKind.done}/${noteKind.items}")
            else FigureTile(noteKind.items.toString(), "ITEMS")
        }
        noteKind is NoteKind.Link -> TileBox(size, false) { GlyphTile(IxGlyph.LINK, noteKind.site) }
        record.mediaType == MediaType.RECIPE -> TileBox(size, false) { GlyphTile(IxGlyph.POT, "RECIPE") }
        // A plain note needs no tile: its words are the entry.
        else -> Spacer(Modifier.width(0.dp))
    }
}

@Composable
private fun TileBox(size: androidx.compose.ui.unit.Dp, reading: Boolean, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    val c = LocalIndexColors.current
    Box(Modifier.size(size).background(c.bg).border(TILE_FRAME, c.line), contentAlignment = Alignment.Center) {
        content()
        if (reading) ReadingVeil()
    }
}

private val TILE_FRAME = IxStroke.tile
private val TICK_BOX = Regex("""^\s*(?:[-*•·+]|\d{1,2}[.)])\s+\[( |x|X)]""", RegexOption.MULTILINE)

internal fun hasTickBoxes(text: String): Boolean = TICK_BOX.containsMatchIn(text)

/** A number over a word, like the day on a date tile. */
@Composable
private fun FigureTile(figure: String, label: String) {
    val c = LocalIndexColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(figure, style = Ix.heavy(22f, -0.03f), color = c.ink)
        Text(label, style = Ix.label.copy(fontSize = 10.sp, fontWeight = FontWeight(600), letterSpacing = 0.5.sp), color = c.ink3, maxLines = 1)
    }
}

@Composable
internal fun GlyphTile(glyph: IxGlyph, label: String) {
    val c = LocalIndexColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        IxIcon(glyph, c.ink, 22.dp)
        if (label.isNotEmpty()) Text(label.take(8), style = Ix.label.copy(fontSize = 11.sp, fontWeight = FontWeight(600), letterSpacing = 0.3.sp), color = c.ink2, maxLines = 1)
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.ReadingVeil() {
    Box(Modifier.matchParentSize().background(Color(0xB30D0D0C)), contentAlignment = Alignment.Center) {
        IxWorkingWord("Reading", color = Color.White, style = Ix.label.copy(fontSize = 10.sp, fontWeight = FontWeight(600), letterSpacing = 0.3.sp))
    }
}

/** Name, dotted leader, number: one line of the Index. */
@Composable
internal fun LeaderRow(name: String, value: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalIndexColors.current
    Row(
        modifier
            .clickable(onClick = onClick)
            .height(40.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // The number is measured first, so a long name is cut short instead of pushing it off the line.
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(name, style = Ix.title.copy(fontSize = 15.5.sp), color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.weight(1f).height(20.dp).drawBehind { dottedLeader(c.ink3.copy(alpha = 0.6f)) })
        }
        if (value != null) Text(value, style = Ix.mono.copy(fontWeight = FontWeight(500), fontSize = 14.sp), color = c.ink)
    }
}

/** The name at poster size, with its orange full stop: the lock screen and the very first, empty page. */
@Composable
internal fun PosterWordmark(modifier: Modifier = Modifier, size: Float = 112f) {
    val c = LocalIndexColors.current
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        Text("Kist", style = Ix.heavy(size, -0.06f).copy(lineHeight = (size * 0.95f).sp), color = c.ink, maxLines = 1, softWrap = false)
        Box(Modifier.padding(start = (size * 0.06f).dp, bottom = (size * 0.2f).dp).size((size * 0.19f).dp).background(c.accent))
    }
}

/** Receipt totals added up per currency, largest first: what a list of receipts comes to, each purchase once. */
internal fun receiptSums(records: List<MemoryRecord>): List<Pair<String, Long>> {
    val sums = linkedMapOf<String, Long>()
    MemoryReceipts.distinct(records.flatMap(MemoryReceipts::of)).forEach { receipt ->
        val record = receipt.record
        val total = if (record.files.size < 2) receiptTotal(record) else receipt.text?.let { ReceiptFactExtractor.extract(it).totalAmount }
        val (label, whole, cents) = moneyParts(total ?: return@forEach)
        val units = whole.filter { it.isDigit() }.toLongOrNull() ?: return@forEach
        val part = cents?.filter { it.isDigit() }?.padEnd(2, '0')?.take(2)?.toLongOrNull() ?: 0L
        sums[label] = (sums[label] ?: 0L) + units * 100 + part
    }
    return sums.toList().sortedByDescending { it.second }
}
