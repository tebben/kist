package io.github.tebben.kist.ui.components

import android.graphics.BitmapFactory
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import io.github.tebben.kist.core.model.EnrichmentStatus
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

@Composable
fun MemoryCardView(
    record: MemoryRecord,
    mediaFile: File?,
    showTags: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    when (record.raw.kind) {
        MemoryKind.RECEIPT -> ReceiptCard(record, showTags, onClick, modifier)
        MemoryKind.PHOTO -> PhotoContactCard(record, mediaFile, showTags, onClick, modifier)
        MemoryKind.FACT -> FactIndexCard(record, showTags, onClick, modifier)
    }
}

@Composable
private fun PhotoContactCard(
    record: MemoryRecord,
    mediaFile: File?,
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
            if (mediaFile != null) {
                LocalMemoryThumbnail(
                    file = mediaFile,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(132.dp)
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
                Text(
                    text = record.raw.rawText,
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
                Text(
                    text = "${record.raw.code} · RECEIPT · ${statusLabel(record.derived.status)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
                SpaceInlineMarker(record.space)
            }
            Spacer(Modifier.height(5.dp))
            Text(
                text = record.derived.structuredFacts ?: record.raw.rawText,
                style = MaterialTheme.typography.labelMedium,
                color = colors.ink,
                fontWeight = FontWeight.Bold
            )
            if (record.derived.structuredFacts != null && record.raw.rawText.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${record.raw.capturedDate} · ${record.raw.rawText}",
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
                    .padding(horizontal = KistSpacing.cardPadH, vertical = 6.dp),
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
                Text(
                    text = record.raw.rawText,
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MemoryInspectorSheet(
    record: MemoryRecord,
    spaces: List<Space>,
    mediaFile: File?,
    onAssignSpace: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalKistColors.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.canvas,
        contentColor = colors.ink
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${record.raw.code} · INSPECTOR",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.ink,
                    fontWeight = FontWeight.Bold
                )
                SpaceInlineMarker(record.space)
            }

            // Immutable Raw Layer
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.card)
                    .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                    .padding(11.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = "RAW LAYER (IMMUTABLE SOURCE)",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.ledGreen,
                    fontWeight = FontWeight.Bold
                )
                if (mediaFile != null) {
                    LocalMemoryThumbnail(
                        file = mediaFile,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .clip(RoundedCornerShape(6.dp))
                    )
                }
                Text(text = record.raw.rawText, style = MaterialTheme.typography.bodyMedium, color = colors.ink)
                Text(
                    text = "CAPTURED: ${record.raw.capturedDate} ${record.raw.capturedTime}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
                record.raw.exifLocation?.let { loc ->
                    Text(text = "EXIF: $loc", style = MaterialTheme.typography.labelSmall, color = colors.muted)
                }
                Text(
                    text = "ASSET: ${record.raw.mediaRelPath ?: "text-only"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
            }

            // Re-indexable Derived Layer
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.card)
                    .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "DERIVED INDEX LAYER (RE-INDEXABLE)",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.signal,
                        fontWeight = FontWeight.Bold
                    )
                    if (record.derived.isSpaceUserLocked) {
                        Text(
                            text = "SPACE LOCKED",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.muted
                        )
                    }
                }
                record.derived.ocrText?.let { ocr ->
                    Text(text = "OCR: $ocr", style = MaterialTheme.typography.labelSmall, color = colors.ink)
                }
                record.derived.summary?.let { summary ->
                    Text(text = "Summary: $summary", style = MaterialTheme.typography.bodyMedium, color = colors.ink)
                }
                record.derived.structuredFacts?.let { facts ->
                    Text(text = "Facts: $facts", style = MaterialTheme.typography.labelSmall, color = colors.muted)
                }
                if (record.derived.tags.isNotEmpty()) {
                    TagRow(record.derived.tags)
                }
                Text(
                    text = "PIPELINE v${record.derived.pipelineVersion} · ${record.derived.modelId}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
            }

            // Assign / Override Space
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.card)
                    .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Text(
                    text = "ASSIGN SPACE",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    fontWeight = FontWeight.Bold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    spaces.forEach { space ->
                        val selected = space.id == record.space.id
                        Surface(
                            modifier = Modifier.clickable { onAssignSpace(space.id) },
                            shape = RoundedCornerShape(7.dp),
                            color = if (selected) colors.chipActiveBg else colors.recessed,
                            border = BorderStroke(1.dp, if (selected) colors.chipActiveBg else colors.border)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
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
                                    text = space.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) colors.chipActiveInk else colors.ink
                                )
                            }
                        }
                    }
                }
            }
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
