package io.github.tebben.kist.ui.components

import android.graphics.BitmapFactory
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.ui.theme.KistSpacing
import io.github.tebben.kist.ui.theme.LocalKistColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/** Sawtooth thermal receipt bottom silhouette with crisp uniform border support. */
@Composable
fun rememberPerforatedReceiptShape(
    toothWidth: Dp = 10.dp,
    toothHeight: Dp = 4.dp
): Shape {
    val density = LocalDensity.current
    val wPx = with(density) { toothWidth.toPx() }
    val hPx = with(density) { toothHeight.toPx() }
    return GenericShape { size, _ ->
        val teethCount = max(4, (size.width / wPx).toInt())
        val step = size.width / teethCount
        val baseBottom = size.height - hPx

        moveTo(0f, 0f)
        lineTo(size.width, 0f)
        lineTo(size.width, baseBottom)
        for (i in teethCount - 1 downTo 0) {
            val midX = i * step + step * 0.5f
            val leftX = i * step
            lineTo(midX, size.height)
            lineTo(leftX, baseBottom)
        }
        close()
    }
}

/** Inline 6.dp colored square + uppercase monospace label (no left-border stripes). */
@Composable
fun SpaceInlineMarker(space: Space, modifier: Modifier = Modifier) {
    val colors = LocalKistColors.current
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(Color(space.colorHex))
        )
        Text(
            text = space.code,
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
            maxLines = 1
        )
    }
}

@Composable
fun LocalEngineStatusPill(
    label: String,
    isDownloading: Boolean = false,
    isLoaded: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    val ledColor = when {
        isDownloading -> colors.signal
        isLoaded -> colors.ledGreen
        else -> colors.muted
    }
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(7.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(ledColor)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.ink,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/** Which memories are in an AI pass right now; provided by `KistApp`, read by the cards' progress line. */
data class AiPassState(val memoryIds: Set<Long> = emptySet(), val sweepRunning: Boolean = false)

val LocalAiPassState = compositionLocalOf { AiPassState() }

/**
 * Live pipeline stage for a card, or `null` when there is nothing in flight: `READING…` while text is being
 * read and the type detected, `AI SUMMARY…` while Gemma works on it.
 */
@Composable
private fun progressLabel(record: MemoryRecord): String? {
    val ai = LocalAiPassState.current
    return when {
        record.derived.status == EnrichmentStatus.PENDING ->
            if (record.raw.mediaRelPath != null) "READING…" else "INDEXING…"
        record.derived.status != EnrichmentStatus.LLM_INDEXED &&
            (record.raw.id in ai.memoryIds || ai.sweepRunning) -> "AI SUMMARY…"
        else -> null
    }
}

@Composable
private fun ProgressLine(record: MemoryRecord) {
    val label = progressLabel(record) ?: return
    Row(
        modifier = Modifier.padding(bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ProcessingMeter()
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = LocalKistColors.current.signal,
            fontWeight = FontWeight.Bold
        )
    }
}

private const val METER_SEGMENTS = 5

/**
 * Small LED scanner (5 square segments) shown while a memory is being read or summarised: one segment lit
 * in signal orange sweeps left to right with a fading tail, like a hardware level meter.
 */
@Composable
fun ProcessingMeter(modifier: Modifier = Modifier) {
    val colors = LocalKistColors.current
    val sweep = rememberInfiniteTransition(label = "processing-meter")
    val head by sweep.animateFloat(
        initialValue = 0f,
        targetValue = METER_SEGMENTS.toFloat(),
        animationSpec = infiniteRepeatable(tween(durationMillis = 1_000, easing = LinearEasing)),
        label = "processing-meter-head"
    )
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(METER_SEGMENTS) { index ->
            // Distance behind the moving head, wrapping around so the tail carries over.
            val behind = (head - index + METER_SEGMENTS) % METER_SEGMENTS
            val glow = (1f - behind / 3f).coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(if (glow > 0f) colors.signal.copy(alpha = 0.2f + 0.8f * glow) else colors.border)
            )
        }
    }
}

@Composable
fun MemoryCardView(
    record: MemoryRecord,
    mediaFile: File?,
    showTags: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenMedia: (() -> Unit)? = null
) {
    when {
        record.mediaType == null -> FactIndexCard(record, showTags, onClick, modifier)
        record.mediaType == MediaType.RECEIPT -> ReceiptCard(record, showTags, onClick, modifier)
        record.raw.kind == MemoryKind.FILE -> FileIndexCard(record, showTags, onClick, modifier)
        else -> PhotoContactCard(record, mediaFile, showTags, onClick, onOpenMedia, modifier)
    }
}

@Composable
private fun PhotoContactCard(
    record: MemoryRecord,
    mediaFile: File?,
    showTags: Boolean,
    onClick: () -> Unit,
    onOpenMedia: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Column {
            if (mediaFile != null) {
                LocalMemoryThumbnail(
                    file = mediaFile,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(132.dp)
                        .clickable(onClick = onOpenMedia ?: onClick)
                )
                HorizontalDivider(thickness = 1.dp, color = colors.border)
            }
            Column(modifier = Modifier.padding(horizontal = KistSpacing.cardPadH, vertical = KistSpacing.cardPadV)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val stamp = buildString {
                        append(record.raw.code)
                        append(" · ")
                        // Not-yet-detected images have no derived type yet; show no label until they do.
                        record.derived.mediaType?.let { append(it.label).append(" · ") }
                        append(record.raw.capturedDate)
                        append(" ")
                        append(record.raw.capturedTime)
                        record.raw.exifLocation?.let {
                            append(" · ")
                            append(it)
                        }
                    }
                    Text(
                        text = stamp,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))
                    SpaceInlineMarker(record.space)
                }
                Spacer(Modifier.height(5.dp))
                ProgressLine(record)
                Text(
                    text = imageCardText(record),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.ink
                )
                if (showTags && record.derived.tags.isNotEmpty()) {
                    TagRow(record.derived.tags)
                }
            }
        }
    }
}

/** User text when they typed some; otherwise the AI caption/summary instead of a "Captured image" placeholder. */
private fun imageCardText(record: MemoryRecord): String {
    val text = record.raw.text
    if (!CapturePlaceholders.isPlaceholder(text)) return text
    val summary = record.derived.summary?.takeIf {
        it.isNotBlank() && record.derived.status == EnrichmentStatus.LLM_INDEXED
    }
    return summary ?: text
}

@Composable
private fun ReceiptCard(
    record: MemoryRecord,
    showTags: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    val shape = rememberPerforatedReceiptShape()
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = shape,
        color = colors.card,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = KistSpacing.cardPadH, vertical = KistSpacing.cardPadV)
                .padding(bottom = 5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val receiptProgress = progressLabel(record)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (receiptProgress != null) ProcessingMeter()
                    Text(
                        text = buildString {
                            append("${record.raw.code} · RECEIPT · ")
                            if (record.raw.kind == MemoryKind.FILE) append("PDF · ")
                            append(receiptProgress ?: statusLabel(record.derived.status))
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted
                    )
                }
                SpaceInlineMarker(record.space)
            }
            Spacer(Modifier.height(5.dp))
            Text(
                text = record.derived.structuredFacts ?: record.raw.text,
                style = MaterialTheme.typography.labelMedium,
                color = colors.ink,
                fontWeight = FontWeight.Bold
            )
            if (record.derived.structuredFacts != null && record.raw.text.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${record.raw.capturedDate} · ${record.raw.text}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
            }
            if (showTags && record.derived.tags.isNotEmpty()) {
                TagRow(record.derived.tags)
            }
        }
    }
}

@Composable
private fun FactIndexCard(
    record: MemoryRecord,
    showTags: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.recessed.copy(alpha = 0.45f))
                    .padding(horizontal = KistSpacing.cardPadH, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${record.raw.code} · FACT · ${record.raw.capturedDate}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
                SpaceInlineMarker(record.space)
            }
            HorizontalDivider(thickness = 1.dp, color = colors.border)
            Column(modifier = Modifier.padding(horizontal = KistSpacing.cardPadH, vertical = KistSpacing.cardPadV)) {
                ProgressLine(record)
                Text(
                    text = record.raw.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.ink
                )
                if (showTags && record.derived.tags.isNotEmpty()) {
                    TagRow(record.derived.tags)
                }
            }
        }
    }
}

/** PDF / text / Markdown document: file name, then the AI summary or the opening lines of its text. */
@Composable
private fun FileIndexCard(
    record: MemoryRecord,
    showTags: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.recessed.copy(alpha = 0.45f))
                    .padding(horizontal = KistSpacing.cardPadH, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val ext = record.raw.mediaExtension?.uppercase()
                Text(
                    text = listOfNotNull(record.raw.code, "DOCUMENT", ext, record.raw.capturedDate).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
                SpaceInlineMarker(record.space)
            }
            HorizontalDivider(thickness = 1.dp, color = colors.border)
            Column(modifier = Modifier.padding(horizontal = KistSpacing.cardPadH, vertical = KistSpacing.cardPadV)) {
                ProgressLine(record)
                record.raw.mediaName?.let { name ->
                    Text(
                        text = name,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.ink,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                }
                Text(
                    text = fileCardText(record),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.ink,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
                if (showTags && record.derived.tags.isNotEmpty()) {
                    TagRow(record.derived.tags)
                }
            }
        }
    }
}

private fun fileCardText(record: MemoryRecord): String {
    val text = record.raw.text
    if (!CapturePlaceholders.isPlaceholder(text)) return text
    record.derived.summary
        ?.takeIf { it.isNotBlank() && record.derived.status == EnrichmentStatus.LLM_INDEXED }
        ?.let { return it }
    return record.derived.ocrText?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }
        ?.take(3)?.joinToString(" · ")?.takeIf { it.isNotEmpty() }
        ?: text
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagRow(tags: List<String>) {
    val colors = LocalKistColors.current
    FlowRow(
        modifier = Modifier.padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        tags.forEach { tag ->
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.recessed)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = tag,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
            }
        }
    }
}

@Composable
fun LocalMemoryThumbnail(file: File, modifier: Modifier = Modifier) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = file.absolutePath) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeFile(file.absolutePath, opts)?.asImageBitmap()
            }.getOrNull()
        }
    }
    val colors = LocalKistColors.current
    if (bitmap != null) {
        Image(
            bitmap = bitmap!!,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        Box(
            modifier = modifier.background(colors.recessed),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = file.name,
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted
            )
        }
    }
}

private fun statusLabel(status: EnrichmentStatus): String = when (status) {
    EnrichmentStatus.PENDING -> "INDEXING"
    EnrichmentStatus.INDEXED -> "INDEXED"
    EnrichmentStatus.OCR_INDEXED -> "OCR + INDEXED"
    EnrichmentStatus.LLM_INDEXED -> "AI + INDEXED"
    EnrichmentStatus.FAILED -> "RETRY"
}
