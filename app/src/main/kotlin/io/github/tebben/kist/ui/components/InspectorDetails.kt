package io.github.tebben.kist.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.model.EnrichmentFailure
import io.github.tebben.kist.core.model.EnrichmentStage
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.GeoMath
import io.github.tebben.kist.core.model.LocationSource
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryMarkdown
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.ui.theme.LocalKistColors

// The memory inspector's DETAILS fold: source and index provenance (ADR 0002) and RE-INDEX.

/**
 * Collapsible ADR 0002 technical audit fold: keeps raw-vs-derived provenance (`SOURCE · IMMUTABLE`
 * and `INDEX · RE-INDEXABLE`) one tap away without cluttering everyday reading or Inbox triage.
 */
@Composable
internal fun DetailsContent(record: MemoryRecord, reindexing: Boolean, onReindex: () -> Unit) {
    val colors = LocalKistColors.current
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Led(color = colors.ledGreen, size = 5.dp)
            Text(
                text = "SOURCE · IMMUTABLE",
                style = MaterialTheme.typography.labelSmall,
                color = colors.ink,
                fontWeight = FontWeight.Bold
            )
        }
        if (record.raw.isEdited) {
            SpecRow("ORIGINAL", record.raw.rawText, valueMono = false, valueColor = colors.muted)
        }
        SpecRow("CAPTURED", "${record.raw.capturedDate} ${record.raw.capturedTime}")
        if (record.raw.isRedated) {
            SpecRow("SAVED", "${record.raw.originalDate} ${record.raw.originalTime}", valueColor = colors.muted)
        }
        record.raw.mediaName?.let { SpecRow("FILE", it) }
        record.location?.let { location ->
            val source = when (location.source) {
                LocationSource.EXIF -> "GPS IN PHOTO"
                LocationSource.DEVICE -> "PHONE" + (location.accuracyMeters?.let { " ± " + GeoMath.formatDistance(it) } ?: "")
            }
            SpecRow(
                "GPS",
                GeoMath.formatCoordinates(location.latitude, location.longitude) + " · " + source,
                valueColor = colors.muted
            )
        }
        // Tells "the photo had no GPS" apart from "Kist lost it" when a place is missing.
        if (record.location == null && record.raw.kind != MemoryKind.FACT && record.raw.kind != MemoryKind.FILE) {
            SpecRow("GPS", "NONE IN PHOTO", valueColor = colors.muted)
        }
        SpecRow("ASSET", record.raw.mediaRelPath ?: "text-only", valueColor = colors.muted)

        HorizontalDivider(thickness = 1.dp, color = colors.border, modifier = Modifier.padding(vertical = 2.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Led(color = colors.signal, size = 5.dp)
                Text(
                    text = "INDEX · RE-INDEXABLE",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.ink,
                    fontWeight = FontWeight.Bold
                )
            }
            if (record.derived.isSpaceUserLocked) {
                Text(text = "SPACE LOCKED", style = MaterialTheme.typography.labelSmall, color = colors.muted)
            }
        }
        record.derived.mediaType?.let { SpecRow("DETECTED", it.label) }
        if (record.mediaType == MediaType.RECEIPT) {
            record.derived.structuredFacts?.takeIf { it.isNotBlank() }?.let { SpecRow("FACTS", it) }
        }
        if (record.derived.status == EnrichmentStatus.LLM_INDEXED) {
            record.derived.summary?.takeIf { it.isNotBlank() }?.let {
                SpecRow("SUMMARY", MemoryMarkdown.toPlainText(it), valueMono = false)
            }
        }
        if (record.derived.eventDates.isNotEmpty()) {
            SpecRow("DATES", record.derived.eventDates.joinToString(" · ") { it.label })
        }
        record.derived.ocrText?.takeIf { it.isNotBlank() }?.let { ocr ->
            // A file's text comes from its text layer, not OCR; both open in full on tap.
            FullTextSpecRow(if (record.raw.kind == MemoryKind.FILE) "TEXT" else "OCR", ocr)
        }
        SpecRow("PIPELINE", "v${record.derived.pipelineVersion} · ${record.derived.modelId}", valueColor = colors.muted)
        record.derived.failure?.let { failure ->
            SpecRow("FAILED", failureValue(failure), valueColor = colors.signal)
        }
        // A failed memory has RE-INDEX on the failure strip at the top of the sheet; one key is enough.
        if (record.derived.failure == null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (reindexing) {
                        "Reading this memory again…"
                    } else {
                        "Reads this memory again: text, type, AI and search. Your edits stay."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    modifier = Modifier.weight(1f)
                )
                FieldTextAction(
                    label = if (reindexing) "RE-INDEXING…" else "↻ RE-INDEX",
                    color = colors.signal,
                    enabled = !reindexing,
                    onClick = onReindex
                )
            }
        }
    }
}

/** Key/value line of a spec section: fixed mono key column, value wraps. */
@Composable
private fun SpecRow(key: String, value: String, valueMono: Boolean = true, valueColor: Color? = null) {
    val colors = LocalKistColors.current
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = key,
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
            modifier = Modifier.width(76.dp).padding(top = 2.dp)
        )
        Text(
            text = value,
            style = if (valueMono) MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium)
            else MaterialTheme.typography.bodyMedium,
            color = valueColor ?: colors.ink,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * Read-off text in the details fold: the first [OCR_PREVIEW_LINES] lines with a `+N LINES` key, the whole
 * text on tap. A ticket PDF's text layer runs to dozens of short lines, and a silent cut looked like lost text.
 */
@Composable
private fun FullTextSpecRow(key: String, text: String) {
    val colors = LocalKistColors.current
    val lines = remember(text) { text.lines().map(String::trim).filter(String::isNotEmpty) }
    var expanded by remember(text) { mutableStateOf(false) }
    val hidden = lines.size - OCR_PREVIEW_LINES
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (hidden > 0) Modifier.clickable { expanded = !expanded } else Modifier),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        SpecRow(
            key,
            if (expanded) lines.joinToString("\n") else lines.take(OCR_PREVIEW_LINES).joinToString(" / "),
            valueColor = colors.muted
        )
        if (hidden > 0) {
            Text(
                text = if (expanded) "▴ SHOW LESS" else "▾ +$hidden LINES",
                style = MaterialTheme.typography.labelSmall,
                color = colors.ink,
                modifier = Modifier.padding(start = 86.dp)
            )
        }
    }
}

private const val OCR_PREVIEW_LINES = 8

/** `AI FAILED` / `READ FAILED` on the closed DETAILS row. */
internal fun failureNote(stage: EnrichmentStage): String = when (stage) {
    EnrichmentStage.INDEX -> "READ FAILED"
    EnrichmentStage.AI -> "AI FAILED"
}

/** `AI PASS · 2026-12-19 14:02 · No usable text`, short enough for one spec row. */
internal fun failureValue(failure: EnrichmentFailure): String {
    val step = when (failure.stage) {
        EnrichmentStage.INDEX -> "READ"
        EnrichmentStage.AI -> "AI PASS"
    }
    val stamp = failure.failedAtIso.take(16).replace('T', ' ')
    return listOf(step, stamp, failure.reason).filter { it.isNotBlank() }.joinToString(" · ")
}
