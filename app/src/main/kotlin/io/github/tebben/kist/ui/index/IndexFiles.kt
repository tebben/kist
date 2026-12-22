package io.github.tebben.kist.ui.index

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryFile
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.ui.components.LocalMemoryThumbnail
import io.github.tebben.kist.ui.components.ThumbnailCache
import java.io.File
import kotlinx.coroutines.launch

/** `5 photos · 1 file`. */
internal fun countWords(photos: Int, files: Int): String = listOfNotNull(
    if (photos > 0) "$photos ${if (photos == 1) "photo" else "photos"}" else null,
    if (files > 0) "$files ${if (files == 1) "file" else "files"}" else null
).joinToString(" · ")

/** What a memory with several files says it is: `5 photos · 1 file`, or `Receipt · 2 photos` when it is more than that. */
internal fun filesWord(record: MemoryRecord): String {
    if (record.files.size < 2) return typeWord(record)
    val count = countWords(record.files.count { it.isImage }, record.files.count { !it.isImage })
    return if (record.mediaType == MediaType.PHOTO || record.mediaType == null) count else "${typeWord(record)} · $count"
}

/** What the files of [record] are called in a sentence: photo, photos, file or files. */
internal fun mediaNoun(record: MemoryRecord): String = when {
    record.files.size < 2 -> if (record.files.firstOrNull()?.isImage == false) "file" else "photo"
    record.files.all { it.isImage } -> "photos"
    else -> "files"
}

/** The number in the corner of a photo: how many there are (`5`), or which one this is (`2/5`). */
@Composable
internal fun CountCorner(text: String, modifier: Modifier = Modifier, large: Boolean = false) {
    val c = LocalIndexColors.current
    Box(
        modifier.background(c.ink).padding(horizontal = if (large) 9.dp else 5.dp, vertical = if (large) 4.dp else 1.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = Ix.heavy(if (large) 17f else 12.5f, 0f), color = c.bg, maxLines = 1)
    }
}

/** One photo across the full width of the page, or several to swipe through with a strip of all of them below. */
@Composable
internal fun PhotoPlates(photos: List<Pair<MemoryFile, File>>, shown: Int, onOpen: (MemoryFile) -> Unit) {
    val pager = rememberPagerState(initialPage = shown.coerceIn(photos.indices)) { photos.size }
    // Back from the full-screen viewer, the page shows the photo that was last looked at there.
    LaunchedEffect(shown) { if (shown in photos.indices) pager.scrollToPage(shown) }
    HorizontalPager(pager, Modifier.fillMaxWidth().height(PLATE_HEIGHT), key = { photos[it].first.relPath }) { at ->
        val (photo, file) = photos[at]
        Box(
            Modifier.fillMaxSize().background(LocalIndexColors.current.sunk)
                .clickable(onClickLabel = if (photos.size > 1) "View photo ${at + 1} of ${photos.size}" else "View photo") { onOpen(photo) }
        ) {
            LocalMemoryThumbnail(file = file, modifier = Modifier.fillMaxSize(), maxSidePx = ThumbnailCache.INSPECTOR_MAX_SIDE_PX)
            if (photos.size > 1) CountCorner("${at + 1}/${photos.size}", Modifier.align(Alignment.BottomEnd), large = true)
        }
    }
    if (photos.size > 1) {
        val scope = rememberCoroutineScope()
        PhotoStrip(photos.map { it.second }, pager.currentPage) { at -> scope.launch { pager.scrollToPage(at) } }
    }
}

private val PLATE_HEIGHT = 300.dp

/** Every photo small, five across the page; a bar under the one shown above. More than five scroll sideways. */
@Composable
private fun PhotoStrip(files: List<File>, current: Int, onPick: (Int) -> Unit) {
    val c = LocalIndexColors.current
    val row = rememberLazyListState()
    LaunchedEffect(current) {
        val visible = row.layoutInfo.visibleItemsInfo.filter { it.offset >= 0 && it.offset + it.size <= row.layoutInfo.viewportEndOffset }
        if (visible.isNotEmpty() && visible.none { it.index == current }) row.animateScrollToItem((current - 2).coerceAtLeast(0))
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = STRIP_GAP)) {
        // A sixth photo shows its edge, so the row is seen to go on.
        val across = if (files.size > 5) 5.4f else 5f
        val side = (maxWidth - STRIP_GAP * (across.toInt() - 1)) / across
        LazyRow(state = row, horizontalArrangement = Arrangement.spacedBy(STRIP_GAP)) {
            itemsIndexed(files, key = { _, file -> file.path }) { at, file ->
                Column(
                    Modifier.width(side).clickable(role = Role.Tab) { onPick(at) }.semantics {
                        contentDescription = "Photo ${at + 1} of ${files.size}"
                        selected = at == current
                    }
                ) {
                    LocalMemoryThumbnail(file = file, modifier = Modifier.size(side))
                    Box(Modifier.fillMaxWidth().padding(top = 3.dp).height(4.dp).background(if (at == current) c.ink else Color.Transparent))
                }
            }
        }
    }
}

private val STRIP_GAP = 4.dp
