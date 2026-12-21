package io.github.tebben.kist.ui.components

import androidx.compose.foundation.layout.size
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
