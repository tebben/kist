package io.github.tebben.kist.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.DuplicateMatch
import io.github.tebben.kist.core.model.EnrichmentFailure
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryMarkdown
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.ui.theme.LocalKistColors

// The memory inspector's reading surface: the note or receipt facts, the AI band, the failure strip, edit and duplicate cards.

/**
 * Top human-facing memory content split into calm modular tiles:
 * 1. Primary reading surface (`tileFlat`) for the user's own note / receipt facts, edit bar, place, map, and quiet tags.
 * 2. Separate muted sub-module (`tileAlt`) for secondary AI summary or OCR readout so machine text never crowds user text.
 */
@Composable
internal fun InspectorBodyContent(
    record: MemoryRecord,
    palette: Op1Palette,
    onRevertEdit: () -> Unit,
    onAddToCalendar: (EventDate) -> Unit
) {
    val colors = LocalKistColors.current
    val bodyStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 17.5.sp, lineHeight = 25.sp)
    val hasUserText = record.raw.text.isNotBlank() && !CapturePlaceholders.isPlaceholder(record.raw.text)
    val receiptFacts = record.derived.structuredFacts
        ?.takeIf { record.mediaType == MediaType.RECEIPT && it.isNotBlank() }
    val llmSummary = record.derived.summary
        ?.takeIf { record.derived.status == EnrichmentStatus.LLM_INDEXED && it.isNotBlank() }
        ?.let { dedupeSummaryEcho(MemoryMarkdown.toPlainText(it)) }
    val ocrExcerpt = record.derived.ocrText
        ?.lines()
        ?.map(String::trim)
        ?.filter(String::isNotEmpty)
        ?.take(3)
        ?.joinToString(" · ")
        ?.takeIf { it.isNotEmpty() }

    val secondaryAiSummary: String? = when {
        receiptFacts != null &&
            llmSummary != null &&
            !sameContent(llmSummary, receiptFacts) &&
            (!hasUserText || !sameContent(llmSummary, record.raw.text)) -> llmSummary
        receiptFacts == null &&
            hasUserText &&
            llmSummary != null &&
            !sameContent(llmSummary, record.raw.text) -> llmSummary
        else -> null
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Op1SeamWidth)
    ) {
        val isLight = palette.tileFlat.luminance() > 0.5f
        // Primary reading module
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.tileFlat)
                .op1TopCatchlight(isLight)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when {
                receiptFacts != null -> {
                    Text(text = receiptFacts, style = bodyStyle, color = colors.ink)
                    if (hasUserText &&
                        !receiptFacts.contains(record.raw.text.trim(), ignoreCase = true) &&
                        !sameContent(record.raw.text, receiptFacts)
                    ) {
                        MemoryText(
                            text = record.raw.text,
                            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                            color = palette.ink.copy(alpha = 0.85f),
                            onDateClick = onAddToCalendar
                        )
                    }
                }
                hasUserText -> {
                    MemoryText(text = record.raw.text, style = bodyStyle, color = colors.ink, onDateClick = onAddToCalendar)
                }
                llmSummary != null -> {
                    LabeledInsightRow(tag = "AI", text = llmSummary, prominent = true)
                }
                ocrExcerpt != null -> {
                    LabeledInsightRow(tag = "OCR", text = ocrExcerpt, prominent = true)
                }
                else -> {
                    MemoryText(text = record.raw.text, style = bodyStyle, color = colors.muted, onDateClick = onAddToCalendar)
                }
            }

            if (record.raw.isEdited) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Led(color = colors.signal, size = 5.dp)
                    Text(
                        text = "EDITED ${record.raw.editedAtIso?.replace('T', ' ')?.take(16).orEmpty()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkMuted
                    )
                    FieldTextAction(label = "REVERT", onClick = onRevertEdit)
                }
            }

            if (record.derived.tags.isNotEmpty()) {
                TagRow(record.derived.tags)
            }
        }

        // Secondary AI insight lives in its own calm matte band so it never visually collides with the user's note.
        if (secondaryAiSummary != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.tileAlt)
                    .op1TopCatchlight(isLight)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                LabeledInsightRow(tag = "AI", text = secondaryAiSummary, prominent = false)
            }
        }
    }
}

@Composable
private fun LabeledInsightRow(tag: String, text: String, prominent: Boolean) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    val tagColor = if (tag == "AI") colors.signal else palette.inkMuted
    val textStyle = if (prominent) {
        MaterialTheme.typography.bodyMedium.copy(fontSize = 17.5.sp, lineHeight = 25.sp)
    } else {
        MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 21.sp)
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Led(color = tagColor, size = 5.dp)
            Text(
                text = tag,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, letterSpacing = 1.sp),
                color = tagColor,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            text = text,
            style = textStyle,
            color = if (prominent) colors.ink else palette.ink.copy(alpha = 0.78f)
        )
    }
}

/** `● READ FAILED  IOException: cannot decode image  ↻ RE-INDEX`, at the top of the sheet. */
@Composable
internal fun FailureStrip(failure: EnrichmentFailure, palette: Op1Palette, reindexing: Boolean, onReindex: () -> Unit) {
    val colors = LocalKistColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.tileAlt)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Led(color = colors.signal, size = 5.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = failureNote(failure.stage),
                style = MaterialTheme.typography.labelSmall,
                color = colors.signal,
                fontWeight = FontWeight.Bold
            )
            if (failure.reason.isNotBlank()) {
                Text(
                    text = failure.reason,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        FieldTextAction(
            label = if (reindexing) "RE-INDEXING…" else "↻ RE-INDEX",
            color = colors.signal,
            enabled = !reindexing,
            onClick = onReindex
        )
    }
}

@Composable
internal fun EditTextCard(initialText: String, onSave: (String) -> Unit, onCancel: () -> Unit) {
    val colors = LocalKistColors.current
    var text by remember { mutableStateOf(initialText) }
    InspectorCard {
        CardTitle(number = "ED", text = "EDIT · ORIGINAL IS KEPT", color = colors.signal)
        FieldTextInput(value = text, onValueChange = { text = it }, placeholder = "Memory text", minLines = 3)
        FieldDialogActions(
            confirmLabel = "SAVE",
            confirmEnabled = text.isNotBlank() && text.trim() != initialText,
            onConfirm = { onSave(text) },
            onDismiss = onCancel
        )
    }
}

/** Hint only: Kist never merges or deletes duplicates by itself. */
@Composable
internal fun DuplicatesCard(duplicates: List<DuplicateMatch>, onOpenMemory: (MemoryRecord) -> Unit) {
    val colors = LocalKistColors.current
    InspectorCard {
        CardTitle(number = "!!", text = "POSSIBLE DUPLICATE", color = colors.signal)
        duplicates.forEach { match ->
            Text(
                text = "${match.record.raw.code} · ${match.record.raw.capturedDate} · ${match.reason.label} ↗",
                style = MaterialTheme.typography.labelSmall,
                color = colors.ink,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable { onOpenMemory(match.record) }
            )
        }
    }
}

/**
 * Spec-sheet section: numbered mono header on a hairline (like a TE manual), contents as key/value rows.
 * No boxes; the hairline and the LED carry the structure.
 */
@Composable
private fun InspectorCard(content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalKistColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(width = 0.dp, color = Color.Transparent)
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
            content = content
        )
    }
}

@Composable
internal fun CardTitle(
    number: String?,
    text: String,
    color: Color,
    trailing: (@Composable () -> Unit)? = null
) {
    val colors = LocalKistColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (number != null) {
            Text(text = number, style = MaterialTheme.typography.labelSmall, color = colors.muted)
        }
        Led(color = color, size = 5.dp)
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = colors.ink,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
        trailing?.invoke()
    }
}

internal fun inspectorCopyText(record: MemoryRecord): String {
    val hasUserText = record.raw.text.isNotBlank() && !CapturePlaceholders.isPlaceholder(record.raw.text)
    if (hasUserText) return record.raw.text
    val receiptFacts = record.derived.structuredFacts?.takeIf { record.mediaType == MediaType.RECEIPT && it.isNotBlank() }
    val llmSummary = record.derived.summary?.takeIf { record.derived.status == EnrichmentStatus.LLM_INDEXED && it.isNotBlank() }
    return receiptFacts
        ?: llmSummary?.let(MemoryMarkdown::toPlainText)
        ?: record.derived.ocrText?.takeIf { it.isNotBlank() }
        ?: record.raw.text
}

internal fun copyTextToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("Kist memory", text))
}

private fun sameContent(a: String, b: String): Boolean =
    MemoryMarkdown.toPlainText(a).trim().equals(MemoryMarkdown.toPlainText(b).trim(), ignoreCase = true)

/**
 * Cleans up occasional LLM caption/summary echoes stored as `"Sentence A · Sentence B"` where the two
 * `·`-separated clauses say essentially the same thing (≥65% word overlap). Multi-part structured facts
 * (store · total · date) have near-zero overlap and pass through untouched.
 */
internal fun dedupeSummaryEcho(summary: String): String {
    val parts = summary.split(" · ").map(String::trim).filter(String::isNotEmpty)
    if (parts.size < 2) return summary.trim()
    val kept = mutableListOf<String>()
    val keptWordSets = mutableListOf<Set<String>>()
    for (part in parts) {
        val words = summaryWords(part)
        val duplicateOfExisting = words.size >= 4 && keptWordSets.any { existing ->
            val overlap = words.intersect(existing).size
            val denom = minOf(words.size, existing.size).coerceAtLeast(1)
            overlap.toFloat() / denom >= 0.65f
        }
        if (!duplicateOfExisting) {
            kept += part
            keptWordSets += words
        }
    }
    return kept.joinToString(" · ")
}

private fun summaryWords(text: String): Set<String> =
    text.lowercase()
        .split(Regex("""[^\p{L}\p{N}]+"""))
        .filter { it.length >= 3 }
        .toSet()

/** `12345` bytes -> `12,1 kB` (decimal comma). */
internal fun formatKb(bytes: Long): String {
    val tenths = (bytes * 10 + 512) / 1024
    return "${tenths / 10},${tenths % 10} kB"
}

internal val FIT_HERO_TYPES = setOf(MediaType.RECEIPT, MediaType.DOCUMENT, MediaType.TICKET)
