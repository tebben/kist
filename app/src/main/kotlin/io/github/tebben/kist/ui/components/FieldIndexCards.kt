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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.graphics.Shape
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
import androidx.compose.ui.text.TextStyle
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

/**
 * K.01 memory slot: a sampler-style row. Left: the big slot number and the type, separated by a hairline
 * from the content (date/time, Space, live progress, text). Media slots add a square thumbnail on the right.
 */
@Composable
private fun MemorySlot(
    record: MemoryRecord,
    typeLabel: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(5.dp),
    bottomInset: Dp = 0.dp,
    dogEar: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    body: @Composable () -> Unit
) {
    val colors = LocalKistColors.current
    val progress = progressLabel(record)
    val rank = LocalSearchRank.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = shape,
        color = colors.card,
        border = BorderStroke(1.dp, if (progress != null) colors.signal.copy(alpha = 0.6f) else colors.border)
    ) {
        Box {
        if (dogEar) DogEarFold(Modifier.align(Alignment.TopEnd))
        Row(modifier = Modifier.height(IntrinsicSize.Min).padding(bottom = bottomInset)) {
            Column(
                modifier = Modifier
                    .width(64.dp)
                    .padding(start = 10.dp, top = 9.dp, bottom = 9.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = "MEM",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (progress != null) colors.signal else colors.muted
                )
                val number = slotNumber(record.raw.code)
                Text(
                    text = number,
                        // One size for every slot (up to 99999) so 3- and 4-digit numbers sit evenly in a list.
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 17.sp),
                    color = if (progress != null) colors.signal else colors.ink,
                    maxLines = 1,
                    softWrap = false
                )
                if (rank != null) ScoreBlocks(rank.relevance, Modifier.padding(top = 4.dp))
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(colors.border))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Meta line, left-aligned so it lines up the same with or without a thumbnail:
                // Space · date time · type (type only for media; plain notes are just MEM).
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SpaceInlineMarker(record.space, style = MetaStyle())
                    Text(
                        text = buildString {
                            append(relativeStamp(record.raw.capturedDate, record.raw.capturedTime).uppercase())
                            typeLabel?.let { append(" · ").append(it) }
                            PlaceLabels.display(record)?.let { append(" · ").append(it.uppercase()) }
                        },
                        style = MetaStyle(),
                        color = colors.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (rank != null) {
                        MatchWord("FTS", lit = rank.keywordMatch)
                        MatchWord("VEC", lit = rank.semanticScore != null)
                        // ADR 0016: only a model that reads images finds photos by their pixels.
                        if (rank.photoScore != null) MatchWord("PIX", lit = true)
                    }
                }
                ProgressLine(record)
                EventLine(record)
                body()
            }
            if (trailing != null) {
                Box(Modifier.width(1.dp).fillMaxHeight().background(colors.border))
                trailing()
            }
        }
        }
    }
}

/**
 * Ticket slots: the date the ticket is for, next to the save stamp above it, so a concert saved in December
 * reads `EVENT 2026-09-18 16:30 · FRI`. Order stays by save date; the line only labels the slot.
 */
@Composable
private fun EventLine(record: MemoryRecord) {
    val event = slotEventDate(record) ?: return
    val colors = LocalKistColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text = "EVENT", style = MetaStyle(), color = colors.muted)
        Text(
            text = "${event.label} · ${event.date.dayOfWeek.getDisplayName(DateTextStyle.SHORT, Locale.ENGLISH).uppercase()}",
            style = MetaStyle(),
            color = colors.ink,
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

/** Stand-in for a thumbnail on file slots: a recessed tile with the file glyph and its extension. */
@Composable
private fun FileTile(extension: String?) {
    val colors = LocalKistColors.current
    Column(
        modifier = Modifier
            .width(84.dp)
            .fillMaxHeight()
            .background(colors.recessed),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)
    ) {
        FileGlyph(color = colors.ink, size = 22.dp)
        Text(
            text = extension?.uppercase() ?: "FILE",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
            fontWeight = FontWeight.Bold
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

/** Slots preview at most 3 lines (files: name + 2); the full text lives in the inspector. */
private const val SLOT_TEXT_LINES = 3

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
    val colors = LocalKistColors.current
    MemorySlot(
        record = record,
        shape = shape,
        typeLabel = record.mediaType?.let(::shortType) ?: "IMAGE",
        onClick = onClick,
        modifier = modifier,
        trailing = if (mediaFile != null) {
            {
                Box(
                    modifier = Modifier
                        .width(84.dp)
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
        Text(
            text = rememberSlotPreview(imageCardText(record)),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.ink,
            maxLines = SLOT_TEXT_LINES,
            overflow = TextOverflow.Ellipsis
        )
        if (showTags && record.derived.tags.isNotEmpty()) TagRow(record.derived.tags)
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
    MemorySlot(
        record = record,
        typeLabel = if (record.raw.kind == MemoryKind.FILE) "RCPT·PDF" else "RCPT",
        onClick = onClick,
        modifier = modifier,
        shape = rememberPerforatedReceiptShape(),
        bottomInset = 4.dp
    ) {
        // The total reads off on the right like a till display; store and date stay on the left.
        val (factsLine, total) = splitReceiptTotal(record.derived.structuredFacts ?: record.raw.text)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = factsLine,
                style = MaterialTheme.typography.labelMedium,
                color = colors.ink,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            if (total != null) {
                Text(
                    text = total,
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 17.sp),
                    color = colors.ink,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        val facts = record.derived.structuredFacts
        if (facts != null && record.raw.text.isNotBlank() && !facts.contains(record.raw.text.trim())) {
            Text(
                text = remember(record.raw.text) { MemoryMarkdown.preview(record.raw.text) },
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted
            )
        }
        if (showTags && record.derived.tags.isNotEmpty()) TagRow(record.derived.tags)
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
    val colors = LocalKistColors.current
    // Plain notes carry no type code; a note that reads like a recipe shows COOK.
    MemorySlot(record = record, shape = shape, typeLabel = record.mediaType?.let(::shortType), onClick = onClick, modifier = modifier) {
        Text(
            // Slots stay plain: markdown symbols dropped, list lines kept (`· melk`), cut at three lines.
            text = rememberSlotPreview(record.raw.text),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.ink,
            maxLines = SLOT_TEXT_LINES,
            overflow = TextOverflow.Ellipsis
        )
        if (showTags && record.derived.tags.isNotEmpty()) TagRow(record.derived.tags)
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
    MemorySlot(
        record = record,
        shape = shape,
        typeLabel = listOfNotNull(record.mediaType?.let(::shortType) ?: "DOC", record.raw.mediaExtension?.uppercase())
            .distinct().joinToString(" · "),
        onClick = onClick,
        modifier = modifier,
        dogEar = hasDogEar(record),
        trailing = { FileTile(record.raw.mediaExtension) }
    ) {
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
        Text(
            text = rememberSlotPreview(fileCardText(record)),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.ink,
            maxLines = SLOT_TEXT_LINES - 1,
            overflow = TextOverflow.Ellipsis
        )
        if (showTags && record.derived.tags.isNotEmpty()) TagRow(record.derived.tags)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagRow(tags: List<String>) {
    val colors = LocalKistColors.current
    FlowRow(
        modifier = Modifier.padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        tags.forEach { tag ->
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(3.dp))
                    .border(1.dp, colors.border, RoundedCornerShape(3.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp)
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
