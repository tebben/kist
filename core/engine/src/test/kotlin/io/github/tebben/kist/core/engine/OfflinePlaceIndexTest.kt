package io.github.tebben.kist.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/** Runs against the bundled asset, so a broken rebuild of `places.kpl` fails here. */
class OfflinePlaceIndexTest {

    companion object {
        private lateinit var index: OfflinePlaceIndex

        @BeforeClass
        @JvmStatic
        fun load() {
            val asset = File("../data/src/main/assets/geo/places.kpl")
            index = asset.inputStream().use { OfflinePlaceIndex.read(it) }
        }
    }

    @Test
    fun `index holds the GeoNames towns`() {
        assertTrue(index.size > 150_000)
    }

    @Test
    fun `finds the nearest town`() {
        assertEquals("Gent, BE", index.nearest(51.0545, 3.7213)?.label)
        assertEquals("Amsterdam, NL", index.nearest(52.3731, 4.8922)?.label)
        assertEquals("NZ", index.nearest(-41.2865, 174.7762)?.countryCode)
    }

    @Test
    fun `handles the date line`() {
        // East of 180° the nearest town is Savusavu, Fiji, at 179,34° E.
        assertEquals("Savusavu, FJ", index.nearest(-16.78, -179.9, maxDistanceMeters = 100_000.0)?.label)
        assertNull(index.nearest(-16.78, -179.9))
    }

    @Test
    fun `open sea and invalid input give nothing`() {
        assertNull(index.nearest(45.0, -35.0))
        assertNull(index.nearest(0.0, 0.0))
        assertNull(index.nearest(120.0, 4.0))
    }
}
