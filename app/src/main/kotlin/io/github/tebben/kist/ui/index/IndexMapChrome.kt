package io.github.tebben.kist.ui.index

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.ui.components.LocalMemoryThumbnail
import java.io.File
import java.time.LocalDate
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale

/** Square outlined key that floats on the map, in the page colour so it reads on any tile. */
@Composable
internal fun IxMapKey(label: String, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: IxGlyph? = null) {
    val c = LocalIndexColors.current
    Row(
        modifier = modifier
            .heightIn(min = 40.dp)
            .background(c.bg)
            .border(1.5.dp, c.line)
            .semantics { contentDescription = description }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        if (icon != null) IxIcon(icon, c.ink, 15.dp)
        Text(label, style = Ix.key.copy(fontSize = 13.5.sp), color = c.ink, maxLines = 1)
    }
}

/** A quiet fact on the map (how many are shown, where the centre is): mono text on the page colour, no outline. */
@Composable
internal fun IxMapLabel(text: String, modifier: Modifier = Modifier) {
    val c = LocalIndexColors.current
    Text(
        text,
        style = Ix.label.copy(letterSpacing = 0.sp),
        color = c.ink2,
        maxLines = 1,
        modifier = modifier.background(c.bg.copy(alpha = 0.9f)).padding(horizontal = 7.dp, vertical = 4.dp)
    )
}

/** Message in the middle of an empty map. */
@Composable
internal fun IxMapNotice(text: String, modifier: Modifier = Modifier) {
    val c = LocalIndexColors.current
    Text(text, style = Ix.body, color = c.ink, modifier = modifier.background(c.bg).border(1.5.dp, c.line).padding(horizontal = 12.dp, vertical = 9.dp))
}

/** What is under the tapped pin: a heading with the place, then one row per entry. */
@Composable
internal fun IxMapTray(
    records: List<MemoryRecord>,
    onClose: () -> Unit,
    onOpenMemory: (MemoryRecord) -> Unit,
    resolveMediaFile: (String?) -> File?
) {
    val c = LocalIndexColors.current
    val place = records.firstNotNullOfOrNull { r -> r.place?.knownPlaceName ?: r.place?.geocoderLabel ?: r.place?.offlineLabel }
    Column(Modifier.fillMaxWidth().background(c.bg)) {
        IxRule()
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                listOfNotNull(if (records.size == 1) "1 entry" else "${records.size} entries", place).joinToString(" · "),
                style = Ix.title.copy(fontSize = 15.5.sp),
                color = c.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Box(
                Modifier.size(44.dp).semantics { contentDescription = "Close" }.clickable(role = Role.Button, onClick = onClose),
                contentAlignment = Alignment.Center
            ) { IxIcon(IxGlyph.CLOSE, c.ink, 16.dp) }
        }
        IxRule(thick = 1.dp, color = c.hair)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 240.dp)) {
            itemsIndexed(records, key = { _, record -> record.raw.id }) { index, record ->
                Column(Modifier.fillMaxWidth().clickable { onOpenMemory(record) }.padding(horizontal = 16.dp)) {
                    if (index > 0) IxRule(thick = 1.dp, color = c.hair)
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(trayLine(record), style = Ix.title, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            IxLabel("${trayType(record)} · ${trayDate(record.raw.capturedDate)} · ${record.raw.capturedTime}", modifier = Modifier.padding(top = 3.dp))
                        }
                        val file = resolveMediaFile(record.raw.mediaRelPath)
                        if (file != null && record.raw.kind != MemoryKind.FILE) {
                            Box(Modifier.size(48.dp).background(c.sunk).border(1.dp, c.line)) {
                                LocalMemoryThumbnail(file = file, modifier = Modifier.fillMaxSize())
                            }
                        } else {
                            IxIcon(IxGlyph.FORWARD, c.ink3, 14.dp)
                        }
                    }
                }
            }
        }
    }
}

private fun trayLine(record: MemoryRecord): String {
    val own = record.raw.text.takeIf { it.isNotBlank() && !CapturePlaceholders.isPlaceholder(it) }
    val text = own ?: record.derived.summary?.takeIf { it.isNotBlank() } ?: record.raw.mediaName ?: "Untitled"
    return text.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: "Untitled"
}

private fun trayType(record: MemoryRecord): String = when (record.mediaType) {
    null -> if (record.raw.kind == MemoryKind.FILE) "File" else "Note"
    MediaType.PHOTO -> "Photo"
    MediaType.SCREENSHOT -> "Screenshot"
    MediaType.RECEIPT -> "Receipt"
    MediaType.TICKET -> "Ticket"
    MediaType.RECIPE -> "Recipe"
    MediaType.DOCUMENT -> "Document"
}

/** `2026-12-17` as `17 Dec 2026`. */
private fun trayDate(iso: String): String {
    val day = runCatching { LocalDate.parse(iso) }.getOrNull() ?: return iso
    return "${day.dayOfMonth} ${day.month.getDisplayName(DateTextStyle.SHORT, Locale.ENGLISH)} ${day.year}"
}

