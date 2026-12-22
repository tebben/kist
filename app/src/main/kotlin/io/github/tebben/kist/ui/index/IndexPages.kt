package io.github.tebben.kist.ui.index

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
import androidx.compose.ui.graphics.Color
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
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.core.model.VaultFilter
import io.github.tebben.kist.ui.components.LocalMemoryThumbnail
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
    mediaFile: File?,
    remind: Boolean?,
    onBack: () -> Unit,
    onOpenMedia: () -> Unit,
    edits: MemoryEdits,
    onSetRemind: (Boolean) -> Unit,
    onAddToCalendar: (EventDate) -> Unit,
    onShowOnMap: () -> Unit,
    onReindex: () -> Unit,
    onDelete: () -> Unit,
    reindexing: Boolean,
    mapBase: MapBase?,
    knownPlaces: List<KnownPlace>,
    modifier: Modifier = Modifier,
    aiWaitsForCharger: Boolean = false,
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
    var showText by remember(record.raw.id) { mutableStateOf(false) }
    val isImage = mediaFile != null && record.raw.kind != MemoryKind.FILE

    // Back leaves the edit page first; the memory itself stays open under it.
    BackHandler(enabled = editing) { editing = false }
    if (editing) {
        MemoryEditPage(record, spaces, edits, onClose = { editing = false }, modifier = modifier)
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
            val media: @Composable () -> Unit = {
            if (isImage) {
                // The photo runs edge to edge, like a plate in a book; the line under it is its caption.
                Box(Modifier.fillMaxWidth().height(300.dp).background(c.sunk).clickable(onClickLabel = "View photo", onClick = onOpenMedia)) {
                    LocalMemoryThumbnail(file = mediaFile!!, modifier = Modifier.fillMaxSize(), maxSidePx = ThumbnailCache.INSPECTOR_MAX_SIDE_PX, contentScale = ContentScale.Crop)
                }
            } else if (mediaFile != null && Mock.finish) {
                // A file is a strip hung from the heading: its kind stands in the column of the Space band.
                Row(Modifier.fillMaxWidth().height(64.dp).background(c.sunk).clickable(onClickLabel = "Open file", onClick = onOpenMedia), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(60.dp).fillMaxHeight().background(c.plainBand), contentAlignment = Alignment.Center) {
                        Text((record.raw.mediaExtension ?: "file").uppercase(), style = Ix.heavy(18f, -0.03f), color = Color(0xFFF2F1EA))
                    }
                    Column(Modifier.weight(1f).padding(start = 16.dp)) {
                        Text(record.raw.mediaName?.substringBeforeLast('.') ?: "File", style = Ix.title, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        IxLabel("Tap to open")
                    }
                    IxIcon(IxGlyph.FORWARD, c.ink, 16.dp, Modifier.padding(horizontal = 16.dp))
                }
                // The top of its first page, shown like a photo.
                Mock.pdfPage?.takeIf { record.raw.mediaExtension.equals("pdf", ignoreCase = true) }?.let { page ->
                    Box(Modifier.fillMaxWidth().height(300.dp).background(c.sunk).clickable(onClickLabel = "Open file", onClick = onOpenMedia)) {
                        androidx.compose.foundation.Image(page, "First page", Modifier.fillMaxSize(), alignment = Alignment.TopCenter, contentScale = ContentScale.Crop)
                    }
                    IxRule(thick = 1.dp, color = c.hair)
                }
            } else if (mediaFile != null) {
                Row(
                    Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp).fillMaxWidth().border(1.5.dp, c.line).clickable(onClickLabel = "Open file", onClick = onOpenMedia).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    IxIcon(IxGlyph.FILE, c.ink, 26.dp)
                    Column(Modifier.weight(1f)) {
                        Text(record.raw.mediaName ?: "File", style = Ix.title, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        IxLabel((record.raw.mediaExtension ?: "file") + " · tap to open")
                    }
                    IxIcon(IxGlyph.FORWARD, c.ink, 16.dp)
                }
            }
            }
            val headFirst = Mock.scheme == MockScheme.MIX_A
            if (!headFirst) media()
            val headline = when {
                parts?.title != null -> if (event != null && !shown.plain) shown.title else parts.title
                parts != null -> null
                shown.plain -> null
                else -> shown.title
            }
            // Short words of your own without a title, and a receipt's shop, belong in the heading.
            val wordsInHead = Mock.finish && parts != null && parts.title == null && userNote.orEmpty().length <= 160
            val shopInHead = if (Mock.finish && record.mediaType == MediaType.RECEIPT && parts?.title != null && parts.body.isBlank()) shown.sub?.takeIf { it.isNotBlank() } else null
            val head: @Composable () -> Unit = {
                val c = LocalIndexColors.current
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                if (!Mock.mix) Box(Modifier.size(10.dp).background(if (c.blocks != null || Mock.scheme == MockScheme.SPACES) c.ink else Color(record.space.colorHex)))
                IxLabel(if (Mock.spines) typeWord(record) else "${record.space.name} · ${typeWord(record)}", color = c.ink, modifier = Modifier.weight(1f))
                IxLabel(if (isImage && !Mock.spines) "${record.raw.code} · tap photo to enlarge" else record.raw.code)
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
                if (shopInHead != null) Text(shopInHead, style = Ix.title.copy(fontSize = 17.sp), color = c.ink, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp))
                if (wordsInHead) Text(userNote.orEmpty(), style = Ix.title.copy(fontSize = 19.sp, lineHeight = 25.sp), color = c.ink, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp))
                if (headFirst && parts == null && shown.plain && !shown.reading) {
                    Text(shown.title, style = Ix.title.copy(fontSize = 19.sp, lineHeight = 25.sp), color = c.ink, maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp))
                    IxLabel("Described by Kist", modifier = Modifier.padding(start = 16.dp, top = 8.dp))
                }
            }
            val blocks = c.blocks
            if (Mock.spines) {
                Spine(c.tones.space(record.space.colorHex), { SpineWord(record.space.name, it, 34f) }, Modifier.padding(top = if (mediaFile != null && !isImage && !headFirst) 14.dp else 0.dp)) {
                    if (Mock.mix) head() else CompositionLocalProvider(LocalIndexColors provides c.copy(hair = Color.Transparent)) { head() }
                    Box(Modifier.height(14.dp))
                }
            } else if (blocks != null || Mock.scheme == MockScheme.SPACES) OnBlock(if (Mock.scheme == MockScheme.INK) blocks!!.blue else c.tones.space(record.space.colorHex), Modifier.padding(top = if (mediaFile != null && !isImage && !headFirst) 14.dp else 0.dp), hairlines = false) { head(); Box(Modifier.height(if (headline != null) 18.dp else 6.dp)) } else head()
            if (headFirst) media()
            when {
                // Your own words, as you wrote them.
                parts != null -> {
                    // When the date was lifted out of the title into the figure above, the rest of that line follows here.
                    val lifted = if (parts.title != null && ((event != null && !shown.plain) || record.mediaType == MediaType.RECEIPT)) shown.sub.orEmpty() else ""
                    val body = if (parts.title != null) parts.body.ifBlank { lifted } else userNote.orEmpty()
                    if (body.isNotBlank() && !wordsInHead && shopInHead == null) {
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
                // Nothing from you yet: what Kist made of it, said to be Kist's, with a way to name it yourself.
                shown.plain && headFirst -> {}
                shown.plain -> {
                    IxLabel("Described by Kist", modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp))
                    Text(shown.title, style = Ix.reading.copy(fontSize = 18.sp, lineHeight = 27.sp), color = c.ink, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp))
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

            val factsPart: @Composable () -> Unit = {
            // The facts as a two-column table: a small label over each value.
            val place = PlaceLabels.display(record)
            val saved = (IxDates.parse(record.raw.capturedDate)?.let(IxDates::full) ?: record.raw.capturedDate) + " · ${record.raw.capturedTime}" + if (record.raw.isRedated) " (moved)" else ""
            val facts = buildList {
                event?.venue?.let { add(Fact("Venue", it)) }
                add(Fact("Saved", saved) { editing = true })
                if (place != null) add(Fact("Saved at", place, if (record.location != null) onShowOnMap else null))
                if (!Mock.finish) {
                    add(Fact("Type", typeWord(record)) { editing = true })
                    add(Fact("Space", record.space.name) { editing = true })
                }
            }
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp)) {
                IxRule(thick = 1.5.dp, color = c.line)
                facts.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                        pair.forEachIndexed { index, fact ->
                            if (index > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(c.hair))
                            FactCell(fact, Modifier.weight(1f).padding(start = if (index > 0) 12.dp else 0.dp))
                        }
                        if (pair.size == 1) Box(Modifier.weight(1f))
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
                IndexMiniMap(record, mapBase, knownPlaces, place, onShowOnMap, Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp))
            }
            }
            val kistPart: @Composable () -> Unit = {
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
                    NavRow(if (record.raw.kind == MemoryKind.FILE) "Text in the file" else "Text in the photo", if (showText) "Tap to hide" else null, { showText = !showText }, divider = false)
                    if (showText) {
                        Text(readText.take(6_000), style = Ix.mono.copy(fontWeight = FontWeight(400), fontSize = 12.5.sp, lineHeight = 18.sp), color = c.ink2, modifier = Modifier.padding(bottom = 10.dp))
                    }
                }
            }
            }
            if (Mock.finish) { kistPart(); factsPart() } else { factsPart(); kistPart() }
            if (links != null) LinkedSection(links, onAdd = { linking = true })
        }
        val upcoming = event?.takeIf { it.isUpcoming(today) }
        if (Mock.finish) Column(Modifier.fillMaxWidth().background(c.bg)) {
            IxRule(thick = 1.5.dp, color = c.line)
            // What this memory offers stands where the writing line stands on Save; the bar of pages stays under it.
            Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 16.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.fillMaxHeight().clickable(role = Role.Button, onClick = onBack), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IxIcon(IxGlyph.BACK, c.ink, 18.dp)
                    Text("Back", style = Ix.title, color = c.ink)
                }
                Box(Modifier.weight(1f))
                if (upcoming != null) {
                    val label = if (remind == null) "Add to calendar" else if (remind) "Reminder on" else "Remind me"
                    Text(label, style = Ix.title, color = c.accentInk, modifier = Modifier.clickable(role = Role.Button) { if (remind == null) onAddToCalendar(upcoming.start) else onSetRemind(!remind) }.padding(horizontal = 10.dp, vertical = 14.dp))
                }
                Box(Modifier.size(44.dp).clickable(onClickLabel = "Edit") { editing = true }, contentAlignment = Alignment.Center) { IxIcon(IxGlyph.EDIT, c.ink, 22.dp) }
                Box(Modifier.size(44.dp).clickable(onClickLabel = "More") { menu = true }, contentAlignment = Alignment.Center) { IxIcon(IxGlyph.MORE, c.ink, 22.dp) }
            }
            IxRule(Modifier.padding(horizontal = 16.dp), thick = 1.dp, color = c.hair)
            BarPages(BarPage.SAVE) {}
        } else PageFoot("Back", onBack) {
            when {
                upcoming != null && remind != null ->
                    IxKey(if (remind) "Reminder on" else "Remind me", { onSetRemind(!remind) }, icon = if (remind) IxGlyph.CHECK else IxGlyph.BELL, style = if (remind) IxKeyStyle.FILLED else IxKeyStyle.PRIMARY)
                upcoming != null ->
                    IxKey("Calendar", { onAddToCalendar(upcoming.start) }, icon = IxGlyph.CALENDAR, style = IxKeyStyle.PRIMARY)
            }
            IxKey("Edit", { editing = true }, icon = IxGlyph.EDIT)
            IxKey(null, { menu = true }, Modifier.width(46.dp), icon = IxGlyph.MORE, description = "More")
        }
    }

    if (menu) {
        val options = buildList {
            add("Share")
            if (event != null) add("Add to calendar")
            if (record.location != null) add("Show on map")
            add(if (reindexing) "Reading again…" else "Read again")
            add("Delete")
        }
        ChoiceDialog(record.raw.code, options, selected = -1, onDismiss = { menu = false }) { index ->
            menu = false
            when (options[index]) {
                "Share" -> shareMemory(context, record, mediaFile)
                "Add to calendar" -> event?.let { onAddToCalendar(it.start) }
                "Show on map" -> onShowOnMap()
                "Read again" -> onReindex()
                "Delete" -> confirmDelete = true
            }
        }
    }
    if (confirmDelete) {
        IxDialog(onDismiss = { confirmDelete = false }) {
            Text("Delete this memory?", style = Ix.heavy(26f, -0.03f), color = c.ink)
            Text("It is removed from this phone, with its photo or file. This cannot be undone.", style = Ix.body, color = c.ink2, modifier = Modifier.padding(top = 8.dp, bottom = 16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IxKey("Keep", { confirmDelete = false }, Modifier.weight(1f))
                IxKey("Delete", { confirmDelete = false; onDelete() }, Modifier.weight(1f), icon = IxGlyph.TRASH, style = IxKeyStyle.FILLED)
            }
        }
    }
}

/** The day of an event as the page's figure: `22` beside `DEC 2026 · TUE`, the time, and how far away it is. */
@Composable
private fun EventHero(event: MemoryEvent, today: java.time.LocalDate) {
    val c = LocalIndexColors.current
    val date = event.start.date
    val upcoming = event.isUpcoming(today)
    if (Mock.scheme == MockScheme.TYPE) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 6.dp)) {
            FitText(date.dayOfMonth.toString(), 230f)
            Text("${IxDates.weekday(date)} ${IxDates.month(date)} ${date.year}", style = Ix.heavy(38f, -0.045f), color = c.ink)
            Text(listOfNotNull(event.start.time?.toString(), countdownWords(date, today)).joinToString(" · "), style = Ix.heavy(26f, -0.03f), color = if (upcoming) c.accentInk else c.ink3, modifier = Modifier.padding(bottom = 8.dp))
            IxRule(thick = 8.dp, color = c.ink)
        }
        return
    }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(date.dayOfMonth.toString(), style = Ix.heavy(88f, -0.06f).copy(lineHeight = 88.sp), color = c.ink)
        Column(Modifier.padding(bottom = 12.dp)) {
            IxLabel(if (event.isDue) "Due" else IxDates.weekday(date), color = if (upcoming) c.accentInk else c.ink3)
            Text("${IxDates.month(date)} ${date.year}", style = Ix.heavy(22f, -0.03f), color = c.ink)
            val line = listOfNotNull(event.start.time?.toString(), event.endDate?.let { "until ${IxDates.short(it)}" }, countdownWords(date, today)).joinToString(" · ")
            Text(line, style = Ix.title.copy(fontSize = 15.sp), color = if (upcoming) c.accentInk else c.ink3)
        }
    }
    IxRule(Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp), thick = 1.dp, color = c.hair)
}

/** A receipt's total as the page's figure. */
@Composable
private fun TotalHero(total: String) {
    val c = LocalIndexColors.current
    val (label, whole, cents) = moneyParts(total)
    if (Mock.scheme == MockScheme.TYPE) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 6.dp)) {
            FitText(whole + cents.orEmpty(), 230f)
            IxLabel(label, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
            IxRule(thick = 8.dp, color = c.ink)
        }
        return
    }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp), verticalAlignment = Alignment.Top) {
        Text(whole, style = Ix.heavy(88f, -0.06f).copy(lineHeight = 88.sp), color = c.ink, maxLines = 1)
        Column(Modifier.padding(start = 3.dp, top = 12.dp)) {
            if (cents != null) Text(cents, style = Ix.heavy(34f, -0.03f), color = c.ink)
            IxLabel(label)
        }
    }
    IxRule(Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp), thick = 1.dp, color = c.hair)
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
private fun IndexMiniMap(record: MemoryRecord, base: MapBase, knownPlaces: List<KnownPlace>, place: String?, onShowOnMap: () -> Unit, modifier: Modifier = Modifier) {
    val location = record.location ?: return
    val c = LocalIndexColors.current
    val controller = remember(record.raw.id) { KistMapController() }
    Column(modifier) {
        if (!Mock.finish) Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IxLabel(listOfNotNull("Saved at", place).joinToString(" · "), modifier = Modifier.weight(1f))
            IxLabel("Open map", color = c.ink)
            IxIcon(IxGlyph.FORWARD, c.ink, 11.dp, Modifier.padding(start = 4.dp))
        }
        Box(Modifier.fillMaxWidth().height(if (Mock.finish) 110.dp else 150.dp).border(1.5.dp, c.line).padding(1.5.dp)) {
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

/** Shares the note text, with the photo or file when there is one, through Android's share sheet. */
internal fun shareMemory(context: Context, record: MemoryRecord, mediaFile: File?) {
    val text = userNoteOf(record) ?: record.derived.summary.orEmpty()
    val intent = Intent(Intent.ACTION_SEND)
    if (mediaFile != null) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", mediaFile)
        intent.type = when (mediaFile.extension.lowercase(Locale.ROOT)) {
            "pdf" -> "application/pdf"
            "txt" -> "text/plain"
            "md" -> "text/markdown"
            "png" -> "image/png"
            "webp" -> "image/webp"
            else -> "image/jpeg"
        }
        intent.putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (text.isNotBlank()) intent.putExtra(Intent.EXTRA_TEXT, text)
    } else {
        intent.type = "text/plain"
        intent.putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
