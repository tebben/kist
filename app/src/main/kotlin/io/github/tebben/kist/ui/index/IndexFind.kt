package io.github.tebben.kist.ui.index

import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.em
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.engine.AskProgress
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.DefaultSpaces
import io.github.tebben.kist.core.model.SearchRank
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.core.model.VaultFilter
import io.github.tebben.kist.ui.ask.AnsweredAsk
import io.github.tebben.kist.ui.ask.AskStep
import io.github.tebben.kist.ui.ask.CitationText
import io.github.tebben.kist.ui.ask.PendingAsk
import io.github.tebben.kist.ui.ask.modelName
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

/** Big number beside two lines of text: `1 248  entries to search / ALL ON THIS PHONE`. */
@Composable
internal fun CountHeadline(count: String, line: String, sub: String, modifier: Modifier = Modifier) {
    val c = LocalIndexColors.current
    if (Mock.scheme == MockScheme.TYPE) {
        Column(modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 10.dp)) {
            FitText(count, 230f)
            Text(line, style = Ix.heavy(26f, -0.03f), color = c.ink)
            IxLabel(sub)
        }
        return
    }
    if (Mock.spines) {
        Spine(if (Mock.mix) c.plainBand else c.tones.blue, { SpineWord("Find", it, 34f) }, Modifier.padding(bottom = 8.dp)) {
            Column(Modifier.padding(start = 12.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)) {
                Text(count, style = Ix.heavy(72f, -0.05f).copy(lineHeight = 70.sp), color = LocalIndexColors.current.ink, maxLines = 1)
                Text(line, style = Ix.title, color = LocalIndexColors.current.ink, maxLines = 2)
                IxLabel(sub, modifier = Modifier.padding(top = 2.dp))
            }
        }
        return
    }
    val blocks = c.blocks
    if (blocks != null && c.bg != blocks.blue) {
        OnBlock(blocks.blue, Modifier.padding(bottom = 10.dp)) { CountHeadline(count, line, sub, modifier) }
        return
    }
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(count, style = Ix.heavy(if (count.length > 5) 54f else 72f, -0.05f).copy(lineHeight = 62.sp), color = c.ink, maxLines = 1)
        Column(Modifier.padding(bottom = 6.dp)) {
            Text(line, style = Ix.title, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            IxLabel(sub, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

internal fun groupedCount(count: Int): String = "%,d".format(Locale.ROOT, count).replace(',', ' ')

/** Label over a thick rule, with an optional underlined action on the right. */
@Composable
internal fun SectionLabel(text: String, action: String? = null, onAction: () -> Unit = {}, topPadding: Int = 18) {
    val c = LocalIndexColors.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = topPadding.dp, bottom = 7.dp), verticalAlignment = Alignment.Bottom) {
            IxLabel(text, modifier = Modifier.weight(1f))
            if (action != null) {
                Text(
                    action.uppercase(),
                    style = Ix.label.copy(fontWeight = FontWeight(600), textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline),
                    color = c.ink,
                    modifier = Modifier.clickable(onClick = onAction).padding(start = 12.dp, top = 6.dp)
                )
            }
        }
        IxRule()
    }
}

/** Find before typing: how much there is to search, questions to try, and what you looked for last. */
@Composable
internal fun FindHome(
    memoryCount: Int,
    recent: List<String>,
    onAsk: (String) -> Unit,
    onSearch: (String) -> Unit,
    onClearRecent: () -> Unit,
    onBrowse: (VaultFilter) -> Unit,
    spaces: List<Space>,
    counts: IndexCounts?,
    onSettings: () -> Unit,
    onBrowseSpace: (Long) -> Unit,
    onNewSpace: () -> Unit,
    onEditSpace: (Space) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalIndexColors.current
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            CountHeadline(groupedCount(memoryCount), if (memoryCount == 1) "entry to search" else "entries to search", "All on this phone")
        }
        item { SectionLabel("Try asking", topPadding = 4) }
        itemsIndexed(TRY_ASKING) { index, question ->
            Column(Modifier.fillMaxWidth().clickable { onAsk(question) }.padding(horizontal = 16.dp)) {
                if (index > 0) IxRule(thick = 1.dp, color = c.hair)
                Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(question, style = Ix.heavy(18f, -0.02f).copy(fontWeight = FontWeight(700), lineHeight = 22.sp), color = c.ink, modifier = Modifier.weight(1f))
                    IxIcon(IxGlyph.UP, c.ink3, 18.dp)
                }
            }
        }
        // Browsing stays in Find: a Space or a type opens its entries right here, and the line below searches inside it.
        item {
            val canEdit = spaces.any { it.id != DefaultSpaces.Inbox.id }
            SectionLabel(if (canEdit) "Spaces · hold to edit" else "Spaces", action = "New space", onAction = onNewSpace)
        }
        item {
            if (Mock.scheme == MockScheme.SPACES || Mock.mix) SpaceMosaic(spaces, counts, onBrowseSpace)
            else if (Mock.scheme == MockScheme.TYPE) SpaceWords(spaces, counts, onBrowseSpace)
            else if (c.blocks != null && Mock.scheme != MockScheme.INK) SpaceBlocks(spaces, counts, onBrowseSpace, onEditSpace)
            else LeaderGrid(spaces) { space, cell ->
                LeaderRow(
                    space.name,
                    counts?.let { groupedCount(it.bySpace[space.id] ?: 0) },
                    { onBrowseSpace(space.id) },
                    cell,
                    swatch = Color(space.colorHex),
                    onLongClick = if (space.id != DefaultSpaces.Inbox.id) ({ onEditSpace(space) }) else null
                )
            }
        }
        item { SectionLabel("Types", topPadding = 14) }
        item {
            // A type with nothing in it is not worth a line; before the counts are in, all of them show.
            val types = VaultFilter.entries.filter { type -> counts == null || (counts.byType[type] ?: 0) > 0 }
            if (types.isEmpty()) Text("Nothing saved yet.", style = Ix.body, color = c.ink3, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            LeaderGrid(types) { type, cell ->
                LeaderRow(filterWord(type), counts?.byType?.get(type)?.let(::groupedCount), { onBrowse(type) }, cell)
            }
        }
        if (recent.isNotEmpty()) {
            item { SectionLabel("Recent", action = "Clear", onAction = onClearRecent) }
            itemsIndexed(recent) { index, query ->
                Column(Modifier.fillMaxWidth().clickable { onSearch(query) }.padding(horizontal = 16.dp)) {
                    if (index > 0) IxRule(thick = 1.dp, color = c.hair)
                    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        IxIcon(IxGlyph.CLOCK, c.ink3, 18.dp)
                        Text(query, style = Ix.reading.copy(fontSize = 16.sp), color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        item { SectionLabel("App") }
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                NavRow("Settings", "Look, on-device AI, places, reminders, lock, backup", onSettings, divider = false)
            }
        }
    }
}

/** Every Space as a solid block in its own colour: its name set heavy, its count beside it. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SpaceBlocks(spaces: List<Space>, counts: IndexCounts?, onBrowse: (Long) -> Unit, onEdit: (Space) -> Unit) {
    val b = LocalIndexColors.current.blocks!!
    Column(Modifier.padding(horizontal = 16.dp).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        spaces.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                pair.forEach { space ->
                    val fill = b.space(space.colorHex)
                    Row(
                        Modifier.weight(1f).height(48.dp).background(fill)
                            .combinedClickable(onClick = { onBrowse(space.id) }, onLongClick = { if (space.id != DefaultSpaces.Inbox.id) onEdit(space) })
                            .padding(horizontal = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(space.name, style = Ix.heavy(18f, -0.03f), color = b.on(fill), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(counts?.let { groupedCount(it.bySpace[space.id] ?: 0) }.orEmpty(), style = Ix.mono.copy(fontSize = 14.sp), color = b.on(fill))
                    }
                }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

/** Two columns of [LeaderRow]s, read left to right, so every Space and type fits on the page together. */
@Composable
private fun <T> LeaderGrid(entries: List<T>, row: @Composable (T, Modifier) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp).padding(top = 2.dp)) {
        entries.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                pair.forEach { entry -> row(entry, Modifier.weight(1f)) }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

private val TRY_ASKING = listOf(
    "What did I save last week?",
    "How much did I spend this month?",
    "What is coming up?"
)

/** Results as you type: the count as the headline, type chips as the filter, then the hits with why they matched. */
@Composable
internal fun FindResults(
    query: String,
    records: List<MemoryRecord>,
    searching: Boolean,
    filter: VaultFilter?,
    onSelectFilter: (VaultFilter?) -> Unit,
    onOpen: (MemoryRecord) -> Unit,
    resolveMediaFile: (String?) -> File?,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    ranks: Map<Long, SearchRank> = emptyMap(),
    onAsk: () -> Unit = {},
    /** What the list is narrowed to (`Work · Notes`), or null for a plain search. */
    browsing: String? = null,
    onClearBrowse: () -> Unit = {},
    canLoadMore: Boolean = false,
    onLoadMore: () -> Unit = {}
) {
    val c = LocalIndexColors.current
    val terms = remember(query) { queryTerms(query) }
    val allRecords = records
    var showLoose by remember(query) { mutableStateOf(false) }
    val close = remember(allRecords, ranks) { closeMatches(allRecords, ranks) }
    val records = if (showLoose) allRecords else close
    val looseCount = allRecords.size - close.size
    LazyColumn(modifier.fillMaxSize().ixScrollMark(listState), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "headline") {
            val asked = query.isNotBlank()
            // A list of receipts is read for what it comes to, so the sum is the headline and the count its caption.
            val sums = remember(records, filter) { if (filter == VaultFilter.RECEIPTS) receiptSums(records) else emptyList() }
            if (sums.isNotEmpty()) {
                val (label, cents) = sums.first()
                val (_, whole, part) = moneyParts(EuropeanFormat.formatEuro(cents))
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp), verticalAlignment = Alignment.Top) {
                    Text(whole, style = Ix.heavy(if (whole.length > 5) 68f else 92f, -0.06f).copy(lineHeight = 88.sp), color = c.ink, maxLines = 1, softWrap = false)
                    Column(Modifier.padding(start = 4.dp, top = 12.dp)) {
                        Text(part.orEmpty(), style = Ix.heavy(30f, -0.03f), color = c.ink)
                        IxLabel(label)
                    }
                }
                val others = sums.drop(1).joinToString(" · ") { (other, value) -> "$other ${EuropeanFormat.formatEuro(value).filter { it.isDigit() || it == ',' || it == '.' }}" }
                val scope = (if (records.size == 1) "1 receipt" else "${records.size} receipts") + (if (canLoadMore) " shown" else "") + (if (asked) " for “${query.trim()}”" else "") + (browsing?.let { " · $it" } ?: "")
                IxLabel(if (others.isEmpty()) scope else "$scope · plus $others", modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp), maxLines = 2)
            } else CountHeadline(
                count = records.size.toString() + if (canLoadMore) "+" else "",
                line = when {
                    asked && browsing != null -> "for “${query.trim()}” in $browsing"
                    asked -> (if (records.size == 1) "result for " else "results for ") + "“${query.trim()}”"
                    else -> browsing.orEmpty()
                },
                sub = if (searching) "Searching…" else if (asked) "Best match first" else "Newest first"
            )
            if (browsing != null) {
                Text(
                    "SHOW EVERYTHING",
                    style = Ix.label.copy(fontWeight = FontWeight(600), textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline),
                    color = c.ink,
                    modifier = Modifier.padding(start = 6.dp, bottom = 6.dp).clickable(role = Role.Button, onClick = onClearBrowse).padding(10.dp)
                )
            }
        }
        item(key = "chips") {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IxChip("All", selected = filter == null, onClick = { onSelectFilter(null) })
                VaultFilter.entries.forEach { type ->
                    IxChip(filterWord(type), selected = filter == type, onClick = { onSelectFilter(if (filter == type) null else type) })
                }
            }
            IxRule(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp))
        }
        if (query.isNotBlank()) item(key = "ask") {
            Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onAsk).padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(26.dp).background(c.accent), contentAlignment = Alignment.Center) { IxIcon(IxGlyph.UP, c.onAccent, 15.dp) }
                    Text("Ask Kist", style = Ix.title.copy(fontSize = 15.5.sp), color = c.ink)
                    Text("“${query.trim()}”", style = Ix.body, color = c.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
                IxRule(thick = 1.dp, color = c.hair)
            }
        }
        if (records.isEmpty() && !searching) {
            item(key = "none") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 24.dp)) {
                    Text(if (query.isBlank()) "Nothing here yet." else "Nothing matches.", style = Ix.heavy(38f), color = c.ink)
                    if (query.isNotBlank()) {
                        Text("Try fewer words, or tap the arrow to ask it as a question.", style = Ix.reading, color = c.ink2, modifier = Modifier.padding(top = 10.dp))
                    }
                }
            }
        }
        itemsIndexed(records, key = { _, record -> record.raw.id }) { index, record ->
            EntryRow(
                record = record,
                mediaFile = resolveMediaFile(record.raw.mediaRelPath),
                onClick = { onOpen(record) },
                ranked = true,
                terms = terms,
                // Narrowed to one type, every row would say the same word.
                showType = filter == null,
                divider = index > 0
            )
        }
        if (canLoadMore) {
            item(key = "more") {
                Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onLoadMore).padding(horizontal = 16.dp)) {
                    IxRule(thick = 1.dp, color = c.hair)
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Show older entries", style = Ix.body, color = c.ink2, modifier = Modifier.weight(1f))
                        IxIcon(IxGlyph.DOWN, c.ink3, 14.dp)
                    }
                }
            }
        }
        if (looseCount > 0 && !showLoose) {
            item(key = "loose") {
                Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { showLoose = true }.padding(horizontal = 16.dp)) {
                    IxRule(thick = 1.dp, color = c.hair)
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("$looseCount more, loosely related", style = Ix.body, color = c.ink2, modifier = Modifier.weight(1f))
                        IxIcon(IxGlyph.DOWN, c.ink3, 14.dp)
                    }
                }
            }
        }
    }
}

/**
 * The hits worth showing first. When the words themselves were found, a hit found by meaning alone stays only if
 * it scores close to the best meaning hit; the rest wait behind "more, loosely related". With no word hits at all
 * the search is by meaning, and everything stays.
 */
internal fun closeMatches(records: List<MemoryRecord>, ranks: Map<Long, SearchRank>): List<MemoryRecord> {
    if (ranks.isEmpty() || ranks.values.none { it.keywordMatch }) return records
    val best = ranks.values.mapNotNull { it.semanticScore }.maxOrNull() ?: return records
    return records.filter { record ->
        val rank = ranks[record.raw.id] ?: return@filter true
        rank.keywordMatch || rank.photoScore != null || rank.distanceMeters != null || (rank.semanticScore ?: 0.0) >= best * LOOSE_CUT
    }
}

private const val LOOSE_CUT = 0.9

internal fun filterWord(filter: VaultFilter): String = when (filter) {
    VaultFilter.NOTES -> "Notes"
    VaultFilter.PHOTOS -> "Photos"
    VaultFilter.SCREENSHOTS -> "Screenshots"
    VaultFilter.RECEIPTS -> "Receipts"
    VaultFilter.TICKETS -> "Tickets"
    VaultFilter.RECIPES -> "Recipes"
    VaultFilter.DOCUMENTS -> "Documents"
}

/** The open conversation: each question as a heading, its answer as reading text, then numbered sources. */
@Composable
internal fun AnswerThread(
    answers: List<AnsweredAsk>,
    pending: PendingAsk?,
    onOpenSource: (Long) -> Unit,
    onSave: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val total = answers.size + if (pending != null) 1 else 0
    LaunchedEffect(total, pending?.partialAnswer?.length?.div(120)) {
        if (total > 0) listState.animateScrollToItem(total - 1)
    }
    LazyColumn(modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 28.dp)) {
        itemsIndexed(answers) { index, answered ->
            AnswerBlock(answered, onOpenSource, onSave = { onSave(index) })
        }
        if (pending != null) {
            item(key = "pending") { PendingBlock(pending) }
        }
    }
}

@Composable
private fun QuestionHeading(question: String, working: Boolean = false) {
    val c = LocalIndexColors.current
    if (Mock.scheme == MockScheme.TYPE) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text(question, style = Ix.heavy(48f, -0.05f).copy(lineHeight = 46.sp), color = c.ink, modifier = Modifier.padding(top = 18.dp, bottom = 14.dp))
            if (working) IxSteadyWorkingRule() else IxRule(thick = 8.dp, color = c.ink)
        }
        return
    }
    if (Mock.spines) {
        Spine(if (Mock.mix) c.plainBand else c.tones.blue, { SpineWord("Ask", it, 34f) }) {
            Text(question, style = Ix.heavy(30f, -0.035f).copy(lineHeight = 33.sp), color = LocalIndexColors.current.ink, modifier = Modifier.padding(start = 12.dp, end = 16.dp, top = 14.dp, bottom = 14.dp))
        }
        if (working) IxSteadyWorkingRule()
        return
    }
    c.blocks?.let { b ->
        OnBlock(b.blue) {
            Text(question, style = Ix.heavy(30f, -0.035f).copy(lineHeight = 33.sp), color = b.on(b.blue), modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 16.dp))
        }
        if (working) IxSteadyWorkingRule()
        return
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(question, style = Ix.heavy(19f, -0.02f).copy(fontWeight = FontWeight(700), lineHeight = 24.sp), color = c.ink2, modifier = Modifier.padding(top = 18.dp, bottom = 9.dp))
        if (working) IxSteadyWorkingRule() else IxRule()
    }
}

@Composable
private fun AnswerBlock(answered: AnsweredAsk, onOpenSource: (Long) -> Unit, onSave: () -> Unit) {
    val c = LocalIndexColors.current
    val clipboard = LocalClipboardManager.current
    val result = answered.result
    val text = remember(result.answer) { answerText(result.answer) }
    val seconds = answered.steps.sumOf { it.durationMs ?: 0L }.takeIf { it > 0 }?.let { EuropeanFormat.formatSeconds(it) }
    Column(Modifier.fillMaxWidth()) {
        QuestionHeading(result.question)
        Column(Modifier.padding(horizontal = 16.dp)) {
            val by = listOfNotNull(
                "Kist",
                when (result.citations.size) {
                    0 -> null
                    1 -> "from 1 source"
                    else -> "from ${result.citations.size} sources"
                },
                "on this phone",
                seconds
            ).joinToString(" · ")
            Text(text, style = Ix.answer, color = c.ink, modifier = Modifier.padding(top = 12.dp))
            IxLabel(by, modifier = Modifier.padding(top = 10.dp), maxLines = 2)
            if (result.usedDateMath) {
                Row(
                    Modifier.padding(top = 12.dp).fillMaxWidth().border(1.5.dp, c.line).padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IxIcon(IxGlyph.CHECK, c.ink, 15.dp)
                    IxLabel("Exact · dates and sums are calculated, not guessed", color = c.ink, maxLines = 2)
                }
            }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (answered.savedAs != null) {
                    IxKey("Saved as ${answered.savedAs}", {}, icon = IxGlyph.CHECK, style = IxKeyStyle.OFF, height = 42.dp)
                } else {
                    IxKey("Save as note", onSave, icon = IxGlyph.PLUS, height = 42.dp)
                }
                IxKey("Copy", { clipboard.setText(AnnotatedString(text)) }, icon = IxGlyph.COPY, height = 42.dp)
            }
        }
        if (result.citations.isNotEmpty()) {
            SectionLabel("Sources", topPadding = 16)
            result.citations.forEachIndexed { index, cite ->
                Column(Modifier.fillMaxWidth().clickable { onOpenSource(cite.memoryId) }.padding(horizontal = 16.dp)) {
                    if (index > 0) IxRule(thick = 1.dp, color = c.hair)
                    // Set like footnotes: the number hangs in its own column, the source reads beside it.
                    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (Mock.scheme == MockScheme.SPACES) {
                            val fill = c.tones.space(cite.space.colorHex)
                            Box(Modifier.size(40.dp).background(fill), contentAlignment = Alignment.Center) { Text((index + 1).toString().padStart(2, '0'), style = Ix.heavy(20f, -0.02f), color = c.tones.on(fill)) }
                        } else Text((index + 1).toString().padStart(2, '0'), style = Ix.heavy(22f, -0.02f), color = c.accentInk, modifier = Modifier.width(32.dp))
                        Column(Modifier.weight(1f).padding(top = 2.dp)) {
                            Text(cite.title, style = Ix.title.copy(fontSize = 15.5.sp), color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            IxLabel("${IxDates.fullOf(cite.capturedDate)} · ${cite.space.name}")
                        }
                        IxIcon(IxGlyph.FORWARD, c.ink3, 16.dp, Modifier.padding(top = 6.dp))
                    }
                }
            }
        }
    }
}

/**
 * A question being answered. The rule under the question runs for as long as Kist works; the step it is on is said
 * in large type with its seconds counting, and once the answer starts it is written out with a cursor at its end.
 */
@Composable
private fun PendingBlock(pending: PendingAsk) {
    val c = LocalIndexColors.current
    Column(Modifier.fillMaxWidth()) {
        QuestionHeading(pending.question, working = true)
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            val writing = pending.partialAnswer.isNotBlank()
            val current = pending.steps.lastOrNull { it.finishedAtMs == null } ?: pending.steps.lastOrNull()
            if (!writing) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        current?.let { stepWord(it.progress) } ?: "Starting",
                        style = Ix.heavy(34f, -0.04f),
                        color = c.ink,
                        modifier = Modifier.weight(1f)
                    )
                    if (current != null) StepSeconds(current) {
                        Text(it, style = Ix.heavy(22f, -0.02f), color = c.ink3, modifier = Modifier.padding(bottom = 3.dp))
                    }
                }
                current?.let { stepDetail(it.progress) }?.let { IxLabel(it, modifier = Modifier.padding(top = 4.dp)) }
            } else {
                val text = remember(pending.partialAnswer) { answerText(pending.partialAnswer) }
                // The cursor rides at the end of the last line, as part of the text.
                Text(
                    buildAnnotatedString {
                        append(text)
                        append(" ")
                        appendInlineContent(CURSOR, "▍")
                    },
                    style = Ix.answer,
                    color = c.ink,
                    inlineContent = mapOf(
                        CURSOR to InlineTextContent(Placeholder(0.5.em, 1.em, PlaceholderVerticalAlign.TextCenter)) {
                            IxBlink(Modifier.fillMaxSize(), size = 10.dp)
                        }
                    )
                )
            }
            Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                pending.steps.forEach { step ->
                    val running = step.finishedAtMs == null
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        if (running) IxBlink(size = 8.dp) else Box(Modifier.size(8.dp).background(c.ink3))
                        IxLabel(stepLabel(step.progress, running), color = if (running) c.ink else c.ink3, modifier = Modifier.weight(1f))
                        StepSeconds(step) { IxLabel(it) }
                    }
                }
            }
        }
    }
}

/**
 * The time a step took, or, while it runs, its whole seconds so far. Tenths would need ten redraws a second and
 * visibly skip while the model holds the GPU; only [content] is redrawn when a second passes.
 */
@Composable
private fun StepSeconds(step: AskStep, content: @Composable (String) -> Unit) {
    val finished = step.durationMs
    if (finished != null) {
        content(EuropeanFormat.formatSeconds(finished))
        return
    }
    var elapsed by remember(step.startedAtMs) { mutableLongStateOf((KistClock.millis() - step.startedAtMs).coerceAtLeast(0L)) }
    LaunchedEffect(step.startedAtMs) {
        while (true) {
            elapsed = (KistClock.millis() - step.startedAtMs).coerceAtLeast(0L)
            delay(1_000L - elapsed % 1_000L)
        }
    }
    content("${elapsed / 1_000L} s")
}

private const val CURSOR = "cursor"

/** The step in one word, for the large line. */
private fun stepWord(progress: AskProgress): String = when (progress) {
    AskProgress.Retrieving -> "Searching"
    is AskProgress.LoadingModel -> "Waking the model"
    is AskProgress.Generating -> "Thinking"
}

private fun stepDetail(progress: AskProgress): String? = when (progress) {
    AskProgress.Retrieving -> "Looking through your memories on this phone"
    is AskProgress.LoadingModel -> "Loading ${modelName(progress.modelId)} into memory, a few seconds the first time"
    is AskProgress.Generating -> "${modelName(progress.modelId)} is reading what was found"
}

private fun stepLabel(progress: AskProgress, running: Boolean): String = when (progress) {
    AskProgress.Retrieving -> if (running) "Searching your memories" else "Searched your memories"
    is AskProgress.LoadingModel -> (if (running) "Loading " else "Loaded ") + modelName(progress.modelId)
    is AskProgress.Generating -> (if (running) "Writing with " else "Written with ") + modelName(progress.modelId)
}

/** A full question, as opposed to a couple of keywords: it ends in `?`, opens with a question word, or is a sentence. */
internal fun looksLikeQuestion(text: String): Boolean {
    val trimmed = text.trim()
    if (trimmed.endsWith("?")) return true
    val words = trimmed.lowercase(Locale.ROOT).split(Regex("""\s+""")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return false
    return words.first() in QUESTION_WORDS && words.size >= 3 || words.size >= 5
}

private val QUESTION_WORDS = setOf(
    "what", "when", "where", "who", "which", "how", "why", "did", "do", "does", "is", "are", "was", "can",
    "wat", "wanneer", "waar", "wie", "welke", "hoe", "waarom", "heb", "heeft", "hoeveel", "kan"
)

private val HINTS_TAG = Regex("""\s*\[Deterministic Hints[^\]]*]""")

/** An answer as the page sets it: no source stamps, no echo of the prompt's hints heading, dates as day month year. */
private fun answerText(raw: String): String = IxDates.inText(HINTS_TAG.replace(CitationText.withoutStamps(raw), ""))
