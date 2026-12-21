package io.github.tebben.kist.ui.components

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryMarkdown
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.ui.index.LocalIndexColors
import java.io.File

/** Source lines and characters a three-line slot preview reads; enough after markdown symbols are dropped. */
private const val SLOT_PREVIEW_MAX_LINES = 24
private const val SLOT_PREVIEW_MAX_CHARS = 1_200

internal fun slotPreview(text: String): String {
    val head = text.lineSequence().take(SLOT_PREVIEW_MAX_LINES).joinToString("\n").take(SLOT_PREVIEW_MAX_CHARS)
    return MemoryMarkdown.preview(head)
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
    val colors = LocalIndexColors.current
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = contentScale,
            modifier = modifier
        )
    } else {
        Box(
            modifier = modifier.background(colors.sunk),
            contentAlignment = Alignment.Center
        ) {
            GalleryGlyph(color = colors.ink3.copy(alpha = 0.45f), size = 18.dp)
        }
    }
}
