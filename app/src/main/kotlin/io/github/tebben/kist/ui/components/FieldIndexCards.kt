package io.github.tebben.kist.ui.components

import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.tebben.kist.core.model.GeoMath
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
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.graphics.lerp
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.EnrichmentStage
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
        record.raw.kind == MemoryKind.FACT -> FactIndexCard(record, showTags, onClick, modifier)
        record.mediaType == MediaType.RECEIPT -> ReceiptCard(record, showTags, onClick, modifier)
        record.raw.kind == MemoryKind.FILE -> FileIndexCard(record, showTags, onClick, modifier)
        else -> PhotoContactCard(record, mediaFile, showTags, onClick, onOpenMedia, modifier)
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

private val UNIFORM_SLOT_HEIGHT = 80.dp

/**
 * Unibody OP-1 memory slot, uniform 80.dp on Stream and Vault. Two tiles in the seam grid: a square lead tile on
 * the left that says what the memory is at a glance (the photo itself, or a bead-blasted data block carrying the
 * one fact that matters: a receipt total, an event date, the file format), and the plate on the right with one
 * header row (time · place, Space) anchored at the top and the title right under it. No slot number: the
 * inspector shows it. [footer] (Vault tags) sits on the plate's bottom edge.
 */
@Composable
internal fun MemorySlot(
    record: MemoryRecord,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    lead: @Composable BoxScope.() -> Unit,
    footer: (@Composable () -> Unit)? = null,
    /** Replaces the default `HH:mm  ◎ PLACE · SPACE` header row. */
    header: (@Composable () -> Unit)? = null,
    body: @Composable () -> Unit
) {
    val palette = op1Palette()
    val progress = progressLabel(record)
    val rank = LocalSearchRank.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val plateColor = if (pressed) palette.pressedHi else palette.tileAlt
    val isLight = palette.tileFlat.luminance() > 0.5f

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.seam)
            .padding(bottom = Op1SeamWidth)
            .height(UNIFORM_SLOT_HEIGHT)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(Op1SeamWidth)
    ) {
        Box(
            modifier = Modifier
                .width(UNIFORM_SLOT_HEIGHT)
                .fillMaxHeight()
                .clip(RoundedCornerShape(Op1TileCorner))
                .background(palette.mediaWell)
        ) {
            lead()
            if (progress != null) ProcessingVeil(progress)
            if (rank != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.62f))
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    ScoreBlocks(rank.relevance)
                }
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(Op1TileCorner))
                .background(plateColor)
                .op1TopCatchlight(isLight)
                .padding(start = 12.dp, end = 12.dp, top = 9.dp, bottom = 8.dp)
        ) {
            if (header != null) header() else SlotHeaderRow(record, palette, isLight, rank?.distanceMeters)
            Spacer(Modifier.height(6.dp))
            body()
            if (footer != null) {
                Spacer(Modifier.weight(1f))
                footer()
            }
        }
    }
}

/**
 * `22:10  ◎ DEN HAAG` on the left, the Space as a small colour square and its code on the right. A Vault hit that a
 * place in the query lifted ("near Den Haag") adds its distance to that place: `◎ LEIDSCHENDAM, NL · 4,2 KM`.
 */
@Composable
private fun SlotHeaderRow(record: MemoryRecord, palette: Op1Palette, isLight: Boolean, distanceMeters: Double? = null) {
    val colors = LocalKistColors.current
    val placeLabel = PlaceLabels.display(record)
    val pinTint = colors.ledGreen.copy(alpha = if (isLight) 0.85f else 0.78f)
    val photoEvent = if (record.raw.mediaRelPath != null && record.raw.kind != MemoryKind.FILE) slotEvent(record) else null
    Row(
        modifier = Modifier.fillMaxWidth().height(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (photoEvent != null) InlineEventBadge(photoEvent)
            Text(
                text = buildAnnotatedString {
                    if (photoEvent == null) append(compactSlotStamp(record.raw.capturedDate, record.raw.capturedTime).uppercase())
                    if (placeLabel != null) {
                        if (photoEvent == null) append("  ")
                        withStyle(SpanStyle(color = pinTint)) { append("◎ ") }
                        append(placeLabel.uppercase())
                        if (distanceMeters != null) {
                            withStyle(SpanStyle(color = pinTint)) { append(" · ${GeoMath.formatDistance(distanceMeters)}") }
                        }
                    }
                },
                style = MetaStyle(),
                color = palette.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        // A memory that could not be read is not searchable; say so quietly. The inspector has the why and RE-INDEX at the top.
        if (record.derived.failure?.stage == EnrichmentStage.INDEX) {
            Text(
                text = "READ FAILED",
                style = MetaStyle(),
                color = colors.signal,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
        SpaceMark(record.space, palette)
    }
}

/** Space as a 5.dp colour square plus its code in quiet ink; Inbox shows only the word. */
@Composable
internal fun SpaceMark(space: Space, palette: Op1Palette) {
    val isInbox = space.code.equals("INBOX", ignoreCase = true)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (!isInbox) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(Color(space.colorHex))
            )
        }
        Text(
            text = space.code,
            style = MetaStyle(),
            color = palette.inkMuted.copy(alpha = if (isInbox) 0.62f else 0.9f),
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

/** Darkens the lead tile while OCR / AI still works on the memory and shows the orange level meter on it. */
@Composable
private fun BoxScope.ProcessingVeil(label: String) {
    val colors = LocalKistColors.current
    Column(
        modifier = Modifier
            .matchParentSize()
            .background(op1Palette().mediaWell.copy(alpha = 0.94f)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)
    ) {
        ProcessingMeter()
        Text(
            text = label.removeSuffix("…"),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 7.5.sp, letterSpacing = 0.8.sp),
            color = colors.signal,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

/** Bead-blasted anodized data block that fills the lead tile; children sit centred like a stamped readout. */
@Composable
internal fun BoxScope.DataBlock(content: @Composable ColumnScope.() -> Unit) {
    val palette = op1Palette()
    val isLight = palette.tileFlat.luminance() > 0.5f
    Column(
        modifier = Modifier
            .matchParentSize()
            .background(palette.mediaWell)
            .op1MicroGrain(if (isLight) 0.055f else 0.042f)
            .op1TopCatchlight(isLight),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        content = content
    )
}

@Composable
internal fun DataLabel(text: String, color: Color? = null) {
    val palette = op1Palette()
    val isLight = palette.tileFlat.luminance() > 0.5f
    Op1RecessedText(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, letterSpacing = 0.9.sp),
        color = color ?: palette.inkMuted.copy(alpha = if (isLight) 0.78f else 0.72f),
        fontWeight = FontWeight.Bold,
        isLight = isLight
    )
}

/** Glyph + recessed type word: notes, documents, receipts without a readable total. */
@Composable
private fun BoxScope.GlyphBlock(label: String, glyph: @Composable (Color) -> Unit) {
    val palette = op1Palette()
    DataBlock {
        glyph(palette.ink.copy(alpha = 0.72f))
        Spacer(Modifier.height(3.dp))
        DataLabel(label)
    }
}

/** Receipt total as the tile's readout: `€950` in green Exo 2 with the cents raised small beside it. */
@Composable
private fun BoxScope.PriceBlock(total: String, label: String) {
    val colors = LocalKistColors.current
    val (main, cents) = splitCents(total)
    DataBlock {
        DataLabel(label)
        Text(
            text = buildAnnotatedString {
                append(main)
                if (cents != null) {
                    withStyle(SpanStyle(fontSize = 10.sp, baselineShift = BaselineShift(0.55f))) { append(cents) }
                }
            },
            style = MaterialTheme.typography.titleLarge.copy(fontSize = if (main.length > 6) 16.sp else 20.sp, lineHeight = 22.sp),
            color = colors.ledGreen,
            maxLines = 1,
            softWrap = false
        )
    }
}

/** `€ 950,09` -> (`€950`, `,09`); amounts without cents stay whole. */
internal fun splitCents(total: String): Pair<String, String?> {
    val compact = total.replace(" ", "")
    val comma = compact.lastIndexOf(',')
    return if (comma > 0 && compact.length - comma == 3) compact.substring(0, comma) to compact.substring(comma) else compact to null
}

/** Calendar readout for an event: weekday (or TODAY) over the day number and `DEC 20:00`; orange only while ahead. */
@Composable
private fun BoxScope.EventBlock(event: EventDate) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    val today = KistClock.today()
    val openDay = LocalOpenEventDay.current
    val upcoming = !event.date.isBefore(today)
    val top = when {
        event.date == today -> "TODAY"
        else -> event.date.dayOfWeek.getDisplayName(DateTextStyle.SHORT, Locale.ENGLISH).uppercase()
    }
    val month = event.date.month.getDisplayName(DateTextStyle.SHORT, Locale.ENGLISH).uppercase()
    DataBlock {
        DataLabel(top, color = if (upcoming) colors.signal else null)
        Text(
            text = event.date.dayOfMonth.toString(),
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 26.sp, lineHeight = 27.sp),
            color = if (upcoming) palette.ink else palette.inkMuted,
            maxLines = 1
        )
        // Within the coming year the time helps; further out (a passport expiry) the year matters more.
        val far = event.date.isAfter(today.plusMonths(11)) || event.date.year < today.year
        DataLabel(listOfNotNull(month, if (far) event.date.year.toString() else event.time?.toString()).joinToString(" "))
    }
    if (openDay != null) {
        // The calendar tile opens that day in the Vault DATES view; the rest of the slot still opens the memory.
        Box(Modifier.matchParentSize().clickable(onClickLabel = "Show in dates") { openDay(event.date) })
    }
}

/** Opens the Vault DATES view at a day; set by the app so a slot's calendar tile can jump there. */
val LocalOpenEventDay = androidx.compose.runtime.staticCompositionLocalOf<((LocalDate) -> Unit)?> { null }

/** Checklist note: the item count as the readout, or done/total once items are ticked. */
@Composable
private fun BoxScope.ListBlock(list: NoteKind.Checklist) {
    val palette = op1Palette()
    DataBlock {
        DataLabel("LIST")
        Text(
            text = if (list.done > 0) "${list.done}/${list.items}" else list.items.toString(),
            style = MaterialTheme.typography.titleLarge.copy(fontSize = if (list.done > 0) 20.sp else 26.sp, lineHeight = 27.sp),
            color = palette.ink,
            maxLines = 1
        )
        DataLabel(if (list.items == 1) "ITEM" else "ITEMS")
    }
}

/** The event a slot shows: a ticket's soonest (or latest past) date, or the next date another memory mentions. */
private fun slotEvent(record: MemoryRecord): EventDate? {
    // The user's fix (ADR 0023) wins: their date, or no calendar tile for "not an event".
    record.raw.userEvent?.let { return it.start }
    return slotEventDate(record) ?: EventDate.upcoming(record.derived.eventDates, KistClock.today()).firstOrNull()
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
internal fun compactSlotStamp(date: String, time: String, today: LocalDate = KistClock.today()): String {
    val day = runCatching { LocalDate.parse(date) }.getOrNull() ?: return "$date $time"
    // The day bar above already says when (TODAY, LAST WEEK, NOVEMBER 2025); the row adds only the detail.
    return when (reelBucketFor(day, today).key) {
        "today", "yesterday" -> time
        "this-week", "last-week" -> "${day.dayOfWeek.getDisplayName(DateTextStyle.SHORT, Locale.ENGLISH)} $time"
        else -> {
            val dayMonth = "${day.dayOfMonth} ${day.month.getDisplayName(DateTextStyle.SHORT, Locale.ENGLISH)}"
            if (day.year == today.year) dayMonth else "$dayMonth ${day.year}"
        }
    }.uppercase(Locale.ENGLISH)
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
internal fun MetaStyle(): TextStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, letterSpacing = 0.7.sp)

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
    modifier: Modifier = Modifier
) {
    val isAiCaption = CapturePlaceholders.isPlaceholder(record.raw.text) &&
        record.derived.status == EnrichmentStatus.LLM_INDEXED &&
        !record.derived.summary.isNullOrBlank()
    val tagFooter: (@Composable () -> Unit)? = if (showTags && record.derived.tags.isNotEmpty()) {
        { SlotTagStrip(record.derived.tags) }
    } else null
    MemorySlot(
        record = record,
        onClick = onClick,
        modifier = modifier,
        footer = tagFooter,
        lead = {
            if (mediaFile != null) {
                LocalMemoryThumbnail(
                    file = mediaFile,
                    modifier = Modifier
                        .matchParentSize()
                        .clickable(onClick = onOpenMedia ?: onClick)
                )
            } else {
                GlyphBlock(record.mediaType?.let(::shortType) ?: "IMAGE") { GalleryGlyph(color = it, size = 20.dp) }
            }
        }
    ) {
        SlotPreviewText(
            text = rememberSlotPreview(imageCardText(record)),
            maxLines = if (tagFooter != null) 1 else SLOT_TEXT_LINES,
            dimmed = isAiCaption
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
internal fun SlotPreviewText(text: String, maxLines: Int, dimmed: Boolean = false) {
    val base = LocalKistColors.current
    // AI-written captions read one step quieter than the user's own words, so no `AI` tag is needed.
    val colors = if (dimmed) base.copy(ink = base.ink.copy(alpha = 0.74f)) else base
    val nl = text.indexOf('\n')
    val compactBody = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 19.5.sp, fontWeight = FontWeight.Normal)
    when {
        nl in 1 until text.lastIndex -> {
            val annotated = remember(text, colors.ink) {
                buildAnnotatedString {
                    withStyle(SpanStyle(color = colors.ink)) {
                        append(text.substring(0, nl))
                    }
                    withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = colors.ink.copy(alpha = 0.65f))) {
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
                    fontSize = 14.sp,
                    lineHeight = 19.5.sp,
                    fontWeight = FontWeight.Normal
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
    val (rawFactsLine, total) = splitReceiptTotal(record.derived.structuredFacts ?: record.raw.text)
    // Store name only: drop the capture date (the day bar shows it) and long reference numbers such as an IBAN.
    val storeLine = rawFactsLine
        .split(" · ")
        .map(String::trim)
        .filter { it.isNotEmpty() && it != record.raw.capturedDate && !LONG_REFERENCE.matches(it) }
        .joinToString(" · ")
        .ifBlank { rawFactsLine }
    val label = if (record.raw.kind == MemoryKind.FILE) "RCPT·PDF" else "RCPT"
    MemorySlot(
        record = record,
        onClick = onClick,
        modifier = modifier,
        footer = tagFooter,
        lead = {
            if (total != null) PriceBlock(total, label) else GlyphBlock(label) { FileGlyph(color = it, size = 20.dp) }
        }
    ) {
        Text(
            text = storeLine,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 19.5.sp),
            color = colors.ink,
            fontWeight = FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        val note = record.raw.text.takeIf { it.isNotBlank() && !CapturePlaceholders.isPlaceholder(it) }
            ?: record.derived.summary?.takeIf { it.isNotBlank() }
        val noteHead = note?.let { splitReceiptTotal(it.trim()).first.trim() }
        val echoesTitle = noteHead != null &&
            (noteHead.equals(storeLine, ignoreCase = true) || noteHead.contains(storeLine, ignoreCase = true) ||
                storeLine.contains(noteHead, ignoreCase = true))
        if (tagFooter == null && note != null && !echoesTitle) {
            Text(
                text = remember(note) { MemoryMarkdown.preview(note) },
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                color = colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

/** IBANs, card and invoice numbers: long runs of letters and digits that only clutter a receipt slot. */
private val LONG_REFERENCE = Regex("""^[A-Z]{2}\d{2}[A-Z0-9]{8,}$|^[\d\s-]{10,}$""")

@Composable
private fun FactIndexCard(
    record: MemoryRecord,
    showTags: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tagFooter: (@Composable () -> Unit)? = if (showTags && record.derived.tags.isNotEmpty()) {
        { SlotTagStrip(record.derived.tags) }
    } else null
    val event = slotEvent(record)
    val noteKind = remember(record.raw.text) { noteKindOf(record.raw.text) }
    MemorySlot(
        record = record,
        onClick = onClick,
        modifier = modifier,
        footer = tagFooter,
        lead = {
            when {
                event != null -> EventBlock(event)
                record.mediaType == MediaType.RECIPE -> GlyphBlock(shortType(MediaType.RECIPE)) { PotGlyph(color = it, size = 22.dp) }
                record.mediaType != null -> GlyphBlock(shortType(record.mediaType!!)) { StreamGlyph(color = it, size = 20.dp) }
                else -> when (val kind = noteKind) {
                    is NoteKind.Checklist -> ListBlock(kind)
                    is NoteKind.Link -> GlyphBlock(kind.site) { LinkGlyph(color = it, size = 22.dp) }
                    NoteKind.Plain -> GlyphBlock("NOTE") { StreamGlyph(color = it, size = 20.dp) }
                }
            }
        }
    ) {
        SlotPreviewText(
            // Slots stay plain: markdown symbols dropped, list lines kept (`· melk`), cut cleanly inside the rack slot.
            text = rememberSlotPreview(record.raw.text),
            maxLines = if (tagFooter != null) 1 else SLOT_TEXT_LINES
        )
    }
}

/** PDF / text / Markdown document: the user's note, else the file name and the start of its summary or text. */
@Composable
private fun FileIndexCard(
    record: MemoryRecord,
    showTags: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    val hasUserNote = record.raw.text.isNotBlank() && !CapturePlaceholders.isPlaceholder(record.raw.text)
    val tagFooter: (@Composable () -> Unit)? = if (showTags && record.derived.tags.isNotEmpty()) {
        { SlotTagStrip(record.derived.tags) }
    } else null
    val event = slotEvent(record)
    val format = record.raw.mediaExtension?.uppercase() ?: "FILE"
    MemorySlot(
        record = record,
        onClick = onClick,
        modifier = modifier,
        footer = tagFooter,
        lead = {
            if (event != null) {
                EventBlock(event)
            } else {
                GlyphBlock(format) { FileGlyph(color = it, size = 20.dp) }
            }
        }
    ) {
        if (hasUserNote) {
            SlotPreviewText(
                text = rememberSlotPreview(record.raw.text),
                maxLines = if (tagFooter != null) 1 else SLOT_TEXT_LINES
            )
        } else {
            record.raw.mediaName?.let { name ->
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 19.5.sp),
                    color = colors.ink,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (tagFooter == null) {
                Text(
                    text = rememberSlotPreview(fileCardText(record)),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                    color = colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

/** What a slot's body says for [record], whatever its type: the note, else the AI caption or the file's first lines. */
internal fun slotBodyText(record: MemoryRecord): String = when (record.raw.kind) {
    MemoryKind.FACT -> record.raw.text
    MemoryKind.FILE -> fileCardText(record)
    else -> imageCardText(record)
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
