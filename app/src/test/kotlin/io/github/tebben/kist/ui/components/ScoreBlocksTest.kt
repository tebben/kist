package io.github.tebben.kist.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ScoreBlocksTest {

    @Test
    fun `relevance maps to one to five lit blocks`() {
        assertEquals(5, litScoreBlocks(1.0))
        assertEquals(3, litScoreBlocks(0.5))
        assertEquals(2, litScoreBlocks(0.4))
        // A hit always shows at least one block, and out-of-range scores stay on the meter.
        assertEquals(1, litScoreBlocks(0.02))
        assertEquals(5, litScoreBlocks(1.7))
    }
}
