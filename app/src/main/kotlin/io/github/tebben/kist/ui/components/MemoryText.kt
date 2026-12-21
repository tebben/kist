package io.github.tebben.kist.ui.components

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.MemoryMarkdown
import io.github.tebben.kist.core.model.MemoryMarkdown.Block
import io.github.tebben.kist.core.model.MemoryMarkdown.LinkTarget
import io.github.tebben.kist.core.model.MemoryMarkdown.Marker
import io.github.tebben.kist.core.model.MemoryMarkdown.Run
import io.github.tebben.kist.ui.index.Ix
import io.github.tebben.kist.ui.index.IxMono
import io.github.tebben.kist.ui.index.LocalIndexColors

/**
 * Memory text with its light markdown rendered in the Index voice: mono list markers and section labels,
 * hairline rules, a quote behind a heavy rule, no colour for decoration. Line breaks and empty lines are kept. URLs, e-mail addresses and phone
 * numbers open in their app; dates open the calendar and memory codes their memory when their handler is given, and stay plain otherwise.
 * Display only: the stored text is untouched (see [MemoryMarkdown]).
 */
@Composable
fun MemoryText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = Ix.body,
    color: Color = LocalIndexColors.current.ink,
    onDateClick: ((EventDate) -> Unit)? = null,
    /** Opens the memory a code like `MEM·014` names; codes stay plain text without it. */
    onMemoryClick: ((Long) -> Unit)? = null
) {
    val taps = Taps(onDateClick, onMemoryClick)
    val blocks = remember(text) { MemoryMarkdown.parse(text) }
    val gap = (style.fontSize.value * 0.6f).dp
    val line = with(LocalDensity.current) { style.lineHeight.toDp() }
    Column(modifier = modifier) {
        blocks.forEachIndexed { index, block ->
            if (block is MemoryMarkdown.Blank) {
                // An empty line is as high as a written one, as it was in the composer.
                Spacer(Modifier.height(line * block.lines))
            } else {
                if (index > 0 && blocks[index - 1] !is MemoryMarkdown.Blank) Spacer(Modifier.height(gap))
                MemoryBlock(block, style, color, taps)
            }
        }
    }
}

@Composable
private fun MemoryBlock(block: Block, style: TextStyle, color: Color, taps: Taps) {
    val colors = LocalIndexColors.current
    when (block) {
        is MemoryMarkdown.Paragraph -> Text(
            text = rememberRichText(block.lines, taps),
            style = style,
            color = color
        )
        is MemoryMarkdown.Heading -> Heading(block, style, color, taps)
        is MemoryMarkdown.ListBlock -> ListBlock(block, style, color, taps)
        // A quote stands behind a heavy rule; nothing is boxed.
        is MemoryMarkdown.Quote -> Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(colors.rule))
            Text(
                text = rememberRichText(block.lines, taps),
                style = style.copy(fontStyle = FontStyle.Italic),
                color = colors.ink2,
                modifier = Modifier.padding(start = 10.dp)
            )
        }
        is MemoryMarkdown.Code -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.sunk)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(text = block.text, style = Ix.mono.copy(fontWeight = FontWeight.Normal), color = color, softWrap = false)
        }
        is MemoryMarkdown.Blank -> Unit
        MemoryMarkdown.Rule -> Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hair))
    }
}

/** `#` reads as the memory's title; `##` and deeper as mono section labels, like the labels of the memory page. */
@Composable
private fun Heading(block: MemoryMarkdown.Heading, style: TextStyle, color: Color, taps: Taps) {
    val colors = LocalIndexColors.current
    if (block.level == 1) {
        Text(
            text = rememberRichText(listOf(block.text), taps),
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
            style = Ix.mono.copy(fontWeight = FontWeight.Bold),
            color = if (block.level == 2) color else colors.ink3
        )
        if (block.level == 2) Box(Modifier.weight(1f).height(1.dp).background(colors.hair))
    }
}

/** Mono markers in their own column (`–`, `01`, `[x]`) so wrapped lines hang under the text, not the marker. */
@Composable
private fun ListBlock(block: MemoryMarkdown.ListBlock, style: TextStyle, color: Color, taps: Taps) {
    val colors = LocalIndexColors.current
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
                    style = if (item.marker == Marker.Bullet) style else Ix.mono.copy(fontWeight = FontWeight.Medium),
                    color = if (item.marker is Marker.Task && !done) color else colors.ink3,
                    modifier = Modifier.width(markerWidth).alignByBaseline()
                )
                Text(
                    text = rememberRichText(item.text.split('\n'), taps),
                    style = if (done) style.copy(textDecoration = TextDecoration.LineThrough) else style,
                    color = if (done) colors.ink3 else color,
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

/** What the tappable parts of a text do; a part without a handler stays plain. */
private class Taps(val onDate: ((EventDate) -> Unit)?, val onMemory: ((Long) -> Unit)?)

@Composable
private fun rememberRichText(lines: List<String>, taps: Taps): AnnotatedString {
    val current by rememberUpdatedState(taps)
    val linkDates = taps.onDate != null
    val linkMemories = taps.onMemory != null
    val codeBackground = LocalIndexColors.current.sunk
    return remember(lines, linkDates, linkMemories, codeBackground) {
        val runs = lines.flatMapIndexed { index, line ->
            val lineRuns = MemoryMarkdown.richLine(line, dates = linkDates, memories = linkMemories)
            if (index < lines.lastIndex) lineRuns + Run("\n") else lineRuns
        }
        buildRichText(runs, codeBackground, { current.onDate?.invoke(it) }, { current.onMemory?.invoke(it) })
    }
}

/** A title as typed, with the memory codes in it tappable. */
@Composable
fun rememberTitleWithLinks(title: String, onMemoryClick: (Long) -> Unit): AnnotatedString {
    val onMemory by rememberUpdatedState(onMemoryClick)
    return remember(title) { buildRichText(MemoryMarkdown.memoryLinks(title), Color.Unspecified, {}, { onMemory(it) }) }
}

private val LINK_STYLES = TextLinkStyles(style = SpanStyle(textDecoration = TextDecoration.Underline))

/** Styled runs as an [AnnotatedString]; links are underlined in the text colour (colour stays functional). */
internal fun buildRichText(runs: List<Run>, codeBackground: Color, onDate: (EventDate) -> Unit, onMemory: (Long) -> Unit): AnnotatedString = buildAnnotatedString {
    runs.forEach { run ->
        val span = SpanStyle(
            fontWeight = if (run.bold) FontWeight.Bold else null,
            fontStyle = if (run.italic) FontStyle.Italic else null,
            textDecoration = if (run.strike) TextDecoration.LineThrough else null,
            fontFamily = if (run.code) IxMono else null,
            background = if (run.code) codeBackground else Color.Unspecified
        )
        when (val link = run.link) {
            is LinkTarget.Uri -> withLink(LinkAnnotation.Url(link.uri, LINK_STYLES)) { withStyle(span) { append(run.text) } }
            is LinkTarget.Date -> withLink(
                LinkAnnotation.Clickable("date:${link.date.token}", LINK_STYLES) { onDate(link.date) }
            ) { withStyle(span) { append(run.text) } }
            is LinkTarget.Memory -> withLink(
                LinkAnnotation.Clickable("memory:${link.id}", LINK_STYLES) { onMemory(link.id) }
            ) { withStyle(span) { append(run.text) } }
            null -> withStyle(span) { append(run.text) }
        }
    }
}

