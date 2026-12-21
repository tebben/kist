package io.github.tebben.kist.ui.index

import android.net.Uri
import android.provider.OpenableColumns
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.ui.components.rememberKistHaptics
import io.github.tebben.kist.ui.components.registerComposerTouchZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class BarMode(val label: String) { SAVE("Save"), FIND("Find") }

/** Everything the Find side of the bar needs; kept together so the bar's signature stays readable. */
internal class FindBarState(
    val text: String,
    val onTextChange: (String) -> Unit,
    val placeholder: String,
    /** The arrow key: ask Kist the text as a question. */
    val onAsk: () -> Unit,
    /** The keyboard's search action. */
    val onSubmit: () -> Unit,
    val busy: Boolean,
    val onStop: () -> Unit
)

/**
 * The one bar, set like a line of type instead of a row of boxes: a single rule on top, a line of words (**Save**,
 * **Find**, and the lighter **Calendar** and **Map** on the right) with the orange square from the wordmark beside the active one, then the
 * writing line itself, with no frame around it. Save and Find share that line: text on the left, the tools and
 * the one orange key on the right. [status] is the plain sentence shown while Kist is working; [onNewQuestion]
 * shows the key that starts a new conversation.
 */
@Composable
internal fun IndexBar(
    mode: BarMode,
    onSelectMode: (BarMode) -> Unit,
    status: String?,
    draftText: String,
    onDraftTextChange: (String) -> Unit,
    draftMediaUri: Uri?,
    onRemoveMedia: () -> Unit,
    onCamera: () -> Unit,
    onPhotos: () -> Unit,
    onFile: () -> Unit,
    onSave: () -> Unit,
    find: FindBarState,
    focusRequester: FocusRequester,
    onFocusChange: (Boolean) -> Unit,
    onCalendar: () -> Unit,
    onMap: () -> Unit,
    modifier: Modifier = Modifier,
    onNewQuestion: (() -> Unit)? = null
) {
    val c = LocalIndexColors.current
    val onFind = mode == BarMode.FIND
    val haptics = rememberKistHaptics()
    Column(modifier.fillMaxWidth().background(c.bg).registerComposerTouchZone()) {
        if (status != null) IxWorkingRule(thick = 2.dp) else IxRule(thick = 1.5.dp, color = c.line)
        Row(Modifier.fillMaxWidth().height(40.dp).padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BarMode.entries.forEach { tab ->
                val on = tab == mode
                // The square grows out of nothing beside the word that is on: the wordmark's full stop, moved.
                val mark by animateDpAsState(if (on) 8.dp else 0.dp, IxMotion.fast(), label = "mode mark")
                Row(
                    Modifier
                        .fillMaxHeight()
                        .clickable(role = Role.Tab) {
                            if (tab != mode) haptics.tick()
                            onSelectMode(tab)
                        }
                        .semantics { contentDescription = tab.label + " tab" }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(mark).background(c.accent))
                    Box(Modifier.width(if (on) 7.dp else 0.dp))
                    Text(tab.label, style = Ix.heavy(17f, -0.02f), color = if (on) c.ink else c.ink3)
                }
            }
            Box(Modifier.weight(1f))
            when {
                status != null -> IxLabel(status, color = c.ink2, modifier = Modifier.padding(end = 10.dp))
                onNewQuestion != null -> BarWord("New question", IxGlyph.PLUS, onNewQuestion)
            }
            // The two other views of the archive: one tap from anywhere, set lighter than the two modes.
            BarWord("Calendar", null, onCalendar)
            BarWord("Map", null, onMap)
        }
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 8.dp)) {
            if (onFind) {
                Row(verticalAlignment = Alignment.Bottom) {
                    BarField(
                        value = find.text,
                        onValueChange = find.onTextChange,
                        placeholder = find.placeholder,
                        focusRequester = focusRequester,
                        onFocusChange = onFocusChange,
                        singleLine = true,
                        imeAction = ImeAction.Search,
                        onImeAction = find.onSubmit,
                        modifier = Modifier.weight(1f)
                    )
                    if (find.text.isNotEmpty() && !find.busy) BarTool(IxGlyph.CLOSE, "Clear") { find.onTextChange("") }
                    when {
                        find.busy -> IxKey("Stop", find.onStop, Modifier.padding(start = 4.dp), icon = IxGlyph.STOP, style = IxKeyStyle.FILLED, height = 44.dp)
                        else -> IxKey(
                            null,
                            if (find.text.isBlank()) ({}) else find.onAsk,
                            Modifier.padding(start = 4.dp).width(52.dp),
                            icon = IxGlyph.UP,
                            style = if (find.text.isBlank()) IxKeyStyle.OFF else IxKeyStyle.PRIMARY,
                            height = 44.dp,
                            description = "Ask Kist"
                        )
                    }
                }
            } else {
                val canSave = draftText.isNotBlank() || draftMediaUri != null
                if (draftMediaUri != null) DraftAttachment(draftMediaUri, onRemoveMedia)
                // The writing line keeps its place in this row whatever is beside it, so it never drops its focus.
                Row(verticalAlignment = Alignment.Bottom) {
                    BarField(
                        value = draftText,
                        onValueChange = onDraftTextChange,
                        placeholder = if (draftMediaUri != null) "Add a note to it…" else "Write a note…",
                        focusRequester = focusRequester,
                        onFocusChange = onFocusChange,
                        singleLine = false,
                        imeAction = ImeAction.Default,
                        onImeAction = {},
                        modifier = Modifier.weight(1f)
                    )
                    if (!canSave) {
                        BarTool(IxGlyph.CAMERA, "Camera", onCamera)
                        BarTool(IxGlyph.IMAGE, "Photos", onPhotos)
                        BarTool(IxGlyph.FILE, "File", onFile)
                    }
                }
                if (canSave) {
                    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.offset(x = (-12).dp)) {
                            BarTool(IxGlyph.CAMERA, "Camera", onCamera)
                            BarTool(IxGlyph.IMAGE, "Photos", onPhotos)
                            BarTool(IxGlyph.FILE, "File", onFile)
                        }
                        Box(Modifier.weight(1f))
                        IxKey("Save", { haptics.confirm(); onSave() }, Modifier.width(132.dp), icon = IxGlyph.CHECK, style = IxKeyStyle.PRIMARY, height = 44.dp)
                    }
                }
            }
        }
    }
}

/** A word with its icon on the bar's top line: Menu, New question. */
@Composable
private fun BarWord(label: String, glyph: IxGlyph?, onClick: () -> Unit) {
    val c = LocalIndexColors.current
    Row(
        Modifier.fillMaxHeight().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        if (glyph != null) IxIcon(glyph, c.ink, 17.dp)
        Text(label, style = Ix.key, color = c.ink, maxLines = 1)
    }
}

/** A tool on the writing line: an icon with a full-size touch area and no frame. */
@Composable
private fun BarTool(glyph: IxGlyph, description: String, onClick: () -> Unit) {
    val c = LocalIndexColors.current
    Box(
        Modifier.size(44.dp).clickable(role = Role.Button, onClickLabel = description, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) { IxIcon(glyph, c.ink, 21.dp) }
}

/** The writing line: large text straight on the page, with an orange cursor and nothing drawn around it. */
@Composable
internal fun BarField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    focusRequester: FocusRequester,
    onFocusChange: (Boolean) -> Unit,
    singleLine: Boolean,
    imeAction: ImeAction,
    onImeAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalIndexColors.current
    val style = Ix.field.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight(500))
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        textStyle = style.copy(color = c.ink),
        cursorBrush = SolidColor(c.accent),
        singleLine = singleLine,
        maxLines = if (singleLine) 1 else 6,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onImeAction() }, onSearch = { onImeAction() }, onSend = { onImeAction() }),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .focusRequester(focusRequester)
            .onFocusChanged { onFocusChange(it.isFocused) }
            .padding(vertical = 10.dp),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(placeholder, style = style, color = c.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                inner()
            }
        }
    )
}

/** The picked photo or file above the note box, with its own remove key. */
@Composable
private fun DraftAttachment(uri: Uri, onRemove: () -> Unit) {
    val c = LocalIndexColors.current
    val context = LocalContext.current
    val thumb by produceState<ImageBitmap?>(initialValue = null, key1 = uri) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.loadThumbnail(uri, Size(192, 192), null).asImageBitmap() }.getOrNull()
        }
    }
    val name by produceState<String?>(initialValue = null, key1 = uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            }.getOrNull()
        }
    }
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(56.dp).background(c.sunk).border(1.5.dp, c.line)) {
            val bitmap = thumb
            if (bitmap != null) {
                Image(bitmap = bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { IxIcon(IxGlyph.FILE, c.ink, 24.dp) }
            }
            Box(
                Modifier.align(Alignment.TopEnd).size(24.dp).background(c.ink).clickable(role = Role.Button, onClickLabel = "Remove attachment", onClick = onRemove),
                contentAlignment = Alignment.Center
            ) { IxIcon(IxGlyph.CLOSE, c.bg, 14.dp) }
        }
        Column(Modifier.weight(1f)) {
            IxLabel("Attached")
            Text(name ?: "Photo", style = Ix.body, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
