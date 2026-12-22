package io.github.tebben.kist.ui.index

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.engine.LinkReason
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.VaultSearchResult
import kotlinx.coroutines.delay
import java.io.File

/** The memories linked to the open one (ADR 0028) and everything its page can do with them. */
internal class MemoryLinks(
    val linked: List<MemoryRecord>,
    /** Memories that may belong here too, with the reason; nothing is linked until the user says so. */
    val suggested: List<Pair<MemoryRecord, LinkReason>>,
    val mediaFile: (MemoryRecord) -> File?,
    /** The vault's own search; a blank query lists the newest memories. */
    val search: suspend (String) -> VaultSearchResult,
    val onOpen: (MemoryRecord) -> Unit,
    /** A code typed in the note, such as `MEM·014`. */
    val onOpenCode: (Long) -> Unit,
    val onLink: (Set<Long>) -> Unit,
    val onUnlink: (Long) -> Unit,
    /** The user says a suggestion does not belong here; it never comes back. */
    val onDismiss: (Long) -> Unit
)

/**
 * The end of a memory's page: what you linked to it, in the rows of the list, and a way to link more. Edit puts a
 * cross on each row that takes the link apart; the memories themselves stay.
 */
@Composable
internal fun LinkedSection(links: MemoryLinks, onAdd: () -> Unit) {
    val c = LocalIndexColors.current
    var editing by remember { mutableStateOf(false) }
    if (links.linked.isNotEmpty()) {
        SectionLabel("Linked · ${links.linked.size}", action = if (editing) "Done" else "Edit", onAction = { editing = !editing }, topPadding = 24)
        links.linked.forEachIndexed { index, record ->
            if (index > 0) IxRule(Modifier.padding(horizontal = 16.dp), thick = 1.dp, color = c.hair)
            Row(verticalAlignment = Alignment.CenterVertically) {
                EntryRow(record, links.mediaFile(record), { links.onOpen(record) }, Modifier.weight(1f), ranked = true, showType = true, divider = false, columnGap = SIDE_GAP)
                if (editing) {
                    IxKey(
                        null,
                        {
                            // The last link takes the section with it, so the next one starts out of Edit.
                            if (links.linked.size == 1) editing = false
                            links.onUnlink(record.raw.id)
                        },
                        Modifier.padding(end = 16.dp).width(42.dp),
                        icon = IxGlyph.CLOSE,
                        height = 42.dp,
                        description = "Unlink ${record.raw.code}"
                    )
                }
            }
        }
    }
    if (links.suggested.isNotEmpty()) SuggestedLinks(links)
    // Under its own section the row needs no label; alone it is one of the labelled rows above it.
    SideLine(if (links.linked.isEmpty() && links.suggested.isEmpty()) "Links" else "", "Link a memory", onClick = onAdd)
}

/** What may belong with this memory and why. Lighter than the linked rows: these are questions, not facts. */
@Composable
private fun SuggestedLinks(links: MemoryLinks) {
    val c = LocalIndexColors.current
    SectionLabel(if (links.suggested.size == 1) "Belongs with this?" else "Belong with this?", topPadding = 24)
    Column(Modifier.padding(horizontal = 16.dp)) {
        links.suggested.forEachIndexed { index, (record, reason) ->
            if (index > 0) IxRule(thick = 1.dp, color = c.hair)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { links.onOpen(record) }.padding(vertical = 10.dp).padding(end = 4.dp)) {
                    Text(
                        entryText(record).title,
                        style = Ix.title.copy(fontWeight = FontWeight(500), fontSize = 15.5.sp),
                        color = c.ink2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    IxLabel(reasonText(reason), modifier = Modifier.padding(top = 3.dp))
                }
                IxKey("Link", { links.onLink(setOf(record.raw.id)) }, icon = IxGlyph.LINK, height = 42.dp)
                IxKey(
                    null,
                    { links.onDismiss(record.raw.id) },
                    Modifier.width(42.dp),
                    icon = IxGlyph.CLOSE,
                    height = 42.dp,
                    description = "${record.raw.code} does not belong with this"
                )
            }
        }
    }
}

private fun reasonText(reason: LinkReason): String = when (reason) {
    is LinkReason.SharedCode -> "Same code · ${reason.code}"
    is LinkReason.SameEvent -> "Same date · ${IxDates.full(reason.date)}"
    LinkReason.SameDayAndPlace -> "Same day and place"
    is LinkReason.SharedName -> "Both mention ${reason.name}"
}

/**
 * Picks the memories that belong with [record]: the newest ones to start with, or a search over the whole vault.
 * Ticks stay while the search changes; nothing is written until Link.
 */
@Composable
internal fun LinkPickerPage(record: MemoryRecord, links: MemoryLinks, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalIndexColors.current
    val focus = LocalFocusManager.current
    val barFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    var query by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf(emptySet<Long>()) }
    var found by remember { mutableStateOf<List<MemoryRecord>?>(null) }
    var foundFor by remember { mutableStateOf("") }
    val taken = remember(record.raw.id, links.linked) { links.linked.mapTo(mutableSetOf(record.raw.id)) { it.raw.id } }

    LaunchedEffect(query) {
        if (query.isNotBlank()) delay(SEARCH_SETTLE_MS)
        val result = links.search(query)
        found = closeMatches(result.records, result.ranks)
        foundFor = query
        listState.scrollToItem(0)
    }

    Column(modifier.fillMaxSize().background(c.bg).clickable(interactionSource = null, indication = null) {}) {
        PageHeader("Back", "Link", onClose)
        Column(Modifier.padding(horizontal = 16.dp)) {
            IxLabel("To ${record.raw.code} · ${entryText(record).title}", modifier = Modifier.padding(bottom = 8.dp))
            IxRule()
        }
        val shown = found?.filter { it.raw.id !in taken }
        val terms = remember(foundFor) { queryTerms(foundFor) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
            if (shown != null && shown.isEmpty()) {
                item(key = "none") {
                    Text(
                        if (foundFor.isBlank()) "Nothing to link yet." else "Nothing matches.",
                        style = Ix.heavy(28f, -0.03f),
                        color = c.ink,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp)
                    )
                }
            }
            itemsIndexed(shown.orEmpty(), key = { _, hit -> hit.raw.id }) { index, hit ->
                val on = hit.raw.id in picked
                val toggle = { picked = if (on) picked - hit.raw.id else picked + hit.raw.id }
                if (index > 0) IxRule(Modifier.padding(horizontal = 16.dp), thick = 1.dp, color = c.hair)
                Row(Modifier.clickable(onClick = toggle), verticalAlignment = Alignment.CenterVertically) {
                    EntryRow(hit, links.mediaFile(hit), toggle, Modifier.weight(1f).semantics { selected = on }, ranked = true, terms = terms, showType = true, divider = false)
                    Box(
                        Modifier.padding(end = 16.dp).size(26.dp).background(if (on) c.active else c.bg).border(IxStroke.key, if (on) c.active else c.line),
                        contentAlignment = Alignment.Center
                    ) { if (on) IxIcon(IxGlyph.CHECK, c.onActive, 18.dp) }
                }
            }
        }
        IxRule(thick = 1.5.dp, color = c.line)
        BarField(
            value = query,
            onValueChange = { query = it },
            placeholder = "Search your memories",
            focusRequester = barFocus,
            onFocusChange = {},
            singleLine = true,
            imeAction = ImeAction.Search,
            onImeAction = { focus.clearFocus() },
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        PageFoot("Back", onClose) {
            IxKey(
                if (picked.isEmpty()) "Link" else "Link ${picked.size}",
                {
                    links.onLink(picked)
                    onClose()
                },
                icon = IxGlyph.LINK,
                style = if (picked.isEmpty()) IxKeyStyle.OFF else IxKeyStyle.PRIMARY
            )
        }
    }
}

private const val SEARCH_SETTLE_MS = 180L
