package io.github.tebben.kist.core.model

import kotlin.math.max
import kotlin.math.min

/**
 * Pan/zoom state of the full-screen media viewer. [offsetX]/[offsetY] translate the image (in pixels)
 * from the container centre after it is fitted ("contain") and scaled by [scale] around its centre.
 */
data class ImageViewport(
    val scale: Float = MIN_SCALE,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f
) {
    val isZoomed: Boolean get() = scale > MIN_SCALE + 0.01f

    companion object {
        const val MIN_SCALE = 1f
        const val MAX_SCALE = 6f
        const val DOUBLE_TAP_SCALE = 2.5f

        /**
         * Share of the image's on-screen extent (or of the container, when the image is larger) that
         * must stay inside the container while panning. Everything else may be dragged off-screen.
         */
        const val MIN_VISIBLE_FRACTION = 0.25f
    }
}

/** Pure pinch-to-zoom math (no Compose types) so it stays JVM-testable. */
object ImageViewportMath {

    /**
     * Applies one gesture step: zooms by [zoom] about the focus point ([focusX], [focusY], relative to
     * the container centre), then pans by ([panX], [panY]). Panning is free: the image may be dragged past
     * its edges, and is only stopped once less than [ImageViewport.MIN_VISIBLE_FRACTION] of it would
     * still be on screen.
     */
    fun transform(
        current: ImageViewport,
        zoom: Float,
        focusX: Float,
        focusY: Float,
        panX: Float,
        panY: Float,
        bounds: ViewportBounds
    ): ImageViewport {
        val newScale = (current.scale * zoom).coerceIn(ImageViewport.MIN_SCALE, ImageViewport.MAX_SCALE)
        val factor = newScale / current.scale
        // Keep the image point under the focus fixed: p = c * scale + offset.
        val rawX = focusX * (1 - factor) + current.offsetX * factor + panX
        val rawY = focusY * (1 - factor) + current.offsetY * factor + panY
        return clamp(ImageViewport(newScale, rawX, rawY), bounds)
    }

    /** Double-tap: zoom into [focusX]/[focusY] when at rest, otherwise reset to fit. */
    fun toggleZoom(current: ImageViewport, focusX: Float, focusY: Float, bounds: ViewportBounds): ImageViewport {
        if (current.isZoomed) return ImageViewport()
        val zoom = ImageViewport.DOUBLE_TAP_SCALE / current.scale
        return transform(current, zoom, focusX, focusY, 0f, 0f, bounds)
    }

    /**
     * Where the viewport comes to rest when the fingers lift: back to centred fit when not zoomed in,
     * otherwise exactly where the user left it.
     */
    fun settle(viewport: ImageViewport): ImageViewport =
        if (viewport.isZoomed) viewport else ImageViewport()

    fun clamp(viewport: ImageViewport, bounds: ViewportBounds): ImageViewport {
        val maxX = maxOffset(bounds.fittedWidth * viewport.scale, bounds.containerWidth)
        val maxY = maxOffset(bounds.fittedHeight * viewport.scale, bounds.containerHeight)
        return viewport.copy(
            offsetX = viewport.offsetX.coerceIn(-maxX, maxX),
            offsetY = viewport.offsetY.coerceIn(-maxY, maxY)
        )
    }

    /** Largest centre offset that still keeps [ImageViewport.MIN_VISIBLE_FRACTION] of the image visible. */
    private fun maxOffset(scaledSize: Float, containerSize: Float): Float {
        val minVisible = min(scaledSize, containerSize) * ImageViewport.MIN_VISIBLE_FRACTION
        return max(0f, (scaledSize + containerSize) / 2f - minVisible)
    }

    /**
     * Smallest power-of-two `BitmapFactory.inSampleSize` whose decoded longest side fits [maxSidePx] —
     * i.e. full resolution (1) unless the source would exceed the GPU texture budget.
     */
    fun sampleSizeFor(width: Int, height: Int, maxSidePx: Int): Int {
        if (width <= 0 || height <= 0 || maxSidePx <= 0) return 1
        val longest = max(width, height)
        var sample = 1
        while (longest / sample > maxSidePx) sample *= 2
        return sample
    }
}

/** Container size and the image's "contain"-fitted size at scale 1, in pixels. */
data class ViewportBounds(
    val containerWidth: Float,
    val containerHeight: Float,
    val fittedWidth: Float,
    val fittedHeight: Float
) {
    companion object {
        fun fit(containerWidth: Float, containerHeight: Float, imageWidth: Int, imageHeight: Int): ViewportBounds {
            if (imageWidth <= 0 || imageHeight <= 0 || containerWidth <= 0f || containerHeight <= 0f) {
                return ViewportBounds(containerWidth, containerHeight, containerWidth, containerHeight)
            }
            val fit = min(containerWidth / imageWidth, containerHeight / imageHeight)
            return ViewportBounds(containerWidth, containerHeight, imageWidth * fit, imageHeight * fit)
        }
    }
}
