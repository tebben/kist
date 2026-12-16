package io.github.tebben.kist.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class EuropeanFormatTest {

    @Test
    fun `formats durations as seconds with a comma decimal`() {
        assertEquals("6,0 s", EuropeanFormat.formatSeconds(6_031))
        assertEquals("0,4 s", EuropeanFormat.formatSeconds(420))
        assertEquals("12,6 s", EuropeanFormat.formatSeconds(12_635))
        assertEquals("0,0 s", EuropeanFormat.formatSeconds(-5))
    }

    @Test
    fun `formats bytes and euros with comma decimals`() {
        assertEquals("2,6 GB", EuropeanFormat.formatBytes(2_590_000_000L))
        assertEquals("€ 649,00", EuropeanFormat.formatEuro(64_900))
    }
}
