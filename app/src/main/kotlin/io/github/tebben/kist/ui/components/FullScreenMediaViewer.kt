package io.github.tebben.kist.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.tebben.kist.core.data.MediaBitmapDecoder
import io.github.tebben.kist.core.model.ImageViewport
import io.github.tebben.kist.core.model.ImageViewportMath
import io.github.tebben.kist.core.model.ViewportBounds
import io.github.tebben.kist.ui.index.Ix
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val ViewerBackdrop = Color(0xFF0A0B0C)
private val ViewerInk = Color(0xFFF2F0EB)
private val ViewerMuted = Color(0xFF9699A0)

/** A photo to look at, with what the local AI said it shows. */
class ViewerPhoto(val file: File, val description: String? = null)

/**
 * Full-screen, full-resolution media viewer with pinch-to-zoom, pan, and double-tap zoom. Several [photos] are swiped
 * through, from [start] on, as long as the one in view is not zoomed in; [onDismiss] gets the last one looked at.
 * [stamp] describes the image to screen readers; [caption] is the block printed in the lower left corner, with a
 * square close key top right and, for several photos, which one this is top left.
 */
@Composable
fun FullScreenMediaViewer(
    photos: List<ViewerPhoto>,
    start: Int,
    stamp: String,
    caption: ViewerCaption,
    onDismiss: (Int) -> Unit
) {
    val pager = rememberPagerState(initialPage = start.coerceIn(photos.indices)) { photos.size }
    var zoomed by remember { mutableStateOf(false) }
    val several = photos.size > 1
    Dialog(
        onDismissRequest = { onDismiss(pager.currentPage) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(Modifier.fillMaxSize().background(ViewerBackdrop)) {
            HorizontalPager(pager, Modifier.fillMaxSize(), pageSpacing = 16.dp, userScrollEnabled = several && !zoomed) { at ->
                ZoomablePhoto(
                    photos[at].file,
                    if (several) "$stamp · ${at + 1} of ${photos.size}" else stamp,
                    swipes = several,
                    onZoomed = { if (at == pager.currentPage) zoomed = it }
                )
            }
            ViewerCaptionChrome(caption, photos[pager.currentPage].description) { onDismiss(pager.currentPage) }
            if (several) {
                Text(
                    "${pager.currentPage + 1}/${photos.size}",
                    style = Ix.heavy(20f, 0f),
                    color = ViewerBackdrop,
                    modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(12.dp).background(ViewerInk).padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
    }
}

/** One photo with its own zoom. With [swipes] a single finger moves it only while it is zoomed in. */
@Composable
private fun ZoomablePhoto(file: File, stamp: String, swipes: Boolean, onZoomed: (Boolean) -> Unit) {
    val decoded by produceState<DecodeResult>(initialValue = DecodeResult.Loading, key1 = file.absolutePath) {
        value = withContext(Dispatchers.IO) {
            MediaBitmapDecoder.decodeUpright(file)?.let { DecodeResult.Ready(it.asImageBitmap()) }
                ?: DecodeResult.Failed
        }
    }

    var viewport by remember(file.absolutePath) { mutableStateOf(ImageViewport()) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val scope = rememberCoroutineScope()
    var settleJob by remember { mutableStateOf<Job?>(null) }
    val reportZoom by rememberUpdatedState(onZoomed)
    LaunchedEffect(viewport.isZoomed) { reportZoom(viewport.isZoomed) }

    // When all fingers lift, glide back to centred fit if the image is not zoomed in. A zoomed image
    // stays wherever it was dragged.
    fun settle() {
        val from = viewport
        val to = ImageViewportMath.settle(from)
        if (to == from) return
        settleJob?.cancel()
        settleJob = scope.launch {
            animate(0f, 1f, animationSpec = tween(durationMillis = 220)) { t, _ ->
                viewport = ImageViewport(
                    scale = lerp(from.scale, to.scale, t),
                    offsetX = lerp(from.offsetX, to.offsetX, t),
                    offsetY = lerp(from.offsetY, to.offsetY, t)
                )
            }
        }
    }

    Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { containerSize = it }) {
        val image = (decoded as? DecodeResult.Ready)?.bitmap
        if (image != null) {
            val bounds = ViewportBounds.fit(
                containerWidth = containerSize.width.toFloat(),
                containerHeight = containerSize.height.toFloat(),
                imageWidth = image.width,
                imageHeight = image.height
            )
            Image(
                bitmap = image,
                contentDescription = stamp,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        // Watches every gesture without consuming it: a new touch stops the glide
                        // back, and lifting the last finger starts it.
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            settleJob?.cancel()
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Final)
                            } while (event.changes.any { it.pressed })
                            settle()
                        }
                    }
                    .pointerInput(bounds) {
                        detectTapGestures(
                            onDoubleTap = { tap ->
                                val focus = tap.relativeToCenter(containerSize)
                                viewport = ImageViewportMath.toggleZoom(viewport, focus.x, focus.y, bounds)
                            }
                        )
                    }
                    .pointerInput(bounds, swipes) {
                        detectZoomAndPan(panWithOneFinger = { !swipes || viewport.isZoomed }) { centroid, pan, zoom ->
                            val focus = centroid.relativeToCenter(containerSize)
                            viewport = ImageViewportMath.transform(
                                current = viewport,
                                zoom = zoom,
                                focusX = focus.x,
                                focusY = focus.y,
                                panX = pan.x,
                                panY = pan.y,
                                bounds = bounds
                            )
                        }
                    }
                    .graphicsLayer {
                        scaleX = viewport.scale
                        scaleY = viewport.scale
                        translationX = viewport.offsetX
                        translationY = viewport.offsetY
                    }
            )
        } else {
            Text(
                text = if (decoded == DecodeResult.Loading) "OPENING…" else "IMAGE UNAVAILABLE",
                style = Ix.label,
                color = ViewerMuted,
                modifier = Modifier.align(Alignment.Center)
            )
        }
    }
}

/**
 * Pinch and pan like `detectTransformGestures`, except that a single finger is left alone, for the pager around it,
 * while [panWithOneFinger] says no. A second finger always takes the gesture.
 */
private suspend fun PointerInputScope.detectZoomAndPan(
    panWithOneFinger: () -> Boolean,
    onGesture: (centroid: Offset, pan: Offset, zoom: Float) -> Unit
) = awaitEachGesture {
    var moved = Offset.Zero
    var scaled = 1f
    var started = false
    awaitFirstDown(requireUnconsumed = false)
    do {
        val event = awaitPointerEvent()
        // Someone else, the pager, already took this one.
        val taken = event.changes.any { it.isConsumed }
        if (!taken && (event.changes.count { it.pressed } > 1 || started || panWithOneFinger())) {
            val zoom = event.calculateZoom()
            val pan = event.calculatePan()
            if (!started) {
                scaled *= zoom
                moved += pan
                val spread = abs(1 - scaled) * event.calculateCentroidSize(useCurrent = false)
                started = spread > viewConfiguration.touchSlop || moved.getDistance() > viewConfiguration.touchSlop
            }
            if (started) {
                if (zoom != 1f || pan != Offset.Zero) onGesture(event.calculateCentroid(useCurrent = false), pan, zoom)
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
        }
    } while (!taken && event.changes.any { it.pressed })
}

private sealed interface DecodeResult {
    data object Loading : DecodeResult
    data object Failed : DecodeResult
    class Ready(val bitmap: ImageBitmap) : DecodeResult
}

private fun Offset.relativeToCenter(container: IntSize): Offset =
    Offset(x - container.width / 2f, y - container.height / 2f)

private fun lerp(start: Float, stop: Float, fraction: Float): Float = start + (stop - start) * fraction

/** What is printed over a photo: when it was taken, set heavy, and one mono line of the rest. */
data class ViewerCaption(val headline: String, val line: String)

@Composable
private fun BoxScope.ViewerCaptionChrome(caption: ViewerCaption, description: String?, onDismiss: () -> Unit) {
    Box(
        Modifier
            .align(Alignment.TopEnd)
            .statusBarsPadding()
            .padding(12.dp)
            .size(46.dp)
            .background(ViewerBackdrop.copy(alpha = 0.72f))
            .border(1.dp, ViewerInk)
            .clickable(onClickLabel = "Close", onClick = onDismiss),
        contentAlignment = Alignment.Center
    ) {
        CloseGlyph(color = ViewerInk, size = 15.dp)
    }
    Column(
        Modifier
            .align(Alignment.BottomStart)
            .navigationBarsPadding()
            .padding(start = 12.dp, bottom = 14.dp, end = 72.dp)
            .background(ViewerBackdrop.copy(alpha = 0.72f))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        if (description != null) {
            Text(description, style = Ix.body, color = ViewerInk, maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 8.dp))
        }
        Text(caption.headline, style = Ix.heavy(22f, -0.03f), color = ViewerInk, maxLines = 1)
        Text(
            caption.line.uppercase(),
            style = Ix.label,
            color = ViewerMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
