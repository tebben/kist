package io.github.tebben.kist.ui.components

import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.tebben.kist.core.model.SearchRank
import kotlin.math.roundToInt
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import io.github.tebben.kist.core.model.KistClock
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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.graphics.lerp
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryMarkdown
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.ui.theme.KistSpacing
import io.github.tebben.kist.ui.theme.LocalKistColors
import java.io.File
import java.time.LocalDate
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale
import java.time.temporal.ChronoUnit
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
fun SpaceInlineMarker(space: Space, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.labelSmall) {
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
            style = style,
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
    val head = sweep.animateFloat(
        initialValue = 0f,
        targetValue = METER_SEGMENTS.toFloat(),
        animationSpec = infiniteRepeatable(tween(durationMillis = 1_000, easing = LinearEasing)),
        label = "processing-meter-head"
    )
    // The sweep is read only while drawing, so each frame repaints five squares instead of recomposing the card.
    Canvas(modifier = modifier.size(width = 5.dp * METER_SEGMENTS + 3.dp * (METER_SEGMENTS - 1), height = 5.dp)) {
        val side = 5.dp.toPx()
        val step = side + 3.dp.toPx()
        val corner = CornerRadius(1.dp.toPx())
        val at = head.value
        repeat(METER_SEGMENTS) { index ->
            // Distance behind the moving head, wrapping around so the tail carries over.
            val behind = (at - index + METER_SEGMENTS) % METER_SEGMENTS
            val glow = (1f - behind / 3f).coerceIn(0f, 1f)
            drawRoundRect(
                color = if (glow > 0f) colors.signal.copy(alpha = 0.2f + 0.8f * glow) else colors.border,
                topLeft = Offset(index * step, 0f),
                size = Size(side, side),
                cornerRadius = corner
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
        record.raw.kind == MemoryKind.FACT -> FactIndexCard(record, showTags, onClick, modifier, slotShapeFor(record))
        record.mediaType == MediaType.RECEIPT -> ReceiptCard(record, showTags, onClick, modifier)
        record.raw.kind == MemoryKind.FILE -> FileIndexCard(record, showTags, onClick, modifier, slotShapeFor(record))
        else -> PhotoContactCard(record, mediaFile, showTags, onClick, onOpenMedia, modifier, slotShapeFor(record))
    }
}

/**
 * The slot's silhouette says what it holds: tickets a tear-off stub, recipes two ring-binder holes, other
 * documents a folded corner (receipts get their sawtooth in [ReceiptCard]); everything else the plain corner.
 */
@Composable
private fun slotShapeFor(record: MemoryRecord): Shape = when {
    record.mediaType == MediaType.TICKET -> rememberTicketStubShape()
    record.mediaType == MediaType.RECIPE -> rememberBinderShape()
    hasDogEar(record) -> rememberDogEarShape()
    else -> RoundedCornerShape(5.dp)
}

/** Documents (PDF, text, Markdown) that are not a ticket or recipe get the folded page corner. */
internal fun hasDogEar(record: MemoryRecord): Boolean =
    record.raw.kind == MemoryKind.FILE && record.mediaType != MediaType.TICKET &&
        record.mediaType != MediaType.RECIPE && record.mediaType != MediaType.RECEIPT

private val DOG_EAR = 13.dp

/** Page with its top-right corner folded over: the corner is cut on the diagonal, [DogEarFold] draws the flap. */
@Composable
fun rememberDogEarShape(fold: Dp = DOG_EAR, corner: Dp = 5.dp): Shape {
    val density = LocalDensity.current
    return remember(density, fold, corner) {
        val f = with(density) { fold.toPx() }
        val c = with(density) { corner.toPx() }
        object : Shape {
            override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
                val body = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(c))) }
                val cut = Path().apply {
                    moveTo(size.width - f, 0f)
                    lineTo(size.width, 0f)
                    lineTo(size.width, f)
                    close()
                }
                return Outline.Generic(Path.combine(PathOperation.Difference, body, cut))
            }
        }
    }
}

/** The folded flap of a dog-eared slot: a small filled triangle with hairline edges in the cut corner. */
@Composable
private fun DogEarFold(modifier: Modifier = Modifier) {
    val colors = LocalKistColors.current
    Canvas(modifier.size(DOG_EAR)) {
        val flap = Path().apply {
            moveTo(0f, 0f)
            lineTo(0f, size.height)
            lineTo(size.width, size.height)
            close()
        }
        drawPath(flap, colors.card)
        drawPath(flap, colors.border, style = Stroke(width = 1.dp.toPx()))
    }
}

/** Recipe card: two half-round ring-binder holes punched into the left edge. */
@Composable
fun rememberBinderShape(holeRadius: Dp = 4.dp, inset: Dp = 16.dp, corner: Dp = 5.dp): Shape {
    val density = LocalDensity.current
    return remember(density, holeRadius, inset, corner) {
        val r = with(density) { holeRadius.toPx() }
        val y = with(density) { inset.toPx() }
        val c = with(density) { corner.toPx() }
        object : Shape {
            override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
                val body = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(c))) }
                val holes = Path().apply {
                    addOval(Rect(center = Offset(0f, y), radius = r))
                    addOval(Rect(center = Offset(0f, size.height - y), radius = r))
                }
                return Outline.Generic(Path.combine(PathOperation.Difference, body, holes))
            }
        }
    }
}

/**
 * Ticket stub: a 5.dp rounded slot with two half-circle notches punched into the top and bottom edges,
 * lined up with the hairline between the number column and the content, like a tear-off ticket.
 */
@Composable
fun rememberTicketStubShape(notchX: Dp = 64.dp, notchRadius: Dp = 7.dp, corner: Dp = 5.dp): Shape {
    val density = LocalDensity.current
    return remember(density, notchX, notchRadius, corner) {
        val x = with(density) { notchX.toPx() }
        val r = with(density) { notchRadius.toPx() }
        val c = with(density) { corner.toPx() }
        object : Shape {
            override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
                val body = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(c))) }
                val notches = Path().apply {
                    addOval(Rect(center = Offset(x, 0f), radius = r))
                    addOval(Rect(center = Offset(x, size.height), radius = r))
                }
                return Outline.Generic(Path.combine(PathOperation.Difference, body, notches))
            }
        }
    }
}

/**
 * Search rank of the slot being drawn, set by the Vault around each hit. A slot with a rank shows a
 * five-block relevance meter under its number and which index found it (FTS / VEC / PIX) on its meta line.
 */
val LocalSearchRank = staticCompositionLocalOf<SearchRank?> { null }

internal const val SCORE_BLOCKS = 5

/** How many of the [SCORE_BLOCKS] light up for a 0..1 relevance; a hit always shows at least one. */
internal fun litScoreBlocks(relevance: Double): Int =
    (relevance * SCORE_BLOCKS).roundToInt().coerceIn(1, SCORE_BLOCKS)

/** Relevance meter in the number column, so it sits in the same place with or without a thumbnail. */
@Composable
private fun ScoreBlocks(relevance: Double, modifier: Modifier = Modifier) {
    val colors = LocalKistColors.current
    val lit = litScoreBlocks(relevance)
    Row(
        modifier = modifier.semantics { contentDescription = "Match $lit of $SCORE_BLOCKS" },
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        repeat(SCORE_BLOCKS) { index ->
            Box(
                modifier = Modifier
                    .size(width = 7.dp, height = 5.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(if (index < lit) colors.find else colors.border)
            )
        }
    }
}

/** LCD-style index word on a hit's meta line: lit when that index found the memory, ghosted when not. */
@Composable
private fun MatchWord(label: String, lit: Boolean) {
    val colors = LocalKistColors.current
    Text(
        text = label,
        style = MetaStyle(),
        fontWeight = FontWeight.Bold,
        color = if (lit) colors.find else colors.border,
        maxLines = 1
    )
}

private val UNIFORM_SLOT_HEIGHT = 80.dp

/**
 * Unibody OP-1 memory slot: uniform 80.dp rack height on Stream and Vault so every entry (1-line note,
 * 80×80 square photo slide, receipt, PDF, or e-ticket) keeps crisp physical rhythm. Top Space LED dot
 * aligns dead-level with the meta row across the seam; upcoming/ticket events render inline in the meta row.
 */
@Composable
private fun MemorySlot(
    record: MemoryRecord,
    typeLabel: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Op1TileCorner),
    bottomInset: Dp = 0.dp,
    dogEar: Boolean = false,
    isAiCaption: Boolean = false,
    fixedHeight: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    body: @Composable () -> Unit
) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    val progress = progressLabel(record)
    val rank = LocalSearchRank.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val plateColor = if (pressed) palette.pressedHi else palette.tileAlt
    val rowBg = palette.seam

    // Drop redundant "PHOTO" / "IMAGE" type noise when a photo slide is already displayed on the right.
    val visibleType = typeLabel?.takeUnless { trailing != null && (it == "PHOTO" || it == "IMAGE") }
    val inlineEvent = slotEventDate(record)
        ?: EventDate.upcoming(record.derived.eventDates, KistClock.today()).firstOrNull()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(rowBg)
            .padding(bottom = Op1SeamWidth)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        val isLight = palette.tileFlat.luminance() > 0.5f
        val rowHeightModifier = if (fixedHeight && progress == null) {
            Modifier.height(UNIFORM_SLOT_HEIGHT)
        } else {
            Modifier.height(IntrinsicSize.Min).heightIn(min = UNIFORM_SLOT_HEIGHT)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(rowHeightModifier)
                .padding(bottom = bottomInset),
            horizontalArrangement = Arrangement.spacedBy(Op1SeamWidth)
        ) {
            // Single unified anodized memory plate: left 52.dp numeral zone + CNC-milled inset vertical
            // groove (10.dp gap top & bottom) + smooth content area.
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(Op1TileCorner))
                    .background(plateColor)
                    .op1TopCatchlight(isLight)
            ) {
                // Subtle bead-blasted anodized numeral index bay on the left of the unified plate right
                // up to the CNC vertical groove, keeping the right reading zone completely smooth.
                Box(
                    modifier = Modifier
                        .width(52.dp)
                        .fillMaxHeight()
                        .background(Color.Black.copy(alpha = if (isLight) 0.024f else 0.11f))
                        .op1MicroGrain(if (isLight) 0.06f else 0.048f)
                ) {
                    val number = slotNumber(record.raw.code)
                    val numStyle = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp)
                    // Always dead-centered vertically and stamped/recessed into the anodized metal plate:
                    // calm, legible sunken anodized ink matching the day dividers without looking raised.
                    Op1RecessedText(
                        text = number,
                        style = numStyle,
                        color = when {
                            progress != null -> colors.signal
                            isLight -> palette.ink.copy(alpha = 0.50f)
                            else -> palette.ink.copy(alpha = 0.36f)
                        },
                        deep = false,
                        isLight = isLight,
                        modifier = Modifier.align(Alignment.Center)
                    )
                    if (rank != null) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 5.dp)
                        ) {
                            ScoreBlocks(rank.relevance)
                        }
                    }
                }

                // Inset CNC-milled vertical groove stopping 10.dp short of top & bottom so the numeral bay
                // and reading area unmistakably read as one solid machined cartridge plate.
                Row(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(vertical = 10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(0.5.dp))
                            .background(Color.Black.copy(alpha = if (isLight) 0.22f else 0.72f))
                    )
                    Box(
                        modifier = Modifier
                            .width(0.75.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(0.5.dp))
                            .background(Color.White.copy(alpha = if (isLight) 0.78f else 0.11f))
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    if (dogEar && trailing == null) DogEarFold(Modifier.align(Alignment.TopEnd))
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 12.dp, end = 13.dp, top = 4.dp, bottom = if (footer != null) 5.dp else 7.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        // Header row pinned at top = 4.dp (height 12.dp, center y = 10.dp) — dead-level with the high Space LED dot.
                        val spaceColor = Color(record.space.colorHex)
                        val isFiledSpace = !record.space.code.equals("INBOX", ignoreCase = true)
                        val filedSpaceTint = lerp(
                            spaceColor,
                            if (isLight) palette.ink else Color.White,
                            if (isLight) 0.28f else 0.35f
                        )
                        val placeLabel = PlaceLabels.display(record)
                        val pinTint = colors.ledGreen.copy(alpha = if (isLight) 0.85f else 0.78f)
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                if (inlineEvent != null) {
                                    InlineEventBadge(inlineEvent)
                                    if (placeLabel != null) {
                                        Text(
                                            text = buildAnnotatedString {
                                                withStyle(SpanStyle(color = pinTint)) { append("◎ ") }
                                                append(placeLabel.uppercase())
                                            },
                                            style = MetaStyle(),
                                            color = palette.inkMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                    }
                                } else {
                                    Text(
                                        text = buildAnnotatedString {
                                            append(compactSlotStamp(record.raw.capturedDate, record.raw.capturedTime).uppercase())
                                            visibleType?.let { append(" · $it") }
                                            if (placeLabel != null) {
                                                append("  ")
                                                withStyle(SpanStyle(color = pinTint)) { append("◎ ") }
                                                append(placeLabel.uppercase())
                                            }
                                        },
                                        style = MetaStyle(),
                                        color = palette.inkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                }
                                if (isAiCaption) {
                                    Text(
                                        text = "· AI",
                                        style = MetaStyle(),
                                        color = colors.signal.copy(alpha = 0.85f),
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                            }
                            if (rank != null) {
                                MatchWord("FTS", lit = rank.keywordMatch)
                                MatchWord("VEC", lit = rank.semanticScore != null)
                                if (rank.photoScore != null) MatchWord("PIX", lit = true)
                            } else {
                                Text(
                                    text = record.space.code,
                                    style = MetaStyle(),
                                    color = if (isFiledSpace) filedSpaceTint else palette.inkMuted.copy(alpha = 0.72f),
                                    fontWeight = if (isFiledSpace) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                        ProgressLine(record)
                        Box(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                body()
                            }
                        }
                        if (footer != null) {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(top = 1.dp),
                                contentAlignment = Alignment.BottomStart
                            ) {
                                footer()
                            }
                        }
                    }
                }
            }

            if (trailing != null) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(Op1TileCorner))
                        .background(palette.mediaWell)
                        .border(0.5.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(Op1TileCorner))
                ) {
                    trailing()
                    if (dogEar) DogEarFold(Modifier.align(Alignment.TopEnd))
                }
            }
        }
    }
}

/**
 * Compact inline OLED event badge tucked directly into the slot's top header row (zero extra vertical
 * line) so tickets and upcoming appointments stay uniform in height with every other memory slot.
 */
@Composable
private fun InlineEventBadge(event: EventDate) {
    val colors = LocalKistColors.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(2.5.dp))
            .background(colors.display)
            .padding(horizontal = 5.dp, vertical = 1.5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(4.dp)
                .clip(CircleShape)
                .background(colors.signal)
        )
        Text(
            text = "${event.label} · ${event.date.dayOfWeek.getDisplayName(DateTextStyle.SHORT, Locale.ENGLISH).uppercase()}",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, letterSpacing = 0.4.sp),
            color = colors.displayInk,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

/** A ticket's event: its soonest upcoming date, else the latest one already past; `null` for other types. */
internal fun slotEventDate(record: MemoryRecord, today: LocalDate = KistClock.today()): EventDate? {
    if (record.mediaType != MediaType.TICKET) return null
    val dates = record.derived.eventDates
    return EventDate.upcoming(dates, today).firstOrNull() ?: dates.maxOrNull()
}

/** Stand-in for a thumbnail on file slots: stamped anodized tab with file glyph & recessed extension. */
@Composable
private fun FileTile(extension: String?) {
    val palette = op1Palette()
    val isLight = palette.tileFlat.luminance() > 0.5f
    Column(
        modifier = Modifier
            .width(80.dp)
            .fillMaxHeight()
            .background(palette.mediaWell)
            .op1MicroGrain(if (isLight) 0.055f else 0.042f)
            .op1TopCatchlight(isLight),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)
    ) {
        FileGlyph(color = palette.ink.copy(alpha = 0.80f), size = 20.dp)
        Op1RecessedText(
            text = extension?.uppercase() ?: "FILE",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.6.sp),
            color = palette.inkMuted.copy(alpha = if (isLight) 0.78f else 0.72f),
            fontWeight = FontWeight.Bold,
            isLight = isLight
        )
    }
}

/**
 * Slot date: relative while it is recent, the ISO date once it is not. Time only where it helps tell
 * today's and yesterday's entries apart; the inspector always shows the full `YYYY-MM-DD HH:mm`.
 * `today 19:26` · `yesterday 08:10` · `3D AGO` · `2W AGO` · `2026-10-03`.
 */
internal fun relativeStamp(date: String, time: String, today: LocalDate = KistClock.today()): String {
    val day = runCatching { LocalDate.parse(date) }.getOrNull() ?: return "$date $time"
    val days = ChronoUnit.DAYS.between(day, today)
    return when {
        days < 0 -> date
        days == 0L -> "today $time"
        days == 1L -> "yesterday $time"
        days < 7 -> "${days}D AGO"
        days < 28 -> "${days / 7}W AGO"
        else -> date
    }
}

/**
 * Quiet slot timestamp for day-grouped tape slots: since `TODAY` / `YESTERDAY` already live on the day track
 * bar above, today and yesterday show just `HH:mm` without repeating the word on every card.
 */
private fun compactSlotStamp(date: String, time: String, today: LocalDate = KistClock.today()): String {
    val day = runCatching { LocalDate.parse(date) }.getOrNull() ?: return "$date $time"
    val days = ChronoUnit.DAYS.between(day, today)
    return when {
        days < 0 -> date
        days == 0L || days == 1L -> time
        days < 7 -> "${days}D AGO"
        days < 28 -> "${days / 7}W AGO"
        else -> date
    }
}

/** Uniform rack slots preview at most 2 crisp lines; the full text lives in the inspector. */
private const val SLOT_TEXT_LINES = 2

/** Source lines and characters a three-line slot preview reads; enough after markdown symbols are dropped. */
private const val SLOT_PREVIEW_MAX_LINES = 24
private const val SLOT_PREVIEW_MAX_CHARS = 1_200

/**
 * Plain preview of the start of [text] for a slot, kept across recompositions. Long notes, recipes and PDF text
 * used to be parsed and laid out whole every time a card scrolled into view, only to show three lines.
 */
@Composable
private fun rememberSlotPreview(text: String): String = remember(text) { slotPreview(text) }

internal fun slotPreview(text: String): String {
    val head = text.lineSequence().take(SLOT_PREVIEW_MAX_LINES).joinToString("\n").take(SLOT_PREVIEW_MAX_CHARS)
    return MemoryMarkdown.preview(head)
}

/** Slot meta line: smaller than labels, all caps (`■ INBOX  TODAY 19:36 · PHOTO`). */
@Composable
private fun MetaStyle(): TextStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, letterSpacing = 0.7.sp)

/** Four-to-five letter type codes for the slot column, like labels on a hardware panel. */
internal fun shortType(type: MediaType): String = when (type) {
    MediaType.PHOTO -> "PHOTO"
    MediaType.SCREENSHOT -> "SCRN"
    MediaType.RECEIPT -> "RCPT"
    MediaType.TICKET -> "TCKT"
    MediaType.RECIPE -> "COOK"
    MediaType.DOCUMENT -> "DOC"
}

/** `MEM·005` -> `005`. */
internal fun slotNumber(code: String): String = code.substringAfterLast('·').substringAfterLast(' ').ifBlank { code }

@Composable
private fun PhotoContactCard(
    record: MemoryRecord,
    mediaFile: File?,
    showTags: Boolean,
    onClick: () -> Unit,
    onOpenMedia: (() -> Unit)?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(5.dp)
) {
    val isAiCaption = CapturePlaceholders.isPlaceholder(record.raw.text) &&
        record.derived.status == EnrichmentStatus.LLM_INDEXED &&
        !record.derived.summary.isNullOrBlank()
    val tagFooter: (@Composable () -> Unit)? = if (showTags && record.derived.tags.isNotEmpty()) {
        { SlotTagStrip(record.derived.tags) }
    } else null
    MemorySlot(
        record = record,
        shape = shape,
        typeLabel = record.mediaType?.let(::shortType) ?: "IMAGE",
        onClick = onClick,
        modifier = modifier,
        isAiCaption = isAiCaption,
        fixedHeight = true,
        footer = tagFooter,
        trailing = if (mediaFile != null) {
            {
                Box(
                    modifier = Modifier
                        .width(80.dp)
                        .fillMaxHeight()
                        .clickable(onClick = onOpenMedia ?: onClick)
                ) {
                    LocalMemoryThumbnail(
                        file = mediaFile,
                        modifier = Modifier.matchParentSize()
                    )
                }
            }
        } else null
    ) {
        SlotPreviewText(
            text = rememberSlotPreview(imageCardText(record)),
            maxLines = if (tagFooter != null) 1 else SLOT_TEXT_LINES
        )
    }
}

/**
 * Renders a slot preview inside the uniform 76.dp rack slot:
 * - Short single-line notes (`Pan`, `Hallo dit is een test`) use slightly fuller 15.5.sp Medium weight
 *   so 1-line entries feel confident and balanced, never hollow.
 * - Multi-line notes use crisp 14.sp / 19.sp with gentle Medium first-line hierarchy when explicit
 *   line breaks are present.
 */
@Composable
private fun SlotPreviewText(text: String, maxLines: Int) {
    val colors = LocalKistColors.current
    val nl = text.indexOf('\n')
    val compactBody = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, lineHeight = 20.sp)
    when {
        nl in 1 until text.lastIndex -> {
            val annotated = remember(text, colors.ink) {
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = colors.ink)) {
                        append(text.substring(0, nl))
                    }
                    withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = colors.ink.copy(alpha = 0.78f))) {
                        append(text.substring(nl))
                    }
                }
            }
            Text(
                text = annotated,
                style = compactBody,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis
            )
        }
        text.length <= 34 -> {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 15.5.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = colors.ink,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis
            )
        }
        else -> {
            Text(
                text = text,
                style = compactBody,
                color = colors.ink,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private val RECEIPT_AMOUNT = Regex("""^(?:[€$£]|CHF)?\s?\d{1,3}(?:[.\s]?\d{3})*,\d{2}$""")

private val TRAILING_AMOUNT = Regex("""^([^\n]*\S)\s+((?:[€$£]|CHF)\s?\d{1,3}(?:[.\s]?\d{3})*,\d{2})$""")

/**
 * `Albert Heijn · € 23,47 · 2026-12-16` -> (`Albert Heijn · 2026-12-16`, `€ 23,47`). A line without an amount
 * segment, or one that is only an amount, comes back unchanged with a `null` total.
 */
internal fun splitReceiptTotal(facts: String): Pair<String, String?> {
    val parts = facts.split(" · ")
    val index = parts.indexOfFirst { RECEIPT_AMOUNT.matches(it.trim()) }
    if (index >= 0 && parts.size > 1) {
        return parts.filterIndexed { i, _ -> i != index }.joinToString(" · ") to parts[index].trim()
    }
    // A one-line note that ends in a priced amount: `Albert Heijn groceries € 23,47`.
    TRAILING_AMOUNT.matchEntire(facts.trim())?.let { return it.groupValues[1] to it.groupValues[2] }
    return facts to null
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
    val tagFooter: (@Composable () -> Unit)? = if (showTags && record.derived.tags.isNotEmpty()) {
        { SlotTagStrip(record.derived.tags) }
    } else null
    MemorySlot(
        record = record,
        typeLabel = if (record.raw.kind == MemoryKind.FILE) "RCPT·PDF" else "RCPT",
        onClick = onClick,
        modifier = modifier,
        shape = rememberPerforatedReceiptShape(),
        fixedHeight = true,
        footer = tagFooter
    ) {
        // The total reads off on the right like a till display; store stays cleanly in Geist Sans Medium on the left.
        val (rawFactsLine, total) = splitReceiptTotal(record.derived.structuredFacts ?: record.raw.text)
        // Drop redundant capture date suffix (`· 2026-12-18`) when already shown on the day track bar above.
        val storeLine = rawFactsLine
            .split(" · ")
            .map(String::trim)
            .filter { it.isNotEmpty() && it != record.raw.capturedDate }
            .joinToString(" · ")
            .ifBlank { rawFactsLine }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = storeLine,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 20.sp),
                color = colors.ink,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (total != null) {
                Text(
                    text = total,
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 17.sp),
                    color = colors.ledGreen,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        val facts = record.derived.structuredFacts
        if (tagFooter == null && facts != null && record.raw.text.isNotBlank() && !facts.contains(record.raw.text.trim())) {
            Text(
                text = remember(record.raw.text) { MemoryMarkdown.preview(record.raw.text) },
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 16.5.sp),
                color = colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun FactIndexCard(
    record: MemoryRecord,
    showTags: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(5.dp)
) {
    val tagFooter: (@Composable () -> Unit)? = if (showTags && record.derived.tags.isNotEmpty()) {
        { SlotTagStrip(record.derived.tags) }
    } else null
    // Plain notes carry no type code; a note that reads like a recipe shows COOK.
    MemorySlot(
        record = record,
        shape = shape,
        typeLabel = record.mediaType?.let(::shortType),
        onClick = onClick,
        modifier = modifier,
        fixedHeight = true,
        footer = tagFooter
    ) {
        SlotPreviewText(
            // Slots stay plain: markdown symbols dropped, list lines kept (`· melk`), cut cleanly inside the rack slot.
            text = rememberSlotPreview(record.raw.text),
            maxLines = if (tagFooter != null) 1 else SLOT_TEXT_LINES
        )
    }
}

/** PDF / text / Markdown document: file name, then the AI summary or the opening lines of its text. */
@Composable
private fun FileIndexCard(
    record: MemoryRecord,
    showTags: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(5.dp)
) {
    val colors = LocalKistColors.current
    val hasUserNote = record.raw.text.isNotBlank() && !CapturePlaceholders.isPlaceholder(record.raw.text)
    val tagFooter: (@Composable () -> Unit)? = if (showTags && record.derived.tags.isNotEmpty()) {
        { SlotTagStrip(record.derived.tags) }
    } else null
    MemorySlot(
        record = record,
        shape = shape,
        typeLabel = listOfNotNull(record.mediaType?.let(::shortType) ?: "DOC", record.raw.mediaExtension?.uppercase())
            .distinct().joinToString(" · "),
        onClick = onClick,
        modifier = modifier,
        dogEar = hasDogEar(record),
        fixedHeight = true,
        footer = tagFooter,
        trailing = { FileTile(record.raw.mediaExtension) }
    ) {
        if (hasUserNote) {
            // User's own description leads cleanly in the uniform 76.dp slot; the PDF tile names the format
            // and the full raw filename lives in the Inspector.
            SlotPreviewText(
                text = rememberSlotPreview(record.raw.text),
                maxLines = if (tagFooter != null) 1 else SLOT_TEXT_LINES
            )
        } else {
            record.raw.mediaName?.let { name ->
                Text(
                    text = name,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.ink,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (tagFooter == null) {
                Text(
                    text = rememberSlotPreview(fileCardText(record)),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 19.sp),
                    color = colors.ink.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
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
    // A PDF's text layer can run to many pages; only the first three non-empty lines are needed.
    return record.derived.ocrText?.lineSequence()?.map { it.trim() }?.filter { it.isNotEmpty() }
        ?.take(3)?.joinToString(" · ")?.takeIf { it.isNotEmpty() }
        ?: text
}

/**
 * Single-line flush-left inline tag strip for Vault cards: keeps every Vault slot compact and cleanly
 * aligned with the body copy instead of wrapping multi-line chips.
 */
@Composable
private fun SlotTagStrip(tags: List<String>) {
    val palette = op1Palette()
    val summary = remember(tags) {
        val visible = tags.take(3)
        val extra = tags.size - visible.size
        buildString {
            append(visible.joinToString("  "))
            if (extra > 0) append("  +$extra")
        }
    }
    Text(
        text = summary,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 12.sp, letterSpacing = 0.3.sp),
        color = palette.inkMuted.copy(alpha = 0.78f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagRow(tags: List<String>) {
    val palette = op1Palette()
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        tags.forEach { tag ->
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(3.dp))
                    .background(palette.mediaWell)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = tag,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 13.sp),
                    color = palette.inkMuted
                )
            }
        }
    }
}

@Composable
fun LocalMemoryThumbnail(
    file: File,
    modifier: Modifier = Modifier,
    maxSidePx: Int = ThumbnailCache.THUMB_MAX_SIDE_PX,
    contentScale: ContentScale = ContentScale.Crop
) {
    val cacheKey = ThumbnailCache.keyFor(file, maxSidePx)
    val exactHit = ThumbnailCache.get(cacheKey)
    val previewHit = if (exactHit == null && maxSidePx > ThumbnailCache.THUMB_MAX_SIDE_PX) {
        ThumbnailCache.get(ThumbnailCache.keyFor(file, ThumbnailCache.THUMB_MAX_SIDE_PX))
    } else {
        null
    }
    val loaded by produceState(initialValue = exactHit ?: previewHit, key1 = cacheKey) {
        val cached = ThumbnailCache.get(cacheKey)
        if (cached != null) {
            value = cached
        } else {
            value = previewHit
            ThumbnailCache.load(file, maxSidePx, cacheKey)?.let { value = it }
        }
    }
    val bitmap = exactHit ?: loaded
    val colors = LocalKistColors.current
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = contentScale,
            modifier = modifier
        )
    } else {
        Box(
            modifier = modifier.background(colors.recessed),
            contentAlignment = Alignment.Center
        ) {
            GalleryGlyph(color = colors.muted.copy(alpha = 0.45f), size = 18.dp)
        }
    }
}
