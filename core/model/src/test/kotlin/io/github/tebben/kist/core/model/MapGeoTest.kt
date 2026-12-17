package io.github.tebben.kist.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapGeoTest {

    private val ghentLat = 51.0545
    private val ghentLon = 3.7213

    @Test
    fun circleIsClosedAndAtTheRadius() {
        val ring = MapGeo.circle(ghentLat, ghentLon, 150.0, steps = 36)
        assertEquals(37, ring.size)
        assertEquals(ring.first(), ring.last())
        ring.forEach { (lon, lat) ->
            val d = GeoMath.distanceMeters(ghentLat, ghentLon, lat, lon)
            assertEquals(150.0, d, 2.0)
        }
    }

    @Test
    fun eastEdgeIsOneRadiusAway() {
        val (lon, lat) = MapGeo.eastEdge(ghentLat, ghentLon, 500.0)
        assertEquals(ghentLat, lat, 1e-9)
        assertEquals(500.0, GeoMath.distanceMeters(ghentLat, ghentLon, lat, lon), 2.0)
    }

    @Test
    fun boundsOfOnePointGrowsToTheMinimumSpan() {
        val b = MapGeo.boundsOf(listOf(ghentLat to ghentLon), minSpanMeters = 600.0)!!
        assertTrue(b.contains(ghentLat, ghentLon))
        assertEquals(600.0, GeoMath.distanceMeters(b.south, ghentLon, b.north, ghentLon), 5.0)
        assertEquals(600.0, GeoMath.distanceMeters(ghentLat, b.west, ghentLat, b.east), 5.0)
    }

    @Test
    fun boundsOfManyPointsCoversThemAll() {
        val points = listOf(51.05 to 3.72, 51.2172 to 4.421, 52.3731 to 4.8922)
        val b = MapGeo.boundsOf(points)!!
        points.forEach { (lat, lon) -> assertTrue(b.contains(lat, lon)) }
        assertEquals(51.05, b.south, 1e-9)
        assertEquals(4.8922, b.east, 1e-9)
        assertNull(MapGeo.boundsOf(emptyList()))
    }

    @Test
    fun tileMathMatchesKnownTiles() {
        // Ghent at zoom 10 is tile 522/342 (checked against the OSM tile grid).
        assertEquals(522, MapGeo.tileX(ghentLon, 10))
        assertEquals(342, MapGeo.tileY(ghentLat, 10))
        assertEquals(0, MapGeo.tileX(-180.0, 3))
        assertEquals(7, MapGeo.tileX(179.999, 3))
        val top = MapGeo.tileLatitude(342, 10)
        assertTrue(top > ghentLat && MapGeo.tileLatitude(343, 10) < ghentLat)
    }

    @Test
    fun tileCountGrowsFourfoldPerZoomForLargeAreas() {
        val city = GeoBounds(51.00, 3.65, 51.10, 3.80)
        val z12 = MapGeo.tileCount(city, 12, 12)
        val z13 = MapGeo.tileCount(city, 13, 13)
        assertTrue(z13 in (z12 * 2)..(z12 * 6))
        assertEquals(1, MapGeo.tileCount(city, 0, 0))
    }

    @Test
    fun offlineZoomStaysWithinTheTileCap() {
        val city = GeoBounds(51.00, 3.65, 51.10, 3.80)
        val zoom = MapGeo.offlineMaxZoom(city)
        assertNotNull(zoom)
        assertTrue(MapGeo.tileCount(city, 0, zoom!!) <= MapGeo.MAX_OFFLINE_TILES)
        if (zoom < MapGeo.MAX_OFFLINE_ZOOM) {
            assertTrue(MapGeo.tileCount(city, 0, zoom + 1) > MapGeo.MAX_OFFLINE_TILES)
        }
        // A whole country at street level does not fit in one download.
        assertNull(MapGeo.offlineMaxZoom(GeoBounds(49.5, 2.5, 53.5, 7.2), minUsefulZoom = 12))
    }

    @Test
    fun zoomForSpanIsDeeperForSmallerAreas() {
        val street = MapGeo.zoomForSpan(500.0, 400.0, ghentLat)
        val city = MapGeo.zoomForSpan(10_000.0, 400.0, ghentLat)
        assertTrue(street > city)
        assertTrue(street in 14.0..17.0)
    }
}
