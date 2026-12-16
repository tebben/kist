package io.github.tebben.kist.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.MemoryMarkdown
import io.github.tebben.kist.core.model.MemoryMarkdown.Block
import io.github.tebben.kist.core.model.MemoryMarkdown.LinkTarget
import io.github.tebben.kist.core.model.MemoryMarkdown.Marker
import io.github.tebben.kist.core.model.MemoryMarkdown.Run
import io.github.tebben.kist.ui.theme.GeistMono
import io.github.tebben.kist.ui.theme.LocalKistColors

/**
 * Memory text with its light markdown rendered in the K.01 voice: mono list markers and section labels,
 * hairline rules and boxes, no colour for decoration. Line breaks are kept. URLs, e-mail addresses and phone
 * numbers open in their app; dates open the calendar when [onDateClick] is given, and stay plain otherwise.
 * Display only: the stored text is untouched (see [MemoryMarkdown]).
 */
@Composable
fun MemoryText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = LocalKistColors.current.ink,
    onDateClick: ((EventDate) -> Unit)? = null
) {
    val blocks = remember(text) { MemoryMarkdown.parse(text) }
    val gap = (style.fontSize.value * 0.6f).dp
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
        blocks.forEach { block -> MemoryBlock(block, style, color, onDateClick) }
    }
}

@Composable
private fun MemoryBlock(block: Block, style: TextStyle, color: Color, onDateClick: ((EventDate) -> Unit)?) {
    val colors = LocalKistColors.current
    when (block) {
        is MemoryMarkdown.Paragraph -> Text(
            text = rememberRichText(block.lines, onDateClick),
            style = style,
            color = color
        )
        is MemoryMarkdown.Heading -> Heading(block, style, color, onDateClick)
        is MemoryMarkdown.ListBlock -> ListBlock(block, style, color, onDateClick)
        is MemoryMarkdown.Quote -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.recessed, QUOTE_SHAPE)
                .border(1.dp, colors.border, QUOTE_SHAPE)
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(
                text = rememberRichText(block.lines, onDateClick),
                style = style.copy(fontStyle = FontStyle.Italic),
                color = colors.muted
            )
        }
        is MemoryMarkdown.Code -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.recessed, QUOTE_SHAPE)
                .border(1.dp, colors.border, QUOTE_SHAPE)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(text = block.text, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal), color = color, softWrap = false)
        }
        MemoryMarkdown.Rule -> Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
    }
}

/** `#` reads as the memory's title; `##` and deeper as mono section labels, like the Inspector's own sections. */
@Composable
private fun Heading(block: MemoryMarkdown.Heading, style: TextStyle, color: Color, onDateClick: ((EventDate) -> Unit)?) {
    val colors = LocalKistColors.current
    if (block.level == 1) {
        Text(
            text = rememberRichText(listOf(block.text), onDateClick),
            style = style.copy(fontWeight = FontWeight.Bold, fontSize = style.fontSize * 1.15f, lineHeight = style.lineHeight * 1.1f),
            color = color
        )
        return
    }
    val label = remember(block.text) { MemoryMarkdown.toPlainText(block.text).uppercase() }
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = if (block.level == 2) color else colors.muted
        )
        if (block.level == 2) Box(Modifier.weight(1f).height(1.dp).background(colors.border))
    }
}

/** Mono markers in their own column (`–`, `01`, `[x]`) so wrapped lines hang under the text, not the marker. */
@Composable
private fun ListBlock(block: MemoryMarkdown.ListBlock, style: TextStyle, color: Color, onDateClick: ((EventDate) -> Unit)?) {
    val colors = LocalKistColors.current
    val markerWidth = when {
        block.items.any { it.marker is Marker.Task } -> 30.dp
        block.items.any { it.marker is Marker.Number } -> 24.dp
        else -> 16.dp
    }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        block.items.forEach { item ->
            val done = (item.marker as? Marker.Task)?.checked == true
            Row(modifier = Modifier.fillMaxWidth().padding(start = 16.dp * item.depth)) {
                Text(
                    text = markerText(item.marker, item.depth),
                    // A dash sits mid-line in the body font; numbers and boxes are mono labels.
                    style = if (item.marker == Marker.Bullet) style else MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = if (item.marker is Marker.Task && !done) color else colors.muted,
                    modifier = Modifier.width(markerWidth).alignByBaseline()
                )
                Text(
                    text = rememberRichText(item.text.split('\n'), onDateClick),
                    style = if (done) style.copy(textDecoration = TextDecoration.LineThrough) else style,
                    color = if (done) colors.muted else color,
                    modifier = Modifier.weight(1f).alignByBaseline()
                )
            }
        }
    }
}

private fun markerText(marker: Marker, depth: Int): String = when (marker) {
    Marker.Bullet -> if (depth == 0) "–" else "·"
    is Marker.Number -> "%02d".format(marker.value)
    is Marker.Task -> if (marker.checked) "[x]" else "[ ]"
}

@Composable
private fun rememberRichText(lines: List<String>, onDateClick: ((EventDate) -> Unit)?): AnnotatedString {
    val onDate by rememberUpdatedState(onDateClick)
    val linkDates = onDateClick != null
    val codeBackground = LocalKistColors.current.recessed
    return remember(lines, linkDates, codeBackground) {
        val runs = lines.flatMapIndexed { index, line ->
            val lineRuns = MemoryMarkdown.richLine(line, dates = linkDates)
            if (index < lines.lastIndex) lineRuns + Run("\n") else lineRuns
        }
        buildRichText(runs, codeBackground) { date -> onDate?.invoke(date) }
    }
}

private val LINK_STYLES = TextLinkStyles(style = SpanStyle(textDecoration = TextDecoration.Underline))

/** Styled runs as an [AnnotatedString]; links are underlined in the text colour (colour stays functional). */
internal fun buildRichText(runs: List<Run>, codeBackground: Color, onDate: (EventDate) -> Unit): AnnotatedString = buildAnnotatedString {
    runs.forEach { run ->
        val span = SpanStyle(
            fontWeight = if (run.bold) FontWeight.Bold else null,
            fontStyle = if (run.italic) FontStyle.Italic else null,
            textDecoration = if (run.strike) TextDecoration.LineThrough else null,
            fontFamily = if (run.code) GeistMono else null,
            background = if (run.code) codeBackground else Color.Unspecified
        )
        when (val link = run.link) {
            is LinkTarget.Uri -> withLink(LinkAnnotation.Url(link.uri, LINK_STYLES)) { withStyle(span) { append(run.text) } }
            is LinkTarget.Date -> withLink(
                LinkAnnotation.Clickable("date:${link.date.token}", LINK_STYLES) { onDate(link.date) }
            ) { withStyle(span) { append(run.text) } }
            null -> withStyle(span) { append(run.text) }
        }
    }
}

private val QUOTE_SHAPE = RoundedCornerShape(4.dp)
