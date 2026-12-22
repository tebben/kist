package io.github.tebben.kist.ui.index

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.window.DialogProperties
import io.github.tebben.kist.core.model.DateSuggestion
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.ui.MemoryChanges
import io.github.tebben.kist.core.model.MemoryEvent
import io.github.tebben.kist.ui.map.KistMap
import io.github.tebben.kist.ui.map.KistMapController
import io.github.tebben.kist.ui.map.MapBase
import io.github.tebben.kist.ui.map.MapContent
import io.github.tebben.kist.ui.map.MapPin
import androidx.compose.foundation.background
import androidx.compose.runtime.produceState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.activity.compose.BackHandler
import androidx.core.content.FileProvider
import io.github.tebben.kist.core.engine.EventResolver
import io.github.tebben.kist.core.model.EnrichmentStage
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.MemoryFile
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.core.model.VaultFilter
import io.github.tebben.kist.ui.components.MemoryText
import io.github.tebben.kist.ui.components.ThumbnailCache
import io.github.tebben.kist.ui.components.rememberTitleWithLinks
import java.io.File
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Counts shown on the Find page; `null` while they are still being read. */
internal data class IndexCounts(val bySpace: Map<Long, Int>, val byType: Map<VaultFilter, Int>, val upcoming: Int, val located: Int)

@Composable
internal fun NavRow(title: String, sub: String?, onClick: () -> Unit, divider: Boolean = true, value: String? = null) {
    val c = LocalIndexColors.current
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        if (divider) IxRule(thick = 1.dp, color = c.hair)
        Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, style = Ix.title, color = c.ink)
                if (sub != null) Text(sub, style = Ix.body.copy(fontSize = 13.5.sp, lineHeight = 18.sp), color = c.ink3)
            }
            if (value != null) Text(value, style = Ix.mono.copy(fontWeight = FontWeight(500)), color = c.ink)
            IxIcon(IxGlyph.FORWARD, c.ink, 16.dp)
        }
    }
}

/**
 * The name of a page, set large at the top. Pages keep their controls at the bottom ([PageFoot]), where a thumb
 * is; [back] and [onBack] are kept for callers and no longer draw a key up here.
 */
@Composable
internal fun PageHeader(@Suppress("UNUSED_PARAMETER") back: String, title: String, @Suppress("UNUSED_PARAMETER") onBack: () -> Unit, trailing: @Composable () -> Unit = {}) {
    val c = LocalIndexColors.current
    Row(Modifier.fillMaxWidth().background(c.bg).padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, style = Ix.heavy(44f, -0.045f), color = c.ink, modifier = Modifier.weight(1f), maxLines = 1)
        trailing()
    }
}

/** The bottom line of a page: Back on the left, then whatever the page offers. */
@Composable
internal fun PageFoot(back: String, onBack: () -> Unit, content: @Composable RowScope.() -> Unit = {}) {
    val c = LocalIndexColors.current
    Column(Modifier.fillMaxWidth().background(c.bg)) {
        IxRule(thick = 1.5.dp, color = c.line)
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IxKey(back, onBack, icon = IxGlyph.BACK, height = 46.dp)
            Box(Modifier.weight(1f))
            content()
        }
    }
}

/** `In 55 days`, `Tomorrow`, `Today`, or `12 days ago` for an event date. */
internal fun countdownWords(date: java.time.LocalDate, today: java.time.LocalDate = KistClock.today()): String {
    val days = ChronoUnit.DAYS.between(today, date)
    return when {
        days == 0L -> "Today"
        days == 1L -> "Tomorrow"
        days > 1 -> "In $days days"
        days == -1L -> "Yesterday"
        else -> "${-days} days ago"
    }
}

/** Everything the edit page can change, so the memory page's own signature stays readable. */
internal class MemoryEdits(
    /** The edit page's Save: every change at once, see [io.github.tebben.kist.ui.InspectorState.save]. */
    val onSave: (MemoryChanges) -> Unit,
    val dateSuggestions: List<DateSuggestion>
)

/**
 * A memory as a page you read top to bottom: the photo across the full width, a line that says what it is, the
 * one figure that matters set large (the day of an event, a receipt's total), your own words, the facts as a
 * two-column table, where it was saved on a map, then what Kist wrote about it, marked as Kist's. Every control
 * is on the bottom line.
 */
@Composable
internal fun MemoryPage(
    record: MemoryRecord,
    spaces: List<Space>,
    /** Where a file of the memory is on this phone, or `null` when it is gone. */
    resolveMediaFile: (String?) -> File?,
    remind: Boolean?,
    onBack: () -> Unit,
    /** The page of the bar this memory was opened from, and where a tap on a page goes. */
    page: BarPage,
    onSelectPage: (BarPage) -> Unit,
    onOpenMedia: (MemoryFile) -> Unit,
    edits: MemoryEdits,
    onSetRemind: (Boolean) -> Unit,
    onAddToCalendar: (EventDate) -> Unit,
    onShowOnMap: () -> Unit,
    onReindex: () -> Unit,
    onDelete: () -> Unit,
    onSplit: () -> Unit,
    reindexing: Boolean,
    mapBase: MapBase?,
    knownPlaces: List<KnownPlace>,
    modifier: Modifier = Modifier,
    aiWaitsForCharger: Boolean = false,
    /** Which photo was last seen in the full-screen viewer. */
    shownPhoto: Int = 0,
    links: MemoryLinks? = null
) {
    val c = LocalIndexColors.current
    val context = LocalContext.current
    val today = KistClock.today()
    val work = memoryWork(record, LocalMemoryWork.current)
    val event = remember(record) { EventResolver.resolve(record, today) }
    val shown = remember(record) { rowText(record, entryEvent(record, today), null) }
    val userNote = userNoteOf(record)
    val parts = remember(userNote) { userNote?.let(::noteParts) }
    val total = remember(record) { receiptTotal(record) }
    var editing by remember(record.raw.id) { mutableStateOf(false) }
    var linking by remember(record.raw.id) { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmSplit by remember { mutableStateOf(false) }
    var showText by remember(record.raw.id) { mutableStateOf(false) }
    val present = remember(record.files) { record.files.mapNotNull { file -> resolveMediaFile(file.relPath)?.let { file to it } } }
    val (photos, documents) = remember(present) { present.partition { it.first.isImage } }

    // Back leaves the edit page first; the memory itself stays open under it.
    if (editing) {
        MemoryEditPage(record, spaces, edits, resolveMediaFile, onClose = { editing = false }, modifier = modifier)
        return
    }

    BackHandler(enabled = linking) { linking = false }
    if (linking && links != null) {
        LinkPickerPage(record, links, onClose = { linking = false }, modifier = modifier)
        return
    }

    // The page swallows touches on its empty parts, so nothing under it (the bar's writing line) can be hit.
    Column(modifier.fillMaxSize().background(c.bg).clickable(interactionSource = null, indication = null) {}) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            val headline = when {
                parts?.title != null -> if (event != null && !shown.plain) shown.title else parts.title
                parts != null -> null
                shown.plain -> null
                else -> shown.title
            }
            // Short words of your own that make no title, and a receipt's shop, say what this is: they belong in the heading.
            val wordsInHead = parts != null && parts.title == null && userNote.orEmpty().length <= HEADING_WORDS_MAX
            val shop = if (record.mediaType == MediaType.RECEIPT && parts?.title != null && parts.body.isBlank()) shown.sub?.takeIf { it.isNotBlank() } else null
            BandHeading(
                word = record.space.name,
                fill = spaceTone(record.space.colorHex),
                onBandClick = { editing = true },
                bandClickLabel = "Change Space"
            ) {
                val c = LocalIndexColors.current
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    IxLabel(filesWord(record), color = c.ink, modifier = Modifier.weight(1f).clickable(onClickLabel = "Change type") { editing = true })
                    IxLabel(record.raw.code)
                }
                // Work under way is said once, under the heading, in the working word; the page fills in after.
                if (work != null) {
                    IxRule(Modifier.padding(horizontal = 16.dp))
                    if (!shown.reading) IxWorkingWord(workWords(work, record), Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp))
                } else {
                    IxRule(Modifier.padding(horizontal = 16.dp))
                    if (aiWaitsForCharger) {
                        IxLabel("Kist summarises it on the charger", modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp))
                    }
                }

                // The one figure that matters, set as large as the page allows.
                when {
                    event != null -> EventHero(event, today)
                    total != null -> TotalHero(total)
                }

                if (headline != null && shown.reading) {
                    // Nothing read yet: the headline is the working word, set large.
                    IxWorkingWord(
                        headline.removeSuffix("…"),
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp),
                        color = c.ink3,
                        style = Ix.heavy(34f, -0.035f).copy(lineHeight = 37.sp),
                        uppercase = false,
                        thick = 4.dp
                    )
                } else if (headline != null) {
                    Text(
                        if (links != null) rememberTitleWithLinks(headline, links.onOpenCode) else AnnotatedString(headline),
                        style = Ix.heavy(if (headline.length > 34) 28f else 34f, -0.035f).copy(lineHeight = if (headline.length > 34) 31.sp else 37.sp),
                        color = c.ink,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp)
                    )
                }
                if (shop != null) {
                    Text(shop, style = Ix.title.copy(fontSize = 17.sp), color = c.ink, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp))
                }
                if (wordsInHead) {
                    MemoryText(
                        text = userNote.orEmpty(),
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                        style = HeadingWords,
                        color = c.ink,
                        onMemoryClick = links?.onOpenCode
                    )
                }
                // Nothing from you yet: what Kist made of it, said to be Kist's.
                if (parts == null && shown.plain && !shown.reading) {
                    Text(shown.title, style = HeadingWords, color = c.ink, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp))
                    IxLabel("Described by Kist", modifier = Modifier.padding(start = 16.dp, top = 8.dp))
                }
                Box(Modifier.height(14.dp))
            }
            // The photo runs edge to edge, like a plate in a book, hung from its heading; files follow as strips.
            if (photos.isNotEmpty()) PhotoPlates(photos, shownPhoto, onOpenMedia)
            documents.forEachIndexed { index, (document, file) ->
                if (index > 0 || photos.isNotEmpty()) Box(Modifier.height(4.dp))
                FileStrip(document.name ?: "File", document.extension ?: "file", file, showsPage = present.size == 1) { onOpenMedia(document) }
            }
            // Your own words, as you wrote them.
            if (parts != null && !wordsInHead) {
                // When the date was lifted out of the title into the figure above, the rest of that line follows here.
                val lifted = shown.afterDate.takeIf { parts.title != null && event != null && !shown.plain }
                val body = if (parts.title != null) listOfNotNull(lifted, parts.body.ifBlank { null }).joinToString("\n") else userNote.orEmpty()
                if (body.isNotBlank()) {
                    val reading = Ix.reading.copy(fontSize = 18.sp, lineHeight = 27.sp)
                    // Empty lines left under the title stay, like those further down.
                    val left = with(LocalDensity.current) { reading.lineHeight.toDp() } * parts.blankLines
                    MemoryText(
                        text = body,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = if (headline != null) 10.dp + left else 14.dp),
                        style = reading,
                        color = c.ink,
                        onMemoryClick = links?.onOpenCode
                    )
                }
            }
            if (parts == null && !shown.reading) {
                Text(
                    "Give it your own title",
                    style = Ix.key.copy(textDecoration = TextDecoration.Underline),
                    color = c.ink2,
                    modifier = Modifier.padding(start = 6.dp, top = 2.dp).clickable(role = Role.Button) { editing = true }.padding(10.dp)
                )
            }
            record.derived.failure?.takeIf { it.stage == EnrichmentStage.INDEX }?.let { failure ->
                Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).fillMaxWidth().border(1.5.dp, c.accent).padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        IxLabel("Could not be read", color = c.accentInk)
                        Text(failure.reason, style = Ix.body.copy(fontSize = 14.sp), color = c.ink2)
                    }
                    IxKey(if (reindexing) "Reading…" else "Try again", onReindex, style = if (reindexing) IxKeyStyle.OFF else IxKeyStyle.OUTLINE, height = 40.dp)
                }
            }

            // What Kist read in it comes first: it is about the photo or file right above.
            val summary = record.derived.summary?.takeIf { it.isNotBlank() && it.trim() != shown.title.trim() && it.trim() != userNote?.trim() }
            if (summary != null) {
                Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp).height(IntrinsicSize.Min)) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(c.rule))
                    Column(Modifier.padding(start = 11.dp)) {
                        IxLabel("Summary by Kist", modifier = Modifier.padding(bottom = 3.dp))
                        Text(summary, style = Ix.body, color = c.ink2)
                    }
                }
            }
            val readText = record.derived.ocrText?.takeIf { it.isNotBlank() }
            if (readText != null) {
                Column(Modifier.padding(horizontal = 16.dp).padding(top = 10.dp)) {
                    NavRow("Text in the ${mediaNoun(record)}", if (showText) "Tap to hide" else null, { showText = !showText }, divider = false)
                    if (showText) {
                        Text(readText.take(6_000), style = Ix.mono.copy(fontWeight = FontWeight(400), fontSize = 12.5.sp, lineHeight = 18.sp), color = c.ink2, modifier = Modifier.padding(bottom = 10.dp))
                    }
                }
            }
            // The facts as a two-column table: a small label over each value.
            val place = PlaceLabels.display(record)
            val saved = (IxDates.parse(record.raw.capturedDate)?.let(IxDates::full) ?: record.raw.capturedDate) + " · ${record.raw.capturedTime}" + if (record.raw.isRedated) " (moved)" else ""
            val facts = buildList {
                event?.venue?.let { add(Fact("Venue", it)) }
                add(Fact("Saved", saved) { editing = true })
                if (place != null) add(Fact("Saved at", place, if (record.location != null) onShowOnMap else null))
            }
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp)) {
                IxRule(thick = 1.5.dp, color = c.line)
                facts.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                        pair.forEachIndexed { index, fact ->
                            if (index > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(c.hair))
                            FactCell(fact, Modifier.weight(1f).padding(start = if (index > 0) 12.dp else 0.dp))
                        }
                        if (pair.size == 1 && facts.size > 1) Box(Modifier.weight(1f))
                    }
                    IxRule(thick = 1.dp, color = c.hair)
                }
                if (record.derived.tags.isNotEmpty()) {
                    Text(
                        record.derived.tags.joinToString("  "),
                        style = Ix.mono.copy(fontWeight = FontWeight(500), fontSize = 12.5.sp, lineHeight = 19.sp),
                        color = c.ink2,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                }
            }
            if (record.location != null && mapBase != null) {
                IndexMiniMap(record, mapBase, knownPlaces, onShowOnMap, Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp))
            }
            if (links != null) LinkedSection(links, onAdd = { linking = true })
        }
        val upcoming = event?.takeIf { it.isUpcoming(today) }
        MemoryFoot(
            onBack = onBack,
            action = when {
                upcoming == null -> null
                remind == null -> "Add to calendar"
                remind -> "Reminder on"
                else -> "Remind me"
            },
            onAction = { if (remind == null) upcoming?.let { onAddToCalendar(it.start) } else onSetRemind(!remind) },
            onEdit = { editing = true },
            onMore = { menu = true },
            page = page,
            onSelectPage = onSelectPage
        )
    }

    if (menu) {
        val options = buildList {
            add("Share")
            if (event != null) add("Add to calendar")
            if (record.location != null) add("Show on map")
            add(if (reindexing) "Reading again…" else "Read again")
            if (record.files.size > 1) add(SPLIT)
            add("Delete")
        }
        ChoiceDialog(record.raw.code, options, selected = -1, onDismiss = { menu = false }) { index ->
            menu = false
            when (options[index]) {
                "Share" -> shareMemory(context, record, resolveMediaFile(record.raw.mediaRelPath))
                "Add to calendar" -> event?.let { onAddToCalendar(it.start) }
                "Show on map" -> onShowOnMap()
                "Read again" -> onReindex()
                SPLIT -> confirmSplit = true
                "Delete" -> confirmDelete = true
            }
        }
    }
    if (confirmSplit) {
        val count = record.files.size
        IxDialog(onDismiss = { confirmSplit = false }) {
            Text("Split into $count memories?", style = Ix.heavy(26f, -0.03f), color = c.ink)
            Text("Each photo or file becomes its own memory, with its own time and place. Your words and links stay with the first one.", style = Ix.body, color = c.ink2, modifier = Modifier.padding(top = 8.dp, bottom = 16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IxKey("Keep together", { confirmSplit = false }, Modifier.weight(1f))
                IxKey("Split", { confirmSplit = false; onSplit() }, Modifier.weight(1f), style = IxKeyStyle.FILLED)
            }
        }
    }
    if (confirmDelete) {
        IxDialog(onDismiss = { confirmDelete = false }) {
            Text("Delete this memory?", style = Ix.heavy(26f, -0.03f), color = c.ink)
            Text("It is removed from this phone, with ${if (record.files.size > 1) "all its ${mediaNoun(record)}" else "its photo or file"}. This cannot be undone.", style = Ix.body, color = c.ink2, modifier = Modifier.padding(top = 8.dp, bottom = 16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IxKey("Keep", { confirmDelete = false }, Modifier.weight(1f))
                IxKey("Delete", { confirmDelete = false; onDelete() }, Modifier.weight(1f), icon = IxGlyph.TRASH, style = IxKeyStyle.FILLED)
            }
        }
    }
}

private const val SPLIT = "Split into separate memories"

/** The longest note without a title that is set in the heading; a longer one is reading text under it. */
private const val HEADING_WORDS_MAX = 160

private val HeadingWords = Ix.title.copy(fontSize = 19.sp, lineHeight = 25.sp)

/**
 * A kept file, hung from the heading: its kind in the column of the Space band, its name beside it. Under a PDF
 * stands the top of its first page, so a ticket can show its code without being opened; beside other files
 * ([showsPage] off) it stays one line.
 */
@Composable
internal fun FileStrip(name: String, extension: String, file: File, showsPage: Boolean = true, onOpen: () -> Unit) {
    val c = LocalIndexColors.current
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Open file", onClick = onOpen)) {
        Row(Modifier.fillMaxWidth().height(64.dp).background(c.sunk), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(BAND_WIDTH).fillMaxHeight().background(c.plainBand), contentAlignment = Alignment.Center) {
                Text(extension.uppercase().take(4), style = Ix.heavy(18f / LocalDensity.current.fontScale, -0.03f), color = inkOn(c.plainBand), maxLines = 1, softWrap = false)
            }
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Text(name.removeSuffix(".$extension"), style = Ix.title, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                IxLabel("Tap to open")
            }
            IxIcon(IxGlyph.FORWARD, c.ink, 16.dp, Modifier.padding(horizontal = 16.dp))
        }
        if (showsPage && extension.equals("pdf", ignoreCase = true)) PdfPage(file)
    }
}

/** The top of a PDF's first page. Its room is kept while it is drawn, and given back when it cannot be. */
@Composable
private fun PdfPage(file: File) {
    val c = LocalIndexColors.current
    var failed by remember(file) { mutableStateOf(false) }
    val drawn by produceState(ThumbnailCache.get(ThumbnailCache.pdfPageKey(file)), file) {
        value = ThumbnailCache.loadPdfPage(file)
        failed = value == null
    }
    if (failed) return
    val page = drawn
    BoxWithConstraints(Modifier.fillMaxWidth().background(c.sunk)) {
        if (page == null) Box(Modifier.height(PDF_PAGE_HEIGHT)) else Image(
            bitmap = page,
            contentDescription = "First page",
            modifier = Modifier.fillMaxWidth().height(minOf(PDF_PAGE_HEIGHT, maxWidth * page.height / page.width)),
            alignment = Alignment.TopCenter,
            contentScale = ContentScale.FillWidth
        )
    }
    IxRule(thick = 1.dp, color = c.hair)
}

private val PDF_PAGE_HEIGHT = 300.dp

/**
 * The foot of a memory: what you can do with it stands where the writing line stands on Save, and under it the
 * bar's pages stay where they always are.
 */
@Composable
private fun MemoryFoot(onBack: () -> Unit, action: String?, onAction: () -> Unit, onEdit: () -> Unit, onMore: () -> Unit, page: BarPage, onSelectPage: (BarPage) -> Unit) {
    val c = LocalIndexColors.current
    Column(Modifier.fillMaxWidth().background(c.bg)) {
        IxRule()
        Row(Modifier.fillMaxWidth().height(56.dp).padding(end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.fillMaxHeight().clickable(role = Role.Button, onClick = onBack).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IxIcon(IxGlyph.BACK, c.ink, 18.dp)
                Text("Back", style = Ix.title, color = c.ink, maxLines = 1)
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                if (action != null) {
                    Box(Modifier.fillMaxHeight().clickable(role = Role.Button, onClick = onAction).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                        Text(action, style = Ix.title, color = c.accentInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            FootTool(IxGlyph.EDIT, "Edit", onEdit)
            FootTool(IxGlyph.MORE, "More", onMore)
        }
        IxRule(Modifier.padding(horizontal = 16.dp), thick = 1.dp, color = c.hair)
        BarPages(page, onSelectPage)
    }
}

@Composable
private fun FootTool(icon: IxGlyph, description: String, onClick: () -> Unit) {
    Box(
        Modifier.width(44.dp).fillMaxHeight().clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) { IxIcon(icon, LocalIndexColors.current.ink, 22.dp) }
}

/** The day of an event as the page's figure: `22` beside `DEC 2026 · TUE`, the time, and how far away it is. */
@Composable
private fun EventHero(event: MemoryEvent, today: java.time.LocalDate) {
    val c = LocalIndexColors.current
    val date = event.start.date
    val upcoming = event.isUpcoming(today)
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(date.dayOfMonth.toString(), style = Ix.heavy(88f, -0.06f).copy(lineHeight = 88.sp), color = c.ink)
        Column(Modifier.padding(bottom = 12.dp)) {
            IxLabel(if (event.isDue) "Due" else IxDates.weekday(date), color = if (upcoming) c.accentInk else c.ink3)
            Text("${IxDates.month(date)} ${date.year}", style = Ix.heavy(22f, -0.03f), color = c.ink)
            val line = listOfNotNull(event.start.time?.toString(), event.endDate?.let { "until ${IxDates.short(it)}" }, countdownWords(date, today)).joinToString(" · ")
            Text(line, style = Ix.title.copy(fontSize = 15.sp), color = if (upcoming) c.accentInk else c.ink3)
        }
    }
}

/** A receipt's total as the page's figure. */
@Composable
private fun TotalHero(total: String) {
    val c = LocalIndexColors.current
    val (label, whole, cents) = moneyParts(total)
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp), verticalAlignment = Alignment.Top) {
        Text(whole, style = Ix.heavy(88f, -0.06f).copy(lineHeight = 88.sp), color = c.ink, maxLines = 1)
        Column(Modifier.padding(start = 3.dp, top = 12.dp)) {
            if (cents != null) Text(cents, style = Ix.heavy(34f, -0.03f), color = c.ink)
            IxLabel(label)
        }
    }
}

private class Fact(val label: String, val value: String, val onClick: (() -> Unit)? = null)

@Composable
private fun FactCell(fact: Fact, modifier: Modifier = Modifier) {
    val c = LocalIndexColors.current
    Row(
        (if (fact.onClick != null) Modifier.clickable(onClick = fact.onClick) else Modifier).then(modifier).heightIn(min = 58.dp).padding(top = 9.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            IxLabel(fact.label)
            Text(fact.value, style = Ix.title.copy(fontSize = 15.5.sp, lineHeight = 20.sp), color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
        if (fact.onClick != null) IxIcon(IxGlyph.FORWARD, c.ink3, 12.dp, Modifier.padding(end = 8.dp))
    }
}

/** Where it was saved: a still map with its pin in a square frame. Tap opens the full map on that spot. */
@Composable
private fun IndexMiniMap(record: MemoryRecord, base: MapBase, knownPlaces: List<KnownPlace>, onShowOnMap: () -> Unit, modifier: Modifier = Modifier) {
    val location = record.location ?: return
    val c = LocalIndexColors.current
    val controller = remember(record.raw.id) { KistMapController() }
    Column(modifier) {
        Box(Modifier.fillMaxWidth().height(110.dp).border(1.5.dp, c.line).padding(1.5.dp)) {
            KistMap(
                content = MapContent(
                    pins = listOf(MapPin(record.raw.id, location.latitude, location.longitude)),
                    selectedIds = setOf(record.raw.id),
                    zones = knownPlaces
                ),
                base = base,
                controller = controller,
                modifier = Modifier.fillMaxSize(),
                interactive = false,
                initialCenter = location.latitude to location.longitude,
                initialZoom = 14.5
            )
            // The whole map is one button.
            Box(Modifier.fillMaxSize().semantics { contentDescription = "Show on the map" }.clickable(onClick = onShowOnMap))
        }
    }
}

/**
 * A sheet that rises from the bottom edge, where the keys that opened it are: the page colour under a heavy rule,
 * square, as wide as the screen.
 */
@Composable
internal fun IxDialog(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val c = LocalIndexColors.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var shown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { shown = true }
        Box(
            Modifier.fillMaxSize().clickable(interactionSource = null, indication = null, onClick = onDismiss),
            contentAlignment = Alignment.BottomCenter
        ) {
            AnimatedVisibility(shown, enter = slideInVertically(IxMotion.page()) { it }) {
                CompositionLocalProvider(LocalIndication provides IxIndication(c.ink.copy(alpha = 0.10f))) {
                    Column(Modifier.fillMaxWidth().background(c.bg).clickable(interactionSource = null, indication = null) {}) {
                        IxRule(thick = c.ruleThick + 1.dp)
                        Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 18.dp)) { content() }
                    }
                }
            }
        }
    }
}

/** Asked once, after the first note or camera photo: may Kist keep where it was saved? */
@Composable
internal fun IndexLocationPrompt(onAllow: () -> Unit, onNotNow: () -> Unit) {
    val c = LocalIndexColors.current
    IxDialog(onDismiss = onNotNow) {
        Text("Save where you are?", style = Ix.heavy(26f, -0.03f), color = c.ink)
        Text(
            "Kist can remember where you were when you save a note or take a photo, so you can ask \"where did I park\" later. The location stays on this phone. You can turn it off any time in Settings, under Places.",
            style = Ix.body,
            color = c.ink2,
            modifier = Modifier.padding(top = 8.dp, bottom = 16.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IxKey("Not now", onNotNow, Modifier.weight(1f))
            IxKey("Allow", onAllow, Modifier.weight(1f), style = IxKeyStyle.PRIMARY)
        }
    }
}

@Composable
internal fun ChoiceDialog(title: String, options: List<String>, selected: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val c = LocalIndexColors.current
    IxDialog(onDismiss) {
        IxLabel(title, modifier = Modifier.padding(bottom = 6.dp))
        IxRule()
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            options.forEachIndexed { index, option ->
                Column(Modifier.fillMaxWidth().clickable { onPick(index) }) {
                    if (index > 0) IxRule(thick = 1.dp, color = c.hair)
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (index == selected) {
                            Text(option, style = Ix.title, color = c.onActive, modifier = Modifier.background(c.active).padding(horizontal = 6.dp, vertical = 2.dp))
                        } else {
                            Text(option, style = Ix.title, color = c.ink)
                        }
                    }
                }
            }
        }
    }
}

/** Shares the note text, with all its photos and files, through Android's share sheet. */
internal fun shareMemory(context: Context, record: MemoryRecord, mediaFile: File?) {
    val text = userNoteOf(record) ?: record.derived.summary.orEmpty()
    val files = if (record.files.size < 2) listOfNotNull(mediaFile) else record.files.map { File(context.filesDir, it.relPath) }.filter { it.isFile }
    val uris = files.map { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it) }
    val intent = Intent(if (uris.size > 1) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND)
    if (uris.isEmpty()) {
        intent.type = "text/plain"
        intent.putExtra(Intent.EXTRA_TEXT, text)
    } else {
        intent.type = sharedType(files)
        if (uris.size > 1) intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris)) else intent.putExtra(Intent.EXTRA_STREAM, uris.first())
        // The share sheet hands on read access to what the clip lists.
        intent.clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (text.isNotBlank()) intent.putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** The one type of [files], any picture type for different pictures, or any type for a mix of pictures and files. */
internal fun sharedType(files: List<File>): String {
    val types = files.map { mimeTypeOf(it) }.distinct()
    return when {
        types.size == 1 -> types.single()
        types.all { it.startsWith("image/") } -> "image/*"
        else -> "*/*"
    }
}

private fun mimeTypeOf(file: File): String = when (file.extension.lowercase(Locale.ROOT)) {
    "pdf" -> "application/pdf"
    "txt" -> "text/plain"
    "md" -> "text/markdown"
    "png" -> "image/png"
    "webp" -> "image/webp"
    "gif" -> "image/gif"
    "heic" -> "image/heic"
    "avif" -> "image/avif"
    else -> "image/jpeg"
}
