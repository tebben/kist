package io.github.tebben.kist.ui.index

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import java.util.Locale
import kotlinx.coroutines.delay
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
 * The working word: [text] set in the mono label face while one letter at a time is set in reverse on an orange
 * block, left to right, then the whole word rests a beat. Every step is a cut, as in a departure board or a proof
 * being read along with a ruler; letters keep their width, so nothing around it moves.
 */
@Composable
internal fun IxWorkingWord(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = LocalIndexColors.current.ink,
    style: TextStyle = Ix.label,
    uppercase: Boolean = true
) {
    val c = LocalIndexColors.current
    val word = if (uppercase) text.uppercase(Locale.ROOT) else text
    // -1 is the rest between two passes.
    var at by remember(word) { mutableIntStateOf(-1) }
    LaunchedEffect(word) {
        while (true) {
            for (i in word.indices) {
                if (word[i] == ' ') continue
                at = i
                delay(WORD_STEP_MS)
            }
            at = -1
            delay(WORD_REST_MS)
        }
    }
    val shown = buildAnnotatedString {
        append(word)
        if (at in word.indices) addStyle(SpanStyle(background = c.accent, color = c.bg), at, at + 1)
    }
    Text(shown, modifier.semantics { contentDescription = text }, style = style, color = color, maxLines = if (uppercase) 1 else 3, softWrap = !uppercase)
}

private const val WORD_STEP_MS = 70L
private const val WORD_REST_MS = 560L
