package io.github.tebben.kist.ui.index

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What is known of a picked file before it is saved. */
internal data class PickedFile(val name: String?, val isImage: Boolean) {
    val extension: String? get() = name?.substringAfterLast('.', "")?.ifEmpty { null }
}

internal fun describePicked(context: Context, uri: Uri): PickedFile {
    val name = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
    val type = runCatching { context.contentResolver.getType(uri) }.getOrNull()
    return PickedFile(name, isImage = type == null || type.startsWith("image/"))
}

/** [uri] described off the main thread; a photo until it is known better. */
@Composable
internal fun rememberPickedFile(uri: Uri): PickedFile {
    val context = LocalContext.current
    val file by produceState(PickedFile(null, isImage = true), uri) { value = withContext(Dispatchers.IO) { describePicked(context, uri) } }
    return file
}

/** A picked photo before it is saved, or a file mark with its kind. */
@Composable
internal fun PickedPicture(uri: Uri, modifier: Modifier = Modifier) {
    val c = LocalIndexColors.current
    val context = LocalContext.current
    val file = rememberPickedFile(uri)
    val thumb by produceState<ImageBitmap?>(initialValue = null, key1 = uri) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.loadThumbnail(uri, Size(THUMB_PX, THUMB_PX), null).asImageBitmap() }.getOrNull()
        }
    }
    val bitmap = thumb
    if (bitmap != null) {
        Image(bitmap = bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
    } else {
        Box(modifier.background(c.sunk), contentAlignment = Alignment.Center) {
            GlyphTile(if (file.isImage) IxGlyph.IMAGE else IxGlyph.FILE, file.extension?.uppercase().orEmpty())
        }
    }
}

private const val THUMB_PX = 320

/** The square cross in the corner of a picture that takes it away. */
@Composable
internal fun BoxScope.RemoveKey(description: String, size: Dp = 24.dp, onRemove: () -> Unit) {
    val c = LocalIndexColors.current
    Box(
        Modifier.align(Alignment.TopEnd).size(size).background(c.ink)
            .clickable(role = Role.Button, onClickLabel = description, onClick = onRemove)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) { IxIcon(IxGlyph.CLOSE, c.bg, 14.dp) }
}

/** What is about to be saved with the note, above the writing line: one file with its name, or several in a row. */
@Composable
internal fun DraftAttachments(uris: List<Uri>, onRemove: (Uri) -> Unit) {
    if (uris.size == 1) SingleDraft(uris.single()) { onRemove(uris.single()) } else DraftStrip(uris, onRemove)
}

@Composable
private fun SingleDraft(uri: Uri, onRemove: () -> Unit) {
    val c = LocalIndexColors.current
    val file = rememberPickedFile(uri)
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(56.dp).background(c.sunk).border(IxStroke.tile, c.line)) {
            PickedPicture(uri, Modifier.fillMaxSize())
            RemoveKey("Remove attachment", onRemove = onRemove)
        }
        Column(Modifier.weight(1f)) {
            IxLabel("Attached")
            Text(file.name ?: "Photo", style = Ix.body, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** They will be one memory, which the line above them says, in the order they were picked. */
@Composable
private fun DraftStrip(uris: List<Uri>, onRemove: (Uri) -> Unit) {
    val c = LocalIndexColors.current
    val context = LocalContext.current
    val kinds by produceState(List(uris.size) { true }, uris) { value = withContext(Dispatchers.IO) { uris.map { describePicked(context, it).isImage } } }
    val row = rememberLazyListState()
    // A photo just taken is the last one: show that it is there.
    LaunchedEffect(uris.size) { row.scrollToItem(uris.lastIndex) }
    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        IxLabel("${countWords(kinds.count { it }, kinds.count { !it })} · one memory")
        LazyRow(state = row, contentPadding = PaddingValues(end = 16.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(uris, key = { it.toString() }) { uri ->
                Box(Modifier.size(64.dp).border(IxStroke.tile, c.line).padding(IxStroke.tile)) {
                    PickedPicture(uri, Modifier.fillMaxSize())
                    RemoveKey("Remove ${uris.indexOf(uri) + 1} of ${uris.size}") { onRemove(uri) }
                }
            }
        }
    }
}
