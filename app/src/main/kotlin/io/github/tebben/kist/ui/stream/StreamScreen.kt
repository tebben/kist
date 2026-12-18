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
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.StreamPaging
import io.github.tebben.kist.ui.components.CameraGlyph
import io.github.tebben.kist.ui.components.CloseGlyph
import io.github.tebben.kist.ui.components.FileGlyph
import io.github.tebben.kist.ui.components.GalleryGlyph
import io.github.tebben.kist.ui.components.MemoryCardView
import io.github.tebben.kist.ui.components.Op1CircleKey
import io.github.tebben.kist.ui.components.Op1DayTrackBar
import io.github.tebben.kist.ui.components.Op1OledTextField
import io.github.tebben.kist.ui.components.Op1OledTile
import io.github.tebben.kist.ui.components.Op1RecordDot
import io.github.tebben.kist.ui.components.Op1SeamWidth
import io.github.tebben.kist.ui.components.Op1Tile
import io.github.tebben.kist.ui.components.PlusGlyph
import io.github.tebben.kist.ui.components.ScrollDetentEffect
import io.github.tebben.kist.ui.components.op1Palette
import io.github.tebben.kist.ui.components.op1ReelBackground
import io.github.tebben.kist.ui.components.registerComposerTouchZone
import io.github.tebben.kist.ui.components.rememberKeyboardDismiss
import io.github.tebben.kist.ui.components.rememberKistHaptics
import io.github.tebben.kist.ui.components.rememberScrollToDismissConnection
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import io.github.tebben.kist.ui.theme.KistSpacing
import io.github.tebben.kist.ui.theme.LocalKistColors
import kotlinx.coroutines.flow.distinctUntilChanged
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.delay
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.sp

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

@OptIn(ExperimentalFoundationApi::class)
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
    onJumpHandled: () -> Unit = {},
    /** Total saved memories so the OLED composer can display the upcoming slot number (e.g. MEM·1025). */
    memoryCount: Int = memories.size,
    /** Reports 0..1 scroll progress so the right aluminum tape rail playhead tracks scrolling live. */
    onScrollProgressChange: (Float) -> Unit = {},
    /** Incremented when the user taps the already-active Stream tab to smoothly glide back to top. */
    scrollToTopSignal: Int = 0
) {
    val colors = LocalKistColors.current
    val context = LocalContext.current
    val haptics = rememberKistHaptics()
    // Saveable: the camera app may outlive our process while the user frames the shot.
    var pendingCameraUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    val composerFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val dismissKeyboard = rememberKeyboardDismiss()
    var isComposerFocused by remember { mutableStateOf(false) }
    // Option 1: tapping the composer folds CAM/IMG/DOC into [+], expanding the OLED to full multi-line width.
    // Tapping [+] while typing reveals CAM/IMG/DOC inline without leaving the note.
    var mediaExpandedWhileTyping by remember { mutableStateOf(false) }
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

    val palette = op1Palette()
    Column(
        modifier = modifier.fillMaxSize().background(palette.seam),
        verticalArrangement = Arrangement.spacedBy(Op1SeamWidth)
    ) {

        val listState = rememberLazyListState()
        ScrollDetentEffect(listState, haptics)
        val showsBanner = reindexCount > 0 || isReindexing
        val today = KistClock.today()
        val reelSections = remember(memories, today) { buildStreamReelSections(memories, today) }
        val totalReelItems = remember(reelSections) { reelSections.sumOf { 1 + it.records.size } }
        val currentReelCount by rememberUpdatedState(totalReelItems)
        val currentMemoryCount by rememberUpdatedState(memories.size)
        val currentLimit by rememberUpdatedState(loadedLimit)
        val currentOnLoadMore by rememberUpdatedState(onLoadMore)
        LaunchedEffect(listState, showsBanner) {
            snapshotFlow {
                val info = listState.layoutInfo
                val lastItem = info.visibleItemsInfo.lastOrNull()?.index ?: -1
                val total = info.totalItemsCount
                val visibleCount = info.visibleItemsInfo.size
                val maxFirst = (total - visibleCount).coerceAtLeast(1)
                val firstSize = info.visibleItemsInfo.firstOrNull()?.size?.coerceAtLeast(1) ?: 1
                val exactFirst = listState.firstVisibleItemIndex +
                    (listState.firstVisibleItemScrollOffset.toFloat() / firstSize).coerceIn(0f, 1f)
                val progress = if (total <= visibleCount) 0f else (exactFirst / maxFirst).coerceIn(0f, 1f)
                (lastItem - if (showsBanner) 1 else 0) to progress
            }
                .distinctUntilChanged()
                .collect { (lastIndex, progress) ->
                    onScrollProgressChange(progress)
                    if (currentMemoryCount >= currentLimit && lastIndex >= currentReelCount - 6) {
                        currentOnLoadMore()
                    }
                }
        }

        val stickyHeaderClearancePx = with(LocalDensity.current) { 30.dp.roundToPx() }
        LaunchedEffect(scrollToTopSignal) {
            if (scrollToTopSignal > 0 && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
                listState.animateScrollToItem(0)
            }
        }
        // Bring the user's own new capture into view: the top when it is the newest, otherwise its slot
        // (an old photo sorts by its EXIF date), clearing the pinned sticky header.
        var highlightedId by remember { mutableStateOf<Long?>(null) }
        val currentReelSections by rememberUpdatedState(reelSections)
        val currentOnJumpHandled by rememberUpdatedState(onJumpHandled)
        LaunchedEffect(jumpToMemoryId) {
            val id = jumpToMemoryId ?: return@LaunchedEffect
            val itemIndex = flatIndexOfMemory(currentReelSections, id)
            val layout = listState.layoutInfo
            val alreadyVisible = layout.visibleItemsInfo.any {
                it.key == id && it.offset >= layout.viewportStartOffset + stickyHeaderClearancePx &&
                    it.offset + it.size <= layout.viewportEndOffset
            }
            val target = StreamPaging.scrollTargetForSaved(itemIndex, if (showsBanner) 1 else 0, alreadyVisible)
            if (itemIndex >= 0) highlightedId = id
            if (target != null) {
                val dest = if (itemIndex == 1 && !showsBanner) 0 else target
                val scrollOffset = if (dest == 0) 0 else -stickyHeaderClearancePx
                if (abs(dest - listState.firstVisibleItemIndex) <= SAVED_GLIDE_MAX_ITEMS) {
                    listState.animateScrollToItem(dest, scrollOffset)
                } else {
                    listState.scrollToItem(dest, scrollOffset)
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
                .clip(RoundedCornerShape(2.dp))
                .op1ReelBackground(palette)
                .nestedScroll(scrollDismissConnection),
            contentPadding = PaddingValues(0.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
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
                            .background(palette.tileAlt)
                            .padding(horizontal = KistSpacing.cardPadH, vertical = 14.dp),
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
                            color = palette.inkMuted
                        )
                    }
                }
            } else {
                reelSections.forEach { section ->
                    stickyHeader(key = "hdr-${section.key}", contentType = "header") {
                        Op1DayTrackBar(
                            title = section.title,
                            trailing = section.trailing,
                            accentTrailing = section.live
                        )
                    }
                    items(
                        items = section.records,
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
                            onClick = {
                                haptics.tick()
                                onSelectMemory(record)
                            },
                            onOpenMedia = {
                                haptics.tick()
                                onOpenMedia(record)
                            }
                        )
                    }
                }
            }
        }

        // OP-1 Field Option 1 Neumorphic Capture Row locked flush inside the continuous unibody seam grid.
        val canSend = draftText.isNotBlank() || draftMediaUri != null
        val wideComposer = (isComposerFocused || draftText.isNotEmpty()) && !mediaExpandedWhileTyping
        val highestId = maxOf(memoryCount.toLong(), memories.maxOfOrNull { it.raw.id } ?: 0L)
        val nextSlotCode = "MEM·%03d".format((highestId + 1L).coerceAtLeast(1L))
        fun submitCapture() {
            if (!canSend) return
            haptics.confirm()
            mediaExpandedWhileTyping = false
            dismissKeyboard()
            onSubmitCapture()
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
            verticalArrangement = Arrangement.spacedBy(Op1SeamWidth)
        ) {
            if (draftMediaUri != null) {
                Op1AttachmentBay(
                    uri = draftMediaUri,
                    onRemove = { onDraftMediaChange(null) }
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .registerComposerTouchZone(),
                horizontalArrangement = Arrangement.spacedBy(Op1SeamWidth),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (wideComposer) {
                    Op1CircleKey(
                        onClick = { mediaExpandedWhileTyping = true },
                        description = "Attach media",
                        diameter = 34.dp,
                        modifier = Modifier.width(46.dp).fillMaxHeight().heightIn(min = 54.dp)
                    ) { ink ->
                        PlusGlyph(color = ink, size = 16.dp)
                    }
                } else {
                    Op1CircleKey(
                        onClick = {
                            mediaExpandedWhileTyping = false
                            launchCamera()
                        },
                        description = "Take photo",
                        diameter = 32.dp,
                        modifier = Modifier.width(44.dp).fillMaxHeight().heightIn(min = 52.dp)
                    ) { ink ->
                        CameraGlyph(color = ink, size = 15.dp)
                    }
                    Op1CircleKey(
                        onClick = {
                            mediaExpandedWhileTyping = false
                            launchGallery()
                        },
                        description = "Pick image",
                        diameter = 32.dp,
                        modifier = Modifier.width(44.dp).fillMaxHeight().heightIn(min = 52.dp)
                    ) { ink ->
                        GalleryGlyph(color = if (draftMediaUri != null) colors.signal else ink, size = 15.dp)
                    }
                    Op1CircleKey(
                        onClick = {
                            mediaExpandedWhileTyping = false
                            filePicker.launch(ATTACHABLE_FILE_MIMES)
                        },
                        description = "Attach file",
                        diameter = 32.dp,
                        modifier = Modifier.width(44.dp).fillMaxHeight().heightIn(min = 52.dp)
                    ) { ink ->
                        FileGlyph(color = ink, size = 15.dp)
                    }
                }

                val tapeFraction = when {
                    draftText.isNotEmpty() -> (0.24f + (draftText.length / 120f) * 0.76f).coerceIn(0.24f, 1f)
                    draftMediaUri != null -> 0.55f
                    isComposerFocused -> 0.34f
                    else -> 0.18f
                }
                Op1OledTile(
                    accentColor = colors.signal,
                    tapeFraction = tapeFraction,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = if (wideComposer) 66.dp else 52.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = nextSlotCode,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                            color = colors.displayInk.copy(alpha = 0.85f),
                            maxLines = 1
                        )
                        Text(
                            text = when {
                                canSend -> "● ARMED"
                                isComposerFocused -> "TYPING"
                                else -> "INBOX"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                            color = colors.signal,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = if (wideComposer) 4.dp else 2.dp)
                    ) {
                        if (draftText.isEmpty()) {
                            Text(
                                text = if (wideComposer) "Drop a fact, photo, or file..." else "Drop a fact...",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = if (wideComposer) 14.sp else 12.5.sp
                                ),
                                color = colors.displayMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Op1OledTextField(
                            value = draftText,
                            onValueChange = { next ->
                                if (mediaExpandedWhileTyping && next.length > draftText.length) {
                                    mediaExpandedWhileTyping = false
                                }
                                onDraftTextChange(next)
                            },
                            cursorColor = colors.signal,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = colors.displayInk,
                                fontSize = if (wideComposer) 14.sp else 13.sp,
                                lineHeight = 19.sp
                            ),
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences,
                                imeAction = ImeAction.Send
                            ),
                            keyboardActions = KeyboardActions(
                                onSend = { submitCapture() }
                            ),
                            maxLines = if (wideComposer) 4 else 1,
                            onFocusChanged = { nowFocused ->
                                if (nowFocused && !isComposerFocused) {
                                    haptics.tick()
                                    mediaExpandedWhileTyping = false
                                } else if (!nowFocused) {
                                    mediaExpandedWhileTyping = false
                                }
                                isComposerFocused = nowFocused
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(composerFocus)
                        )
                    }
                }

                Op1CircleKey(
                    onClick = ::submitCapture,
                    description = "Save memory",
                    enabled = canSend,
                    diameter = 34.dp,
                    onHaptic = { /* confirm haptic runs inside submitCapture */ },
                    modifier = Modifier.width(48.dp).fillMaxHeight().heightIn(min = 52.dp)
                ) {
                    Op1RecordDot(armed = canSend)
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
 * Integrated OLED attachment bay locked directly into the OP-1 modular seam grid above the composer:
 * framed thumbnail tile on the left, OLED filename & status in the center, extruded circular × key on the right.
 */
@Composable
private fun Op1AttachmentBay(uri: Uri, onRemove: () -> Unit) {
    val colors = LocalKistColors.current
    val context = LocalContext.current
    val preview by produceState<AttachmentPreview?>(initialValue = null, uri) {
        value = withContext(Dispatchers.IO) { describeAttachment(context, uri) }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
        horizontalArrangement = Arrangement.spacedBy(Op1SeamWidth),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Op1Tile(modifier = Modifier.width(56.dp).fillMaxHeight()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(colors.display),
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
                    preview?.isImage == true -> GalleryGlyph(color = colors.signal, size = 20.dp)
                    else -> FileGlyph(color = colors.signal, size = 20.dp)
                }
            }
        }
        Op1OledTile(
            accentColor = colors.signal,
            modifier = Modifier.weight(1f).fillMaxHeight()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "● ${preview?.kindLabel ?: "FILE"} ATTACHED",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                    color = colors.signal,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Text(
                    text = "AUTO TYPE",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                    color = colors.displayMuted,
                    maxLines = 1
                )
            }
            Text(
                text = preview?.name.orEmpty().ifBlank { "Pending attachment" },
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                color = colors.displayInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Op1CircleKey(
            onClick = onRemove,
            description = "Remove attachment",
            diameter = 32.dp,
            onHaptic = { it.reject() },
            modifier = Modifier.width(46.dp).fillMaxHeight()
        ) { ink ->
            CloseGlyph(color = ink, size = 12.dp)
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

private data class StreamReelSection(
    val key: String,
    val title: String,
    val trailing: String,
    val live: Boolean,
    val records: List<MemoryRecord>
)

private fun flatIndexOfMemory(sections: List<StreamReelSection>, memoryId: Long): Int {
    var index = 0
    sections.forEach { section ->
        index += 1 // sticky header occupies one slot in LazyColumn
        val offset = section.records.indexOfFirst { it.raw.id == memoryId }
        if (offset >= 0) return index + offset
        index += section.records.size
    }
    return -1
}

private fun buildStreamReelSections(memories: List<MemoryRecord>, today: LocalDate): List<StreamReelSection> {
    if (memories.isEmpty()) return emptyList()
    data class Bucket(val key: String, val title: String, val live: Boolean, val records: MutableList<MemoryRecord> = mutableListOf())
    val buckets = linkedMapOf<String, Bucket>()
    memories.forEach { rec ->
        val day = runCatching { LocalDate.parse(rec.raw.capturedDate) }.getOrNull()
        val days = if (day != null) ChronoUnit.DAYS.between(day, today) else 999L
        val (k, title, live) = when {
            days == 0L -> Triple("today", "TODAY · ${rec.raw.capturedDate}", true)
            days == 1L -> Triple("yesterday", "YESTERDAY · ${rec.raw.capturedDate}", false)
            days in 2L..6L -> Triple("week", "THIS WEEK", false)
            day != null -> {
                val ym = rec.raw.capturedDate.take(7)
                Triple("ym-$ym", "ARCHIVE · $ym", false)
            }
            else -> Triple("other", "ARCHIVE", false)
        }
        buckets.getOrPut(k) { Bucket(k, title, live) }.records.add(rec)
    }
    return buckets.values.map { bucket ->
        val trailing = if (bucket.live) "LIVE REEL" else "${bucket.records.size} ${if (bucket.records.size == 1) "SLOT" else "SLOTS"}"
        StreamReelSection(
            key = bucket.key,
            title = bucket.title,
            trailing = trailing,
            live = bucket.live,
            records = bucket.records
        )
    }
}
