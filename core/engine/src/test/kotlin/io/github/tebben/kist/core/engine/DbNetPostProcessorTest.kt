package io.github.tebben.kist.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DbNetPostProcessorTest {

    @Test
    fun `computeResizeDimensions outputs multiples of 32 scaling longest side to 960`() {
        val (w1, h1) = DbNetPostProcessor.computeResizeDimensions(1080, 1920)
        assertEquals(544, w1)
        assertEquals(960, h1)
        assertEquals(0, w1 % 32)
        assertEquals(0, h1 % 32)

        val (w2, h2) = DbNetPostProcessor.computeResizeDimensions(4000, 3000)
        assertEquals(960, w2)
        assertEquals(736, h2)
        assertEquals(0, w2 % 32)
        assertEquals(0, h2 % 32)

        val (w3, h3) = DbNetPostProcessor.computeResizeDimensions(100, 10)
        assertEquals(960, w3)
        assertEquals(96, h3)
    }

    @Test
    fun `detectBoxes filters low confidence and tiny specks and unclips valid rotated boxes`() {
        val w = 100
        val h = 100
        val map = FloatArray(w * h)

        // Box 1: horizontal top text block (20..60, 10..15) prob=0.90
        for (y in 10..15) for (x in 20..60) map[y * w + x] = 0.90f

        // Box 2: tilted diagonal text block around (20..50, 40..60) prob=0.85
        for (t in 0..30) {
            val cx = 20 + t
            val cy = 40 + (t / 3)
            for (dy in -2..2) {
                for (dx in -1..1) {
                    map[(cy + dy) * w + (cx + dx)] = 0.85f
                }
            }
        }

        // Box 3: low-score noise (20..50, 75..80) prob=0.45 (< boxThresh=0.6) -> rejected
        for (y in 75..80) for (x in 20..50) map[y * w + x] = 0.45f

        // Box 4: tiny 2x2 speck (5..6, 5..6) prob=0.95 (< minSize=3) -> rejected
        for (y in 5..6) for (x in 5..6) map[y * w + x] = 0.95f

        val quads = DbNetPostProcessor.detectBoxes(
            probMap = map,
            mapWidth = w,
            mapHeight = h,
            origWidth = 1000,
            origHeight = 2000
        )

        assertEquals(2, quads.size)
        val topBox = quads.minBy { it.centerY }
        // Scaled to orig (10x horizontally, 20x vertically) and unclipped beyond raw 200..610 x 200..320
        assertTrue(topBox.minX < 200f)
        assertTrue(topBox.maxX > 610f)
        assertTrue(topBox.minY < 200f)
        assertTrue(topBox.maxY > 320f)
        assertTrue(topBox.score >= 0.85f)
        assertTrue(quads.all { it.maxX <= 1000f && it.maxY <= 2000f && it.minX >= 0f && it.minY >= 0f })
    }

    @Test
    fun `assembleLines groups same-row receipt columns and sorts top to bottom`() {
        val header = RecognizedTextBox(
            quad = OcrQuad(Point2D(20f, 10f), Point2D(200f, 10f), Point2D(200f, 34f), Point2D(20f, 34f), 0.9f),
            text = "COOLBLUE B.V.",
            confidence = 0.95f
        )
        val itemRight = RecognizedTextBox(
            quad = OcrQuad(Point2D(320f, 52f), Point2D(460f, 52f), Point2D(460f, 76f), Point2D(320f, 76f), 0.9f),
            text = "EUR 649,00",
            confidence = 0.94f
        )
        val itemLeft = RecognizedTextBox(
            quad = OcrQuad(Point2D(20f, 50f), Point2D(240f, 50f), Point2D(240f, 74f), Point2D(20f, 74f), 0.9f),
            text = "SIEMENS SN65ZX49CE",
            confidence = 0.96f
        )

        val assembled = DbNetPostProcessor.assembleLines(listOf(itemRight, header, itemLeft))
        assertEquals("COOLBLUE B.V.\nSIEMENS SN65ZX49CE EUR 649,00", assembled)
    }
}
