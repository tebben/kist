package io.github.tebben.kist.ui.index

import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.ui.components.registerComposerTouchZone
import io.github.tebben.kist.ui.components.rememberKistHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** What the writing line does: write something down, or search and ask. */
internal enum class BarMode { SAVE, FIND }

/** The pages of the app, in the order the bar names them. */
internal enum class BarPage(val label: String) { SAVE("Save"), FIND("Find"), CALENDAR("Calendar"), MAP("Map") }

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
    val onStop: () -> Unit,
    /** How many entries match the text, or null when there is nothing to count. */
    val hits: Int? = null
)

/**
 * The one bar, on every page and set on the same columns as the list above it. The writing line is the next entry:
 * the time stands in the time column and the text starts where every entry's text starts. In Find that column counts
 * the hits. Under one thin rule stand the four pages ([BarPages]); while there is something to save they make way
 * for the tools and the orange Save key, so the bar keeps its height when you start to type. Calendar and Map have
 * nothing to write, so there the bar is the pages alone. [status] is the short sentence shown while Kist is working;
 * [onNewQuestion] shows the key that starts a new conversation.
 */
@Composable
internal fun IndexBar(
    page: BarPage,
    onSelectPage: (BarPage) -> Unit,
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
    modifier: Modifier = Modifier,
    onNewQuestion: (() -> Unit)? = null
) {
    val c = LocalIndexColors.current
    val onFind = page == BarPage.FIND
    val writes = page == BarPage.SAVE || onFind
    val haptics = rememberKistHaptics()
    val canSave = page == BarPage.SAVE && (draftText.isNotBlank() || draftMediaUri != null)
    Column(modifier.fillMaxWidth().background(c.bg).registerComposerTouchZone()) {
        if (status != null) IxWorkingRule(thick = c.ruleThick) else IxRule()
        if (writes) Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (onFind) FindGutter(find.hits) else NowGutter()
            Column(Modifier.weight(1f)) {
                if (onFind) {
                    Row(Modifier.padding(end = 16.dp)) {
                        BarField(
                            value = find.text,
                            onValueChange = find.onTextChange,
                            placeholder = find.placeholder,
                            focusRequester = focusRequester,
                            onFocusChange = onFocusChange,
                            singleLine = true,
                            imeAction = ImeAction.Search,
                            onImeAction = find.onSubmit,
                            modifier = Modifier.weight(1f),
                            caption = status
                        )
                        if (!find.busy) {
                            if (find.text.isNotEmpty()) BarTool(IxGlyph.CLOSE, "Clear") { find.onTextChange("") }
                            else if (onNewQuestion != null) BarWord("New", IxGlyph.PLUS, "New question", onNewQuestion)
                        }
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
                    if (draftMediaUri != null) DraftAttachment(draftMediaUri, onRemoveMedia)
                    // The writing line keeps its place in this row whatever is beside it, so it never drops its focus.
                    Row(Modifier.padding(end = if (canSave) 16.dp else 0.dp)) {
                        BarField(
                            value = draftText,
                            onValueChange = onDraftTextChange,
                            placeholder = if (draftMediaUri != null) "Add a note to it…" else "Write a note…",
                            focusRequester = focusRequester,
                            onFocusChange = onFocusChange,
                            singleLine = false,
                            imeAction = ImeAction.Default,
                            onImeAction = {},
                            modifier = Modifier.weight(1f),
                            caption = status
                        )
                        if (!canSave) CaptureTools(onCamera, onPhotos, onFile)
                    }
                }
            }
        }
        if (writes) IxRule(Modifier.padding(horizontal = 16.dp), thick = 1.dp, color = c.hair)
        if (canSave) {
            Row(Modifier.fillMaxWidth().height(BAR_FOOT).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.padding(start = TEXT_COLUMN).offset(x = -TOOL_INSET)) { CaptureTools(onCamera, onPhotos, onFile) }
                Box(Modifier.weight(1f))
                IxKey("Save", { haptics.confirm(); onSave() }, Modifier.width(120.dp), icon = IxGlyph.CHECK, style = IxKeyStyle.PRIMARY, height = 44.dp)
            }
        } else {
            BarPages(page, onSelectPage)
        }
    }
}

/** Height of the bar's lower row, the same for the pages and for the tools with the Save key. */
private val BAR_FOOT = 48.dp

/** From the page margin to where the text of an entry starts: the time column and its gap, as in [EntryRow]. */
private val TEXT_COLUMN = 56.dp

/** Space between a tool's touch area and its icon. It is also what puts the last icon on the page's right margin. */
private val TOOL_INSET = 11.dp

/** The time column beside the writing line: what you write now is saved at this time. */
@Composable
private fun NowGutter() = BarGutter(rememberMinute().toString(), "now")

/** The same column in Find: how many entries match, or a plain search mark while there is nothing to count. */
@Composable
private fun FindGutter(hits: Int?) {
    if (hits != null) BarGutter(hits.toString(), if (hits == 1) "hit" else "hits")
    else Box(Modifier.width(44.dp).height(44.dp), contentAlignment = Alignment.CenterStart) { IxIcon(IxGlyph.SEARCH, LocalIndexColors.current.ink3, 20.dp) }
}

@Composable
private fun BarGutter(value: String, label: String) {
    val c = LocalIndexColors.current
    Column(Modifier.width(44.dp).height(44.dp).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.Center) {
        Text(value, style = Ix.mono.copy(fontSize = 12.5.sp), color = c.ink, maxLines = 1, softWrap = false)
        Text(label, style = Ix.label.copy(letterSpacing = 0.sp), color = c.ink3, maxLines = 1)
    }
}

/**
 * The pages side by side in one heavy size; the one you are in is in ink, the others in grey. The first word starts on
 * the left margin, the last ends on the right one, and the white between the words is the same everywhere, so one more
 * page only narrows it. Touch areas meet halfway between two words and run on to the screen's edges.
 */
@Composable
internal fun BarPages(current: BarPage, onSelect: (BarPage) -> Unit) {
    val density = LocalDensity.current
    // The words stop growing where four of them would no longer fit on a narrow phone.
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.3f))) {
        Layout(
            content = {
                BarPage.entries.forEach { page ->
                    val alignment = when (page) {
                        BarPage.entries.first() -> Alignment.CenterStart
                        BarPage.entries.last() -> Alignment.CenterEnd
                        else -> Alignment.Center
                    }
                    BarPageCell(page, on = page == current, alignment = alignment) { onSelect(page) }
                }
            },
            modifier = Modifier.fillMaxWidth().height(BAR_FOOT)
        ) { cells, constraints ->
            // The outer words bring their page margin with them.
            val words = cells.map { it.maxIntrinsicWidth(constraints.maxHeight) }
            val half = ((constraints.maxWidth - words.sum()) / (2f * (cells.size - 1))).coerceAtLeast(0f)
            // Edges are rounded from exact positions, so the white never differs by more than a pixel.
            var edge = 0f
            val placed = cells.mapIndexed { index, cell ->
                val start = edge
                edge += words[index] + if (index == 0 || index == cells.lastIndex) half else 2 * half
                start.roundToInt() to cell.measure(Constraints.fixed(edge.roundToInt() - start.roundToInt(), constraints.maxHeight))
            }
            layout(constraints.maxWidth, constraints.maxHeight) { placed.forEach { (x, cell) -> cell.placeRelative(x, 0) } }
        }
    }
}

@Composable
private fun BarPageCell(page: BarPage, on: Boolean, alignment: Alignment, onClick: () -> Unit) {
    val c = LocalIndexColors.current
    // A held word lights up in ink, as it will stand once you are there. No tint behind it: a block has no edge to
    // stand on in a row without boxes. The indication is only there for its haptic tick.
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        Modifier
            .fillMaxSize()
            .clickable(interactionSource = interaction, indication = TickOnly, role = Role.Tab, onClick = onClick)
            .semantics {
                contentDescription = page.label + " tab"
                selected = on
            },
        contentAlignment = alignment
    ) {
        Text(
            page.label,
            style = Ix.heavy(18f, -0.033f),
            color = if (on || pressed) c.ink else c.ink3,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(
                start = if (alignment == Alignment.CenterStart) 16.dp else 0.dp,
                end = if (alignment == Alignment.CenterEnd) 16.dp else 0.dp
            )
        )
    }
}

private val TickOnly = IxIndication(Color.Transparent)

@Composable
private fun CaptureTools(onCamera: () -> Unit, onPhotos: () -> Unit, onFile: () -> Unit) {
    Row {
        BarTool(IxGlyph.CAMERA, "Camera", onCamera)
        BarTool(IxGlyph.IMAGE, "Photos", onPhotos)
        BarTool(IxGlyph.FILE, "File", onFile)
    }
}

/** A word with its icon on the writing line: New question. */
@Composable
private fun BarWord(label: String, glyph: IxGlyph, description: String, onClick: () -> Unit) {
    val c = LocalIndexColors.current
    Row(
        Modifier.height(44.dp).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description }.padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        IxIcon(glyph, c.ink, 17.dp)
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

/**
 * The writing line: large text straight on the page, with an orange cursor and nothing drawn around it. While it is
 * empty, [caption] stands under the placeholder like the meta line of an entry, without making the line taller.
 */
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
    modifier: Modifier = Modifier,
    caption: String? = null
) {
    val c = LocalIndexColors.current
    val style = Ix.field.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight(500))
    val captioned = caption != null && value.isEmpty()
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
            .padding(vertical = if (captioned) 2.dp else 10.dp),
        decorationBox = { inner ->
            Column {
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(placeholder, style = style, color = c.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
                if (captioned) IxLabel(caption.orEmpty(), color = c.ink2)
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
            runCatching { context.contentResolver.loadThumbnail(uri, android.util.Size(192, 192), null).asImageBitmap() }.getOrNull()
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
