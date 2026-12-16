package io.github.tebben.kist.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeocodePacingTest {
    @Test
    fun `stays at or below one request per second`() {
        assertTrue(GeocodePacing.MIN_INTERVAL_MS >= 1_000)
    }

    @Test
    fun `backoff doubles and caps at five minutes`() {
        assertEquals(0L, GeocodePacing.backoffMs(0))
        assertEquals(5_000L, GeocodePacing.backoffMs(1))
        assertEquals(10_000L, GeocodePacing.backoffMs(2))
        assertEquals(20_000L, GeocodePacing.backoffMs(3))
        assertEquals(300_000L, GeocodePacing.backoffMs(12))
        assertEquals(300_000L, GeocodePacing.backoffMs(100))
    }
}
