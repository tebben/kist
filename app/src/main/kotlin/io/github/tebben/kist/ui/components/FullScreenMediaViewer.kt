package io.github.tebben.kist.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val ViewerBackdrop = Color(0xFF0A0B0C)
private val ViewerInk = Color(0xFFF2F0EB)
private val ViewerMuted = Color(0xFF9699A0)

/**
 * Full-screen, full-resolution media viewer with pinch-to-zoom, pan, and double-tap zoom.
 * [stamp] describes the image to screen readers; [caption] is the block printed in the lower left corner, with a
 * square close key top right.
 */
@Composable
fun FullScreenMediaViewer(
    file: File,
    stamp: String,
    caption: ViewerCaption,
    onDismiss: () -> Unit
) {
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

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ViewerBackdrop)
                .onSizeChanged { containerSize = it }
        ) {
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
                        .pointerInput(bounds) {
                            detectTransformGestures { centroid, pan, zoom, _ ->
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
                    style = io.github.tebben.kist.ui.index.Ix.label,
                    color = ViewerMuted,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            ViewerCaptionChrome(caption, onDismiss)
        }
    }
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
private fun BoxScope.ViewerCaptionChrome(caption: ViewerCaption, onDismiss: () -> Unit) {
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
        Text(caption.headline, style = io.github.tebben.kist.ui.index.Ix.heavy(22f, -0.03f), color = ViewerInk, maxLines = 1)
        Text(
            caption.line.uppercase(),
            style = io.github.tebben.kist.ui.index.Ix.label,
            color = ViewerMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
