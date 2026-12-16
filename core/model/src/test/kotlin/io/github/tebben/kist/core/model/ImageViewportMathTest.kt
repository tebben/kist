package io.github.tebben.kist.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageViewportMathTest {

    // 1000 x 2000 container showing a 4000 x 3000 landscape photo: fitted to 1000 x 750.
    private val bounds = ViewportBounds.fit(1000f, 2000f, 4000, 3000)

    @Test
    fun `fit keeps aspect ratio inside container`() {
        assertEquals(1000f, bounds.fittedWidth, 0.001f)
        assertEquals(750f, bounds.fittedHeight, 0.001f)
    }

    @Test
    fun `zoom is clamped between min and max scale`() {
        val zoomedOut = ImageViewportMath.transform(ImageViewport(), 0.2f, 0f, 0f, 0f, 0f, bounds)
        assertEquals(ImageViewport.MIN_SCALE, zoomedOut.scale, 0.001f)

        val zoomedIn = ImageViewportMath.transform(ImageViewport(), 50f, 0f, 0f, 0f, 0f, bounds)
        assertEquals(ImageViewport.MAX_SCALE, zoomedIn.scale, 0.001f)
    }

    @Test
    fun `pan at fit scale moves freely and settles back to centre`() {
        val panned = ImageViewportMath.transform(ImageViewport(), 1f, 0f, 0f, 300f, -400f, bounds)
        assertEquals(300f, panned.offsetX, 0.001f)
        assertEquals(-400f, panned.offsetY, 0.001f)

        assertEquals(ImageViewport(), ImageViewportMath.settle(panned))
    }

    @Test
    fun `zoomed viewport stays where the user left it`() {
        val zoomed = ImageViewport(scale = 2f, offsetX = 900f, offsetY = -300f)
        assertEquals(zoomed, ImageViewportMath.settle(zoomed))
    }

    @Test
    fun `zooming about a focus point keeps that point fixed`() {
        val result = ImageViewportMath.transform(ImageViewport(), 2f, 200f, 100f, 0f, 0f, bounds)
        assertEquals(2f, result.scale, 0.001f)
        // Point 200 px right of centre maps to content x = 200; after 2x it must still sit at 200 px.
        assertEquals(-200f, result.offsetX, 0.001f)
        // Point 100 px below centre stays put too: no edge clamping pulls the image back.
        assertEquals(-100f, result.offsetY, 0.001f)
    }

    @Test
    fun `pan goes past the image edges but keeps a quarter on screen`() {
        val zoomed = ImageViewport(scale = 2f)
        val past = ImageViewportMath.transform(zoomed, 1f, 0f, 0f, 800f, 0f, bounds)
        // The old edge lock stopped at (2000 - 1000) / 2 = 500 px; free panning keeps going.
        assertEquals(800f, past.offsetX, 0.001f)

        val far = ImageViewportMath.transform(zoomed, 1f, 0f, 0f, 5000f, -5000f, bounds)
        // Horizontal: (2000 + 1000) / 2 - 1000 * 0.25 = 1250 px, so 250 px of image stays visible.
        assertEquals(1250f, far.offsetX, 0.001f)
        // Vertical: image is 1500 tall in a 2000 container: (1500 + 2000) / 2 - 1500 * 0.25 = 1375 px.
        assertEquals(-1375f, far.offsetY, 0.001f)
    }

    @Test
    fun `double tap toggles between fit and zoomed`() {
        val zoomed = ImageViewportMath.toggleZoom(ImageViewport(), 0f, 0f, bounds)
        assertTrue(zoomed.isZoomed)
        assertEquals(ImageViewport.DOUBLE_TAP_SCALE, zoomed.scale, 0.001f)

        val reset = ImageViewportMath.toggleZoom(zoomed, 0f, 0f, bounds)
        assertFalse(reset.isZoomed)
        assertEquals(ImageViewport(), reset)
    }

    @Test
    fun `sample size keeps full resolution below texture budget`() {
        assertEquals(1, ImageViewportMath.sampleSizeFor(4000, 3000, 4096))
        assertEquals(2, ImageViewportMath.sampleSizeFor(8160, 6120, 4096))
        assertEquals(4, ImageViewportMath.sampleSizeFor(12000, 9000, 4096))
        assertEquals(1, ImageViewportMath.sampleSizeFor(0, 0, 4096))
    }
}
