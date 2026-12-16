package io.github.tebben.kist.ui.ask

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.engine.CitationParser
import io.github.tebben.kist.core.model.SourceCitation
import io.github.tebben.kist.ui.theme.LocalKistColors

/**
 * Grounded answer text where each resolved `[MEM·XXX]` stamp is rendered in place as a tappable
 * monospace citation chip. Unresolved stamps stay as plain text so nothing is silently dropped.
 */
@Composable
fun CitedAnswerText(
    answer: String,
    citations: List<SourceCitation>,
    onClickCitation: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    val citedById = remember(citations) { citations.associateBy { it.memoryId } }
    val annotated = remember(answer, citedById) {
        buildAnnotatedString {
            var cursor = 0
            for (span in CitationParser.findCitationSpans(answer)) {
                val cite = citedById[span.memoryId] ?: continue
                append(answer.substring(cursor, span.range.first))
                appendInlineContent(inlineId(cite.memoryId), "[${cite.memoryCode}]")
                cursor = span.range.last + 1
            }
            append(answer.substring(cursor))
        }
    }
    val inlineContent = remember(citedById) {
        citedById.values.associate { cite ->
            inlineId(cite.memoryId) to InlineTextContent(
                Placeholder(
                    width = chipWidthSp(cite.memoryCode).sp,
                    height = CHIP_HEIGHT_SP.sp,
                    placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter
                )
            ) {
                InlineCitationChip(code = cite.memoryCode, onClick = { onClickCitation(cite.memoryId) })
            }
        }
    }

    Text(
        text = annotated,
        inlineContent = inlineContent,
        style = MaterialTheme.typography.bodyMedium,
        color = colors.ink,
        modifier = modifier
    )
}

@Composable
private fun InlineCitationChip(code: String, onClick: () -> Unit) {
    val colors = LocalKistColors.current
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = CHIP_GAP_DP.dp)
            .clip(shape)
            .background(colors.ask.copy(alpha = 0.16f))
            .border(1.dp, colors.ask.copy(alpha = 0.5f), shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = code,
            style = MaterialTheme.typography.labelSmall,
            color = colors.ask,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false
        )
    }
}

private fun inlineId(memoryId: Long): String = "cite-$memoryId"

/**
 * Placeholder width for a monospace `labelSmall` (10 sp, 0,25 sp tracking) code: ~0,62 em advance per
 * glyph + tracking, plus horizontal chip padding and the leading gap separating it from the prior word.
 */
private fun chipWidthSp(code: String): Float =
    code.length * (LABEL_FONT_SP * 0.62f + LABEL_TRACKING_SP) + CHIP_PAD_H_SP * 2 + CHIP_GAP_DP

private const val LABEL_FONT_SP = 10f
private const val LABEL_TRACKING_SP = 0.25f
private const val CHIP_PAD_H_SP = 5f
private const val CHIP_GAP_DP = 2f
private const val CHIP_HEIGHT_SP = 17f

/** Plain-text view of an answer for the chip-row layout. */
object CitationText {
    private val STAMP = Regex("""\s*\[MEM·\d+]""")
    private val SPACE_BEFORE_PUNCT = Regex("""\s+([.,;:!?])""")

    /** Drops inline `[MEM·XXX]` stamps (the chips under the answer carry them) and tidies the punctuation. */
    fun withoutStamps(answer: String): String =
        SPACE_BEFORE_PUNCT.replace(STAMP.replace(answer, ""), "$1").trim()
}
