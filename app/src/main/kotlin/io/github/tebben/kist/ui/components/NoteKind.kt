package io.github.tebben.kist.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale

/** What a note's lead tile shows, read from the note's own text (ADR 0021): a list count, a link's site, or plain lines. */
internal sealed interface NoteKind {
    data object Plain : NoteKind
    data class Checklist(val items: Int, val done: Int) : NoteKind
    data class Link(val site: String) : NoteKind
}

private val LIST_ITEM = Regex("""^\s*(?:[-*•·+]|\d{1,2}[.)])\s+(?:\[( |x|X)]\s*)?\S""")
private val CHECKED = Regex("""^\s*(?:[-*•·+]|\d{1,2}[.)])\s+\[(x|X)]""")
private val URL = Regex("""https?://([^\s/?#]+)[^\s]*""")

/** Two or more list lines make a checklist; a note that is mostly one URL is a link; the rest stays plain. */
internal fun noteKindOf(text: String): NoteKind {
    val lines = text.lineSequence().toList()
    val items = lines.count { LIST_ITEM.containsMatchIn(it) }
    if (items >= 2) return NoteKind.Checklist(items, lines.count { CHECKED.containsMatchIn(it) })
    val url = URL.find(text)
    if (url != null) {
        val rest = text.replace(url.value, "").trim()
        if (rest.length <= 40) return NoteKind.Link(siteLabel(url.groupValues[1]))
    }
    return NoteKind.Plain
}

/** `www.youtube.com` → `YOUTUBE`, `docs.github.com` → `GITHUB`: the name people say, short enough for the tile. */
internal fun siteLabel(host: String): String {
    val parts = host.lowercase(Locale.ROOT).removePrefix("www.").split('.').filter { it.isNotBlank() }
    val name = when {
        parts.size >= 3 && parts[parts.size - 2].length <= 3 -> parts[parts.size - 3] // bbc.co.uk
        parts.size >= 2 -> parts[parts.size - 2]
        else -> parts.firstOrNull() ?: "LINK"
    }
    return name.uppercase(Locale.ROOT).take(8)
}

/** Two chain links on the diagonal: a note that is mostly a URL. */
@Composable
fun LinkGlyph(color: Color, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val stroke = 1.05.dp.toPx()
        val w = this.size.width
        val linkW = w * 0.46f
        val linkH = w * 0.26f
        val r = CornerRadius(linkH / 2, linkH / 2)
        rotate(-45f) {
            drawRoundRect(color, Offset(w * 0.12f, w * 0.37f), Size(linkW, linkH), r, style = Stroke(stroke))
            drawRoundRect(color, Offset(w * 0.42f, w * 0.37f), Size(linkW, linkH), r, style = Stroke(stroke))
        }
    }
}

/** Cooking pot with lid knob and two handles: recipe notes. */
@Composable
fun PotGlyph(color: Color, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val stroke = 1.05.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val body = Path().apply {
            moveTo(w * 0.22f, h * 0.44f)
            lineTo(w * 0.22f, h * 0.74f)
            quadraticTo(w * 0.22f, h * 0.84f, w * 0.32f, h * 0.84f)
            lineTo(w * 0.68f, h * 0.84f)
            quadraticTo(w * 0.78f, h * 0.84f, w * 0.78f, h * 0.74f)
            lineTo(w * 0.78f, h * 0.44f)
        }
        drawPath(body, color, style = Stroke(stroke, join = StrokeJoin.Round, cap = StrokeCap.Round))
        drawLine(color, Offset(w * 0.16f, h * 0.44f), Offset(w * 0.84f, h * 0.44f), stroke, StrokeCap.Round)
        drawLine(color, Offset(w * 0.10f, h * 0.54f), Offset(w * 0.22f, h * 0.54f), stroke, StrokeCap.Round)
        drawLine(color, Offset(w * 0.78f, h * 0.54f), Offset(w * 0.90f, h * 0.54f), stroke, StrokeCap.Round)
        drawLine(color, Offset(w * 0.30f, h * 0.36f), Offset(w * 0.70f, h * 0.36f), stroke, StrokeCap.Round)
        drawCircle(color, radius = w * 0.045f, center = Offset(w * 0.5f, h * 0.27f), style = Stroke(stroke))
    }
}
