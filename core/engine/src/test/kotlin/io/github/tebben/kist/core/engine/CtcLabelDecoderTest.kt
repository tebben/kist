package io.github.tebben.kist.core.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class CtcLabelDecoderTest {

    private val dict = listOf("A", "B", "C")

    @Test
    fun `collapses consecutive duplicates and skips blank index 0`() {
        val decoder = CtcLabelDecoder(dict, useSpaceChar = true, expectedNumClasses = 5)
        // numClasses = 5 -> [0: blank, 1: A, 2: B, 3: C, 4: " "]
        // sequence: A, A, blank, A, space, B, C -> "AA BC"
        val probs = floatArrayOf(
            0.05f, 0.90f, 0.02f, 0.02f, 0.01f, // A (0.90)
            0.05f, 0.80f, 0.05f, 0.05f, 0.05f, // A (collapsed)
            0.95f, 0.02f, 0.01f, 0.01f, 0.01f, // blank
            0.05f, 0.85f, 0.05f, 0.03f, 0.02f, // A (0.85)
            0.05f, 0.02f, 0.02f, 0.01f, 0.90f, // space (0.90)
            0.02f, 0.02f, 0.92f, 0.02f, 0.02f, // B (0.92)
            0.02f, 0.02f, 0.02f, 0.93f, 0.01f  // C (0.93)
        )

        val decoded = decoder.decode(probs, timeSteps = 7, numClasses = 5)
        assertEquals("AA BC", decoded.text)
        assertEquals((0.90f + 0.85f + 0.90f + 0.92f + 0.93f) / 5f, decoded.confidence, 1e-4f)
    }

    @Test
    fun `aligns space token dynamically when model omits trailing space class`() {
        // dict size = 3, numClasses = 4 -> index 3 is "C", no extra space class at 4
        val decoder = CtcLabelDecoder(dict, useSpaceChar = true, expectedNumClasses = 4)
        val probs = floatArrayOf(
            0.05f, 0.85f, 0.05f, 0.05f, // A
            0.05f, 0.05f, 0.05f, 0.85f  // C
        )

        val decoded = decoder.decode(probs, timeSteps = 2, numClasses = 4)
        assertEquals("AC", decoded.text)
    }

    @Test
    fun `applies softmax confidence for unnormalized raw logits`() {
        val decoder = CtcLabelDecoder(dict, useSpaceChar = false, expectedNumClasses = 4)
        val logits = floatArrayOf(
            -5f, 10f, -5f, -5f, // very sharp logit on A (~1.0)
            -5f, -5f, 0f, 0f    // tie between B and C (~0.5)
        )

        val decoded = decoder.decode(logits, timeSteps = 2, numClasses = 4)
        assertEquals("AB", decoded.text)
        assertEquals(0.75f, decoded.confidence, 1e-2f)
    }

    @Test
    fun `returns empty result when all timesteps predict blank`() {
        val decoder = CtcLabelDecoder(dict, useSpaceChar = true, expectedNumClasses = 5)
        val probs = floatArrayOf(
            0.9f, 0.05f, 0.05f, 0f, 0f,
            0.8f, 0.1f, 0.1f, 0f, 0f
        )

        val decoded = decoder.decode(probs, timeSteps = 2, numClasses = 5)
        assertEquals("", decoded.text)
        assertEquals(0f, decoded.confidence, 1e-6f)
    }
}
