package io.github.tebben.kist.ui.index

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.tebben.kist.core.data.FileSlot
import io.github.tebben.kist.core.model.MemoryFile
import io.github.tebben.kist.ui.components.LocalMemoryThumbnail
import java.io.File
import kotlin.math.roundToInt

/** A photo or file on the edit page: one the memory has, or one that is added when the page is saved. */
internal sealed interface EditFile {
    val key: String
    val isImage: Boolean
    val slot: FileSlot

    data class Saved(val file: MemoryFile, val onDisk: File?) : EditFile {
        override val key get() = file.relPath
        override val isImage get() = file.isImage
        override val slot get() = FileSlot.Kept(file.id)
    }

    data class Picked(val uri: Uri, override val isImage: Boolean) : EditFile {
        override val key get() = uri.toString()
        override val slot get() = FileSlot.Added(uri)
    }
}

/** [this] with the item at [from] moved to [to]. */
internal fun <T> List<T>.moved(from: Int, to: Int): List<T> = toMutableList().apply { add(to, removeAt(from)) }

private const val COLUMNS = 3
private val GAP = 4.dp

/**
 * The files of a memory as a grid of squares, numbered in the order the memory shows them, with a square that adds
 * more. A held one follows the finger and the others make room for it at once.
 */
@Composable
internal fun EditFiles(files: List<EditFile>, onChange: (List<EditFile>) -> Unit, picker: AttachmentPicker, modifier: Modifier = Modifier) {
    val c = LocalIndexColors.current
    val haptics = LocalHapticFeedback.current
    val now by rememberUpdatedState(files)
    val change by rememberUpdatedState(onChange)
    var held by remember { mutableStateOf<String?>(null) }
    var heldAt by remember { mutableStateOf(Offset.Zero) }
    var choosing by remember { mutableStateOf(false) }
    val canAdd = files.size < MemoryFile.MAX_PER_MEMORY

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val side = (maxWidth - GAP * (COLUMNS - 1)) / COLUMNS
        val step = with(LocalDensity.current) { (side + GAP).toPx() }
        fun cornerOf(index: Int) = Offset(index % COLUMNS * step, index / COLUMNS * step)
        val rows = (files.size + (if (canAdd) 1 else 0) + COLUMNS - 1) / COLUMNS
        Box(Modifier.fillMaxWidth().height(side * rows + GAP * (rows - 1).coerceAtLeast(0))) {
            files.forEachIndexed { index, file ->
                key(file.key) {
                    val lifted = held == file.key
                    val at = if (lifted) heldAt else cornerOf(index)
                    Box(
                        Modifier
                            .zIndex(if (lifted) 1f else 0f)
                            .offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }
                            .size(side)
                            .border(IxStroke.tile, if (lifted) c.accent else c.line)
                            .padding(IxStroke.tile)
                            .semantics(mergeDescendants = true) {
                                contentDescription = "${if (file.isImage) "Photo" else "File"} ${index + 1} of ${files.size}"
                                customActions = buildList {
                                    if (index > 0) add(CustomAccessibilityAction("Move earlier") { change(now.moved(index, index - 1)); true })
                                    if (index < files.lastIndex) add(CustomAccessibilityAction("Move later") { change(now.moved(index, index + 1)); true })
                                }
                            }
                            .pointerInput(file.key, step) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        heldAt = cornerOf(now.indexOfFirst { it.key == file.key })
                                        held = file.key
                                    },
                                    onDragEnd = { held = null },
                                    onDragCancel = { held = null }
                                ) { pointer, drag ->
                                    pointer.consume()
                                    heldAt += drag
                                    val column = ((heldAt.x + step / 2) / step).toInt().coerceIn(0, COLUMNS - 1)
                                    val row = ((heldAt.y + step / 2) / step).toInt().coerceAtLeast(0)
                                    val target = (row * COLUMNS + column).coerceAtMost(now.lastIndex)
                                    val from = now.indexOfFirst { it.key == file.key }
                                    if (from >= 0 && target != from) change(now.moved(from, target))
                                }
                            }
                    ) {
                        FilePicture(file)
                        if (files.size > 1) CountCorner("${index + 1}", Modifier.align(Alignment.BottomEnd))
                        RemoveKey("Remove ${if (file.isImage) "photo" else "file"} ${index + 1}", size = 32.dp) { change(now - file) }
                    }
                }
            }
            if (canAdd) {
                val at = cornerOf(files.size)
                Box(
                    Modifier.offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }.size(side).background(c.sunk).border(IxStroke.key, c.line)
                        .clickable(role = Role.Button, onClickLabel = "Add photos or files") { choosing = true },
                    contentAlignment = Alignment.Center
                ) { GlyphTile(IxGlyph.PLUS, "Add") }
            }
        }
    }
    if (choosing) {
        ChoiceDialog("Add", listOf("Take a photo", "Choose photos", "Choose files"), selected = -1, onDismiss = { choosing = false }) { index ->
            choosing = false
            when (index) {
                0 -> picker.camera()
                1 -> picker.photos()
                else -> picker.files()
            }
        }
    }
}

@Composable
private fun FilePicture(file: EditFile) = when (file) {
    is EditFile.Picked -> PickedPicture(file.uri, Modifier.fillMaxSize())
    is EditFile.Saved -> if (file.isImage && file.onDisk != null) {
        LocalMemoryThumbnail(file = file.onDisk, modifier = Modifier.fillMaxSize())
    } else {
        Box(Modifier.fillMaxSize().background(LocalIndexColors.current.sunk), contentAlignment = Alignment.Center) {
            GlyphTile(IxGlyph.FILE, file.file.extension?.uppercase().orEmpty())
        }
    }
}
