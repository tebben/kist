package io.github.tebben.kist.ui.index

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import java.util.Locale
import io.github.tebben.kist.core.model.EnrichmentStage
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord

/** What Kist is doing with one memory right now. */
internal enum class MemoryWork {
    /** Waiting for or running the first read: OCR or file text, type, dates, search vectors. */
    READING,

    /** The local AI is writing its caption or summary, tags and Space. */
    SUMMARISING
}

/**
 * Memories being worked on now, by id ([io.github.tebben.kist.core.data.KistRepository.inProgress]). Every list and
 * the memory page read it, so a memory shows its work wherever it appears, whoever started that work.
 */
internal val LocalMemoryWork = compositionLocalOf<Map<Long, EnrichmentStage>> { emptyMap() }

/**
 * The work under way on [record]: the live pass when one runs, else a first read that has not happened yet. The
 * stored status alone cannot say this, since it changes only once the first read is done, and never for the AI pass.
 */
internal fun memoryWork(record: MemoryRecord, inProgress: Map<Long, EnrichmentStage>): MemoryWork? = when {
    inProgress[record.raw.id] == EnrichmentStage.AI -> MemoryWork.SUMMARISING
    inProgress[record.raw.id] == EnrichmentStage.INDEX -> MemoryWork.READING
    record.derived.status == EnrichmentStatus.PENDING -> MemoryWork.READING
    else -> null
}

/** The few words a row or the memory page shows beside the working rule. */
internal fun workWords(work: MemoryWork, record: MemoryRecord): String = when (work) {
    MemoryWork.READING -> when {
        record.raw.kind == MemoryKind.FILE -> "Reading the file"
        record.raw.mediaRelPath != null -> "Reading the photo"
        else -> "Indexing"
    }
    MemoryWork.SUMMARISING -> if (record.raw.mediaRelPath != null && record.raw.kind != MemoryKind.FILE) "Describing" else "Summarising"
}

/**
 * The working word: [text] stays still while an orange underline draws itself along it, left to right, holds,
 * then is taken away from the left, and rests. One line moving along one axis at an even pace, as a ruler follows a
 * proof being read; across several lines it runs under each in turn. Nothing blinks and nothing around it moves.
 */
@Composable
internal fun IxWorkingWord(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = LocalIndexColors.current.ink,
    style: TextStyle = Ix.label,
    uppercase: Boolean = true,
    thick: Dp = 2.dp
) {
    val c = LocalIndexColors.current
    val word = if (uppercase) text.uppercase(Locale.ROOT) else text
    var phase by remember(word) { mutableFloatStateOf(0f) }
    LaunchedEffect(word) {
        val start = withFrameMillis { it }
        while (true) withFrameMillis { now -> phase = ((now - start) % UNDERLINE_CYCLE_MS) / UNDERLINE_CYCLE_MS.toFloat() }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        word,
        modifier.semantics { contentDescription = text }.drawBehind {
            val lines = layout ?: return@drawBehind
            val (from, to) = underlineSpan(phase)
            if (to <= from) return@drawBehind
            // Lengths along all lines laid end to end, so the line reads down the text as it is read.
            val widths = (0 until lines.lineCount).map { lines.getLineRight(it) - lines.getLineLeft(it) }
            val total = widths.sum()
            var before = 0f
            widths.forEachIndexed { i, w ->
                val a = (from * total - before).coerceIn(0f, w)
                val b = (to * total - before).coerceIn(0f, w)
                if (b > a) {
                    val y = lines.getLineBaseline(i) + (lines.getLineBottom(i) - lines.getLineBaseline(i)) * 0.6f + thick.toPx() / 2f
                    val left = lines.getLineLeft(i)
                    drawRect(c.accent, Offset(left + a, y - thick.toPx() / 2f), Size(b - a, thick.toPx()))
                }
                before += w
            }
        }.padding(bottom = thick),
        style = style,
        color = color,
        maxLines = if (uppercase) 1 else 3,
        softWrap = !uppercase,
        onTextLayout = { layout = it }
    )
}

/** Start and end of the underline as shares of the text's length at [phase] (0..1) of one cycle. */
internal fun underlineSpan(phase: Float): Pair<Float, Float> {
    val ease = { t: Float -> UNDERLINE_EASE.transform(t.coerceIn(0f, 1f)) }
    return when {
        phase < 0.40f -> 0f to ease(phase / 0.40f)
        phase < 0.52f -> 0f to 1f
        phase < 0.92f -> ease((phase - 0.52f) / 0.40f) to 1f
        else -> 0f to 0f
    }
}

private const val UNDERLINE_CYCLE_MS = 2600L
private val UNDERLINE_EASE = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
