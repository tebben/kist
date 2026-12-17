package io.github.tebben.kist.ui.stream

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Size
import androidx.compose.foundation.Image
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import io.github.tebben.kist.location.PickPhotoWithLocation
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import io.github.tebben.kist.widget.QuickCaptureMode
import io.github.tebben.kist.widget.QuickCaptureRequest
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.StreamPaging
import io.github.tebben.kist.ui.components.CameraGlyph
import io.github.tebben.kist.ui.components.CloseGlyph
import io.github.tebben.kist.ui.components.FileGlyph
import io.github.tebben.kist.ui.components.GalleryGlyph
import io.github.tebben.kist.ui.components.KeyCap
import io.github.tebben.kist.ui.components.MemoryCardView
import io.github.tebben.kist.ui.components.SendArrowGlyph
import io.github.tebben.kist.ui.components.rememberKeyboardDismiss
import io.github.tebben.kist.ui.components.rememberScrollToDismissConnection
import io.github.tebben.kist.ui.theme.KistSpacing
import io.github.tebben.kist.ui.theme.LocalKistColors
import kotlinx.coroutines.flow.distinctUntilChanged
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.delay
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer

private const val SAVED_GLIDE_MAX_ITEMS = 8
private const val SAVED_HIGHLIGHT_ALPHA = 0.22f
private const val SAVED_HIGHLIGHT_HOLD_MS = 900L
private const val SAVED_HIGHLIGHT_FADE_MS = 900

/** Washes the card's own pixels (ticket notches stay cut out) in [color] at the alpha [amount] reads. */
private fun Modifier.savedFlash(color: Color, amount: () -> Float): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val a = amount()
        if (a > 0f) drawRect(color.copy(alpha = a), blendMode = BlendMode.SrcAtop)
    }

@Composable
fun StreamScreen(
    memories: List<MemoryRecord>,
    draftText: String,
    draftMediaUri: Uri?,
    enginePillLabel: String,
    isEngineDownloading: Boolean,
    hasActiveEngine: Boolean,
    onDraftTextChange: (String) -> Unit,
    /** Attaches (or with `null` removes) the draft image; its type is detected after saving. */
    onDraftMediaChange: (Uri?) -> Unit,
    onSubmitCapture: () -> Unit,
    onSelectMemory: (MemoryRecord) -> Unit,
    onOpenMedia: (MemoryRecord) -> Unit,
    onOpenEngine: () -> Unit,
    resolveMediaFile: (String?) -> File?,
    modifier: Modifier = Modifier,
    quickCapture: QuickCaptureRequest? = null,
    onConsumeQuickCapture: () -> Unit = {},
    /** Older images/files never typed by detection; > 0 shows the re-index banner. */
    reindexCount: Int = 0,
    isReindexing: Boolean = false,
    onReindex: () -> Unit = {},
    onDismissReindex: () -> Unit = {},
    /** Size of the loaded window; the Stream asks for the next page as the user nears its end. */
    loadedLimit: Int = Int.MAX_VALUE,
    onLoadMore: () -> Unit = {},
    /** A memory the user just saved: the Stream scrolls to wherever it sorts and briefly lights it up. */
    jumpToMemoryId: Long? = null,
    onJumpHandled: () -> Unit = {}
) {
    val colors = LocalKistColors.current
    val context = LocalContext.current
    // Saveable: the camera app may outlive our process while the user frames the shot.
    var pendingCameraUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    val composerFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val dismissKeyboard = rememberKeyboardDismiss()
    var isComposerFocused by remember { mutableStateOf(false) }
    val scrollDismissConnection = rememberScrollToDismissConnection(
        isInputFocused = { isComposerFocused },
        onDismiss = dismissKeyboard
    )

    val galleryPicker = rememberLauncherForActivityResult(
        // Asks the picker to keep GPS tags so picked photos get a place (it strips them by default).
        contract = PickPhotoWithLocation()
    ) { uri ->
        if (uri != null) onDraftMediaChange(uri)
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { captured ->
        val uri = pendingCameraUri
        if (captured && uri != null) onDraftMediaChange(uri)
    }

    fun launchCamera() {
        val uri = createTempCameraUri(context)
        pendingCameraUri = uri
        cameraLauncher.launch(uri)
    }

    // Small files only: PDFs (e.g. receipts from email), plain text, and Markdown.
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onDraftMediaChange(uri)
    }

    fun launchGallery() {
        galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    // Home-screen widget shortcut (roadmap 3.3): jump straight into the composer or the camera.
    LaunchedEffect(quickCapture?.id) {
        val request = quickCapture ?: return@LaunchedEffect
        onConsumeQuickCapture()
        when (request.mode) {
            QuickCaptureMode.NOTE -> {
                composerFocus.requestFocus()
                keyboard?.show()
            }
            QuickCaptureMode.CAMERA -> launchCamera()
            QuickCaptureMode.GALLERY -> launchGallery()
        }
    }

    Column(modifier = modifier.fillMaxSize().background(colors.canvas)) {

        val listState = rememberLazyListState()
        val showsBanner = reindexCount > 0 || isReindexing
        val currentMemoryCount by rememberUpdatedState(memories.size)
        val currentLimit by rememberUpdatedState(loadedLimit)
        val currentOnLoadMore by rememberUpdatedState(onLoadMore)
        LaunchedEffect(listState, showsBanner) {
            snapshotFlow {
                val lastItem = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                lastItem - if (showsBanner) 1 else 0
            }
                .distinctUntilChanged()
                .collect { lastCard ->
                    if (StreamPaging.shouldLoadMore(lastCard, currentMemoryCount, currentLimit)) currentOnLoadMore()
                }
        }

        // Bring the user's own new capture into view: the top when it is the newest, otherwise its slot
        // (an old photo sorts by its EXIF date). Background refreshes never move the list.
        var highlightedId by remember { mutableStateOf<Long?>(null) }
        val currentMemories by rememberUpdatedState(memories)
        val currentOnJumpHandled by rememberUpdatedState(onJumpHandled)
        LaunchedEffect(jumpToMemoryId) {
            val id = jumpToMemoryId ?: return@LaunchedEffect
            val cardIndex = currentMemories.indexOfFirst { it.raw.id == id }
            val layout = listState.layoutInfo
            val alreadyVisible = layout.visibleItemsInfo.any {
                it.key == id && it.offset >= layout.viewportStartOffset &&
                    it.offset + it.size <= layout.viewportEndOffset
            }
            val target = StreamPaging.scrollTargetForSaved(cardIndex, if (showsBanner) 1 else 0, alreadyVisible)
            if (cardIndex >= 0) highlightedId = id
            if (target != null) {
                // Glide over a few cards; a long way down jumps, so the user is not watching a blur.
                if (abs(target - listState.firstVisibleItemIndex) <= SAVED_GLIDE_MAX_ITEMS) {
                    listState.animateScrollToItem(target)
                } else {
                    listState.scrollToItem(target)
                }
            }
            currentOnJumpHandled()
        }
        val highlight = remember { Animatable(0f) }
        LaunchedEffect(highlightedId) {
            if (highlightedId == null) return@LaunchedEffect
            highlight.snapTo(SAVED_HIGHLIGHT_ALPHA)
            delay(SAVED_HIGHLIGHT_HOLD_MS)
            highlight.animateTo(0f, tween(SAVED_HIGHLIGHT_FADE_MS))
            highlightedId = null
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .nestedScroll(scrollDismissConnection),
            contentPadding = PaddingValues(
                horizontal = KistSpacing.screenPad,
                vertical = 14.dp
            ),
            verticalArrangement = Arrangement.spacedBy(KistSpacing.cardGap)
        ) {
            if (reindexCount > 0 || isReindexing) {
                item(key = "reindex-banner") {
                    ReindexBanner(reindexCount, isReindexing, onReindex, onDismissReindex)
                }
            }
            if (memories.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.card)
                            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = KistSpacing.cardPadH, vertical = KistSpacing.cardPadV),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "INBOX EMPTY",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.signal,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Drop a quick fact, photo, screenshot, receipt, or small PDF / text file below. Kist works out what it is, saves it locally to Inbox, and indexes it in the background.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.muted
                        )
                    }
                }
            } else {
                items(
                    items = memories,
                    key = { it.raw.id },
                    contentType = { it.raw.kind }
                ) { record ->
                    MemoryCardView(
                        record = record,
                        mediaFile = resolveMediaFile(record.raw.mediaRelPath),
                        modifier = if (record.raw.id == highlightedId) {
                            Modifier.savedFlash(colors.signal) { highlight.value }
                        } else {
                            Modifier
                        },
                        showTags = false,
                        onClick = { onSelectMemory(record) },
                        onOpenMedia = { onOpenMedia(record) }
                    )
                }
            }
        }

        // Quick Capture Instrument Bar (no mic/voice button in v1)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.canvas)
                .padding(horizontal = KistSpacing.screenPad, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (draftMediaUri != null) {
                AttachmentTray(uri = draftMediaUri, onRemove = { onDraftMediaChange(null) })
            }

            val canSend = draftText.isNotBlank() || draftMediaUri != null
            fun submitCapture() {
                if (!canSend) return
                dismissKeyboard()
                onSubmitCapture()
            }
            // Capture deck: a recessed tape-label field over a row of keys. Every key here writes to the
            // archive, so they all carry the capture colour; SAVE fills orange once there is something to save.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.recessed)
                    .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 12.dp)
            ) {
                if (draftText.isEmpty()) {
                    Text(
                        text = "Drop a fact, photo, or file...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted
                    )
                }
                BasicTextField(
                    value = draftText,
                    onValueChange = onDraftTextChange,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.ink),
                    cursorBrush = SolidColor(colors.signal),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Send
                    ),
                    keyboardActions = KeyboardActions(
                        onSend = { submitCapture() }
                    ),
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(composerFocus)
                        .onFocusChanged { isComposerFocused = it.isFocused }
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val keyMod = Modifier.weight(1f).height(44.dp)
                KeyCap(color = colors.signal, armed = false, onClick = { launchCamera() }, modifier = keyMod, showLed = false) { ink ->
                    CameraGlyph(color = ink, size = 16.dp)
                    Text("cam", style = MaterialTheme.typography.labelMedium, color = ink)
                }
                KeyCap(color = colors.signal, armed = false, onClick = { launchGallery() }, modifier = keyMod, showLed = false) { ink ->
                    GalleryGlyph(color = if (draftMediaUri != null) colors.signal else ink, size = 16.dp)
                    Text("img", style = MaterialTheme.typography.labelMedium, color = ink)
                }
                KeyCap(
                    color = colors.signal,
                    armed = false,
                    onClick = { filePicker.launch(ATTACHABLE_FILE_MIMES) },
                    modifier = keyMod,
                    showLed = false
                ) { ink ->
                    FileGlyph(color = ink, size = 16.dp)
                    Text("file", style = MaterialTheme.typography.labelMedium, color = ink)
                }
                KeyCap(
                    color = colors.signal,
                    armed = canSend,
                    enabled = canSend,
                    onClick = ::submitCapture,
                    modifier = Modifier.weight(1.6f).height(44.dp)
                ) { ink ->
                    Text("save", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
                    SendArrowGlyph(color = ink, size = 14.dp)
                }
            }
        }
    }
}

/** One-time nudge after the media-type update: older captures are typed only after a re-index. */
@Composable
private fun ReindexBanner(count: Int, isReindexing: Boolean, onReindex: () -> Unit, onDismiss: () -> Unit) {
    val colors = LocalKistColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
            .padding(horizontal = KistSpacing.cardPadH, vertical = KistSpacing.cardPadV),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = if (isReindexing) "RE-INDEXING VAULT…" else "NEW: AUTOMATIC TYPES",
            style = MaterialTheme.typography.labelSmall,
            color = colors.signal,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = if (isReindexing) {
                "Reading text and detecting photo, screenshot, receipt, or document. You can keep using Kist."
            } else {
                "$count older ${if (count == 1) "image or file" else "images and files"} can be re-checked to detect " +
                    "screenshots, receipts, and documents and make their text searchable."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )
        if (!isReindexing) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    text = "RE-INDEX NOW",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.ink,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable(onClick = onReindex)
                )
                Text(
                    text = "LATER",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable(onClick = onDismiss)
                )
            }
        }
    }
}

private val ATTACHABLE_FILE_MIMES = arrayOf("application/pdf", "text/plain", "text/markdown", "text/x-markdown")

/** What the composer shows for a pending attachment; the repository makes the real image-vs-file call on save. */
private data class AttachmentPreview(val kindLabel: String, val name: String, val isImage: Boolean, val thumbnail: ImageBitmap?)

private fun describeAttachment(context: Context, uri: Uri): AttachmentPreview {
    val resolver = context.contentResolver
    val mime = resolver.getType(uri).orEmpty()
    val isImage = mime.startsWith("image/")
    val name = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment ?: "attachment"
    val kindLabel = when {
        isImage -> "IMAGE"
        mime == "application/pdf" -> "PDF"
        else -> "FILE"
    }
    val thumbnail = if (isImage) {
        runCatching { resolver.loadThumbnail(uri, Size(144, 144), null).asImageBitmap() }.getOrNull()
    } else {
        null
    }
    return AttachmentPreview(kindLabel, name, isImage, thumbnail)
}

/**
 * Attachment tray above the composer: a thumbnail (or file glyph) tile, the file name, and a REMOVE key, so it
 * is obvious something is attached before sending.
 */
@Composable
private fun AttachmentTray(uri: Uri, onRemove: () -> Unit) {
    val colors = LocalKistColors.current
    val context = LocalContext.current
    val preview by produceState<AttachmentPreview?>(initialValue = null, uri) {
        value = withContext(Dispatchers.IO) { describeAttachment(context, uri) }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.card)
            .border(1.dp, colors.signal, RoundedCornerShape(10.dp))
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(colors.recessed)
                .border(1.dp, colors.border, RoundedCornerShape(7.dp)),
            contentAlignment = Alignment.Center
        ) {
            val thumb = preview?.thumbnail
            when {
                thumb != null -> Image(
                    bitmap = thumb,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                preview?.isImage == true -> GalleryGlyph(color = colors.signal, size = 22.dp)
                else -> FileGlyph(color = colors.signal, size = 22.dp)
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = "● ${preview?.kindLabel ?: "FILE"} ATTACHED",
                style = MaterialTheme.typography.labelSmall,
                color = colors.signal,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = preview?.name.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "TYPE DETECTED ON SAVE",
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted
            )
        }
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(7.dp))
                .border(1.dp, colors.border, RoundedCornerShape(7.dp))
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center
        ) {
            CloseGlyph(color = colors.ink, size = 12.dp)
        }
    }
}

private fun createTempCameraUri(context: Context): Uri {
    val dir = File(context.cacheDir, "camera").apply { mkdirs() }
    val photoFile = File(dir, "$CAMERA_FILE_PREFIX${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        photoFile
    )
}

/** `true` for the temp file [createTempCameraUri] hands the camera app, i.e. a photo taken just now. */
fun isInAppCameraUri(uri: Uri): Boolean = uri.lastPathSegment?.startsWith(CAMERA_FILE_PREFIX) == true

private const val CAMERA_FILE_PREFIX = "capture_"
