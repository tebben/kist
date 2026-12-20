package io.github.tebben.kist.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaddleOcrBatchingTest {

    private fun box(w: Float, h: Float) = OcrQuad(
        tl = Point2D(0f, 0f),
        tr = Point2D(w, 0f),
        br = Point2D(w, h),
        bl = Point2D(0f, h),
        score = 0.9f
    )

    @Test
    fun `aspect ratio reads tall boxes rotated`() {
        assertEquals(4f, RecognitionBatcher.aspectRatio(box(200f, 50f)), 0.001f)
        assertEquals(4f, RecognitionBatcher.aspectRatio(box(50f, 200f)), 0.001f)
        assertEquals(1.2f, RecognitionBatcher.aspectRatio(box(60f, 50f)), 0.001f)
    }

    @Test
    fun `every box lands in exactly one batch of at most the limit`() {
        val aspects = List(60) { 1f + (it % 7) }
        val batches = RecognitionBatcher.plan(aspects, recH = 48, minRecW = 320, maxRecW = 2048, maxBatch = 8)

        val all = batches.flatMap { it.boxIndices }
        assertEquals((0 until 60).toList(), all.sorted())
        assertTrue(batches.all { it.boxIndices.size <= 8 })
        // Short receipt lines all fit under the 320 px minimum, so they pack into full batches.
        assertEquals(8, batches.size)
    }

    @Test
    fun `batch width covers its widest crop and never goes below the minimum`() {
        val aspects = listOf(2f, 30f, 3f, 25f)
        val batches = RecognitionBatcher.plan(aspects, recH = 48, minRecW = 320, maxRecW = 2048)

        for (batch in batches) {
            val widest = batch.boxIndices.maxOf { RecognitionBatcher.resizedWidth(aspects[it], 48, 2048) }
            assertEquals(maxOf(320, widest), batch.tensorWidth)
        }
    }

    @Test
    fun `a long line does not share a batch with short ones`() {
        val aspects = listOf(2f, 3f, 40f, 2.5f)
        val batches = RecognitionBatcher.plan(aspects, recH = 48, minRecW = 320, maxRecW = 2048)

        assertEquals(listOf(listOf(0, 3, 1), listOf(2)), batches.map { it.boxIndices })
        assertEquals(320, batches[0].tensorWidth)
        assertEquals(1920, batches[1].tensorWidth)
    }

    @Test
    fun `batch of one keeps the old one box per run behaviour`() {
        val batches = RecognitionBatcher.plan(listOf(2f, 3f, 4f), recH = 48, minRecW = 320, maxRecW = 2048, maxBatch = 1)
        assertEquals(3, batches.size)
        assertTrue(batches.all { it.boxIndices.size == 1 })
    }

    @Test
    fun `no boxes means no runs`() {
        assertTrue(RecognitionBatcher.plan(emptyList(), recH = 48, minRecW = 320, maxRecW = 2048).isEmpty())
    }

    private fun line(text: String, confidence: Float) = CtcDecodedLine(text, confidence)

    @Test
    fun `a confident read is not retried upside down`() {
        val read = OcrOrientationPolicy.quality(
            listOf(line("ALBERT HEIJN", 0.97f), line("MELK 1,19", 0.95f), line("TOTAAL 11,67", 0.96f)),
            minConfidence = 0.5f
        )
        assertFalse(OcrOrientationPolicy.shouldTryFlipped(read))
    }

    @Test
    fun `a garbled read is retried and the clearer flipped read wins`() {
        val garbled = OcrOrientationPolicy.quality(
            listOf(line("ʇɐɐʇo⊥", 0.41f), line("6l'l", 0.55f), line("ɥlǝɯ", 0.38f), line("", 0f)),
            minConfidence = 0.5f
        )
        assertTrue(OcrOrientationPolicy.shouldTryFlipped(garbled))

        val upright = OcrOrientationPolicy.quality(
            listOf(line("TOTAAL", 0.95f), line("1,19", 0.93f), line("MELK", 0.96f), line("11,67", 0.94f)),
            minConfidence = 0.5f
        )
        assertTrue(OcrOrientationPolicy.preferFlipped(garbled, upright))
        assertFalse(OcrOrientationPolicy.preferFlipped(upright, garbled))
    }

    @Test
    fun `too few boxes are never retried`() {
        val tiny = OcrOrientationPolicy.quality(listOf(line("x", 0.2f), line("y", 0.3f)), minConfidence = 0.5f)
        assertFalse(OcrOrientationPolicy.shouldTryFlipped(tiny))
    }

    @Test
    fun `a flipped read that is only a little better keeps the original`() {
        val a = OcrOrientationPolicy.ReadQuality(detectedBoxes = 10, keptBoxes = 6, weightedConfidence = 0.70f)
        val b = OcrOrientationPolicy.ReadQuality(detectedBoxes = 10, keptBoxes = 6, weightedConfidence = 0.73f)
        assertFalse(OcrOrientationPolicy.preferFlipped(a, b))
    }
}
