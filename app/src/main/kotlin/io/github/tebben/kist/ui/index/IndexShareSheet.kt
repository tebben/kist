package io.github.tebben.kist.ui.index

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.KistContainer
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.DuplicateMatch
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.share.ShareSaver
import io.github.tebben.kist.ui.components.LocalMemoryThumbnail
import kotlinx.coroutines.delay

private const val POLL_MS = 700L
private const val POLL_MAX_ROUNDS = 40

/**
 * The quick-save sheet of the Share Sheet target, in the Index look. The share is already being saved when this
 * shows: it says so, lists what was saved once Kist has read it, takes an optional note, and leaves through
 * **Done** (back to the app the user shared from) or **Open Kist**.
 */
@Composable
internal fun IndexShareSheet(
    container: KistContainer,
    darkTheme: Boolean,
    saver: ShareSaver,
    note: String,
    onNoteChange: (String) -> Unit,
    onDone: () -> Unit,
    onOpenKist: () -> Unit
) {
    CompositionLocalProvider(LocalIndexColors provides if (darkTheme) IndexDark else IndexLight) {
        val c = LocalIndexColors.current
        val savedIds = saver.savedIds
        val saveFailed = saver.failed
        val missed = saver.missed
        var known by remember { mutableStateOf<List<MemoryRecord>>(emptyList()) }
        // Right after a choice the old memories are gone or hold less; they make way for the new ones at once.
        val records = known.filter { it.raw.id in savedIds.orEmpty() }
        var duplicates by remember { mutableStateOf<Map<Long, List<DuplicateMatch>>>(emptyMap()) }

        // Follow the fast pass so the sheet can show what each item turned out to be, and look-alikes.
        LaunchedEffect(savedIds) {
            val ids = savedIds ?: return@LaunchedEffect
            repeat(POLL_MAX_ROUNDS) {
                known = container.repository.getRecordsByIds(ids)
                if (known.none { it.derived.status == EnrichmentStatus.PENDING }) {
                    duplicates = ids.associateWith { container.repository.findDuplicates(it) }
                    return@LaunchedEffect
                }
                delay(POLL_MS)
            }
        }

        val saved = savedIds != null
        val ready = saved || saveFailed
        val together = records.singleOrNull()?.takeIf { it.files.size > 1 }
        val reading = saved && (records.isEmpty() || records.any { it.derived.status == EnrichmentStatus.PENDING })
        val count = savedIds?.size ?: 0
        BackHandler(enabled = ready, onBack = onDone)
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable(enabled = ready, interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDone),
            contentAlignment = Alignment.BottomCenter
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .background(c.bg)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { /* taps inside stay inside */ }
                    .navigationBarsPadding()
            ) {
                IxRule(color = if (saveFailed) c.accent else c.rule)
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            when {
                                saveFailed -> "Could not save"
                                !saved -> "Saving"
                                else -> "Saved"
                            },
                            style = Ix.heavy(34f),
                            color = c.ink
                        )
                        // The same orange full stop as the wordmark, once the save is done.
                        if (saved && !saveFailed) Box(Modifier.padding(start = 2.dp, bottom = 7.dp).size(7.dp).background(c.accent))
                        Box(Modifier.weight(1f))
                        IxLabel(
                            when {
                                saveFailed -> "Nothing was stored"
                                !saved -> "Copying"
                                reading -> "Kist is reading it"
                                together != null -> "${filesWord(together)} · on this phone"
                                count == 1 -> "1 entry · on this phone"
                                else -> "$count entries · on this phone"
                            },
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                    }
                    if (saveFailed) {
                        Text("Kist cannot read this kind of file.", style = Ix.body, color = c.ink2, modifier = Modifier.padding(top = 6.dp))
                    } else if (missed > 0) {
                        Text(
                            if (missed == 1) "1 file could not be saved." else "$missed files could not be saved.",
                            style = Ix.body,
                            color = c.accentInk,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    if (saver.choices > 0) TogetherChoice(saver.choices, one = count == 1, busy = saver.regrouping, onChoose = saver::setTogether)
                    if (together != null) {
                        SharedTogether(together, container::resolveMediaFile, duplicates[together.raw.id].orEmpty())
                    } else if (records.isNotEmpty()) {
                        Column(Modifier.padding(top = 12.dp).heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                            records.forEach { record ->
                                IxRule(thick = 1.dp, color = c.hair)
                                SharedRow(record, container.resolveMediaFile(record.raw.mediaRelPath), duplicates[record.raw.id].orEmpty())
                            }
                            IxRule(thick = 1.dp, color = c.hair)
                        }
                    }
                    if (count > 0) {
                        BasicTextField(
                            value = note,
                            onValueChange = onNoteChange,
                            textStyle = Ix.field.copy(color = c.ink),
                            cursorBrush = SolidColor(c.accent),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                            maxLines = 4,
                            modifier = Modifier.padding(top = 12.dp).fillMaxWidth().border(1.5.dp, c.line).padding(horizontal = 12.dp, vertical = 13.dp),
                            decorationBox = { inner ->
                                Box {
                                    if (note.isEmpty()) Text(if (count == 1) "Add a note" else "Add a note to all $count", style = Ix.field, color = c.ink3, maxLines = 1)
                                    inner()
                                }
                            }
                        )
                    }
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IxKey("Open Kist", onOpenKist, Modifier.weight(1f), style = if (ready) IxKeyStyle.OUTLINE else IxKeyStyle.OFF, height = 50.dp)
                        IxKey("Done", onDone, Modifier.weight(1.4f), style = if (ready) IxKeyStyle.PRIMARY else IxKeyStyle.OFF, height = 50.dp)
                    }
                }
            }
        }
    }
}

/** Whether the shared files are one memory or each its own. It is carried out at once and can be changed back. */
@Composable
private fun TogetherChoice(count: Int, one: Boolean, busy: Boolean, onChoose: (Boolean) -> Unit) {
    fun styleOf(chosen: Boolean) = if (chosen) IxKeyStyle.FILLED else IxKeyStyle.OUTLINE
    Row(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        IxKey("One memory", { if (!busy) onChoose(true) }, Modifier.weight(1f).semantics { selected = one }, style = styleOf(one))
        IxKey("$count separate", { if (!busy) onChoose(false) }, Modifier.weight(1f).semantics { selected = !one }, style = styleOf(!one))
    }
}

/** The files saved as one memory, five across, and the words that came with them. */
@Composable
private fun SharedTogether(record: MemoryRecord, resolve: (String?) -> java.io.File?, duplicates: List<DuplicateMatch>) {
    val c = LocalIndexColors.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        val gap = 4.dp
        val across = if (record.files.size > 5) 5.4f else 5f
        val side = (maxWidth - gap * 4) / across
        LazyRow(horizontalArrangement = Arrangement.spacedBy(gap)) {
            items(record.files, key = { it.id }) { file ->
                val onDisk = resolve(file.relPath)
                if (file.isImage && onDisk != null) {
                    LocalMemoryThumbnail(file = onDisk, modifier = Modifier.size(side))
                } else {
                    Box(Modifier.size(side).border(IxStroke.tile, c.line), contentAlignment = Alignment.Center) {
                        GlyphTile(IxGlyph.FILE, file.extension?.uppercase().orEmpty())
                    }
                }
            }
        }
    }
    record.raw.text.takeIf { it.isNotBlank() && !CapturePlaceholders.isPlaceholder(it) }?.let {
        Text(it, style = Ix.title, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
    }
    duplicates.forEach { match ->
        DuplicateLine("One of these is already saved in ${match.record.raw.code} (${match.reason.label.lowercase()})")
    }
}

/** Says that something shared is already in Kist. */
@Composable
private fun DuplicateLine(text: String) = Text(
    text,
    style = Ix.body.copy(fontSize = Ix.label.fontSize, lineHeight = Ix.label.lineHeight),
    color = LocalIndexColors.current.accentInk,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
    modifier = Modifier.padding(top = 4.dp)
)

/** One saved item: what it is, its first line or file name, look-alikes already in Kist, and its picture. */
@Composable
private fun SharedRow(record: MemoryRecord, mediaFile: java.io.File?, duplicates: List<DuplicateMatch>) {
    val c = LocalIndexColors.current
    val pending = record.derived.status == EnrichmentStatus.PENDING
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            IxLabel(if (pending) "Reading…" else sharedType(record), color = if (pending) c.accentInk else c.ink3)
            Text(sharedLine(record), style = Ix.title, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            duplicates.forEach { match ->
                DuplicateLine("Looks like ${match.record.raw.code}, already saved (${match.reason.label.lowercase()})")
            }
        }
        if (mediaFile != null && record.raw.kind != MemoryKind.FILE) {
            Box(Modifier.size(52.dp).background(c.sunk).border(1.dp, c.line)) {
                LocalMemoryThumbnail(file = mediaFile, modifier = Modifier.fillMaxSize())
            }
        } else if (mediaFile != null) {
            Box(Modifier.size(52.dp).border(1.dp, c.line), contentAlignment = Alignment.Center) { IxIcon(IxGlyph.FILE, c.ink, 22.dp) }
        }
    }
}

private fun sharedLine(record: MemoryRecord): String {
    val own = record.raw.text.takeIf { it.isNotBlank() && !CapturePlaceholders.isPlaceholder(it) }
    val text = own ?: record.raw.mediaName ?: record.derived.summary?.takeIf { it.isNotBlank() } ?: "Untitled"
    return text.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: "Untitled"
}

private fun sharedType(record: MemoryRecord): String = when (record.mediaType) {
    null -> if (record.raw.kind == MemoryKind.FACT) "Note" else if (record.raw.kind == MemoryKind.FILE) "File" else "Image"
    MediaType.PHOTO -> "Photo"
    MediaType.SCREENSHOT -> "Screenshot"
    MediaType.RECEIPT -> "Receipt"
    MediaType.TICKET -> "Ticket"
    MediaType.RECIPE -> "Recipe"
    MediaType.DOCUMENT -> "Document"
}
