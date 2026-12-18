package io.github.tebben.kist.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacesTest {

    private val gentKorenmarkt = 51.0545 to 3.7213

    @Test
    fun `distance between Gent and Antwerpen is about 51 km`() {
        val d = GeoMath.distanceMeters(51.0543, 3.7174, 51.2194, 4.4025)
        assertEquals(51_000.0, d, 1_500.0)
    }

    @Test
    fun `coordinates format in lon-lat order and parse both new and legacy formats`() {
        val label = GeoMath.formatCoordinates(-33.8688, 151.2093)
        assertEquals("151,2093° E, 33,8688° S", label)
        val (lat, lon) = GeoMath.parseCoordinates(label)!!
        assertEquals(-33.8688, lat, 1e-9)
        assertEquals(151.2093, lon, 1e-9)
        // Legacy lat-lon rows in older DBs still parse cleanly.
        val (legacyLat, legacyLon) = GeoMath.parseCoordinates("33,8688° S, 151,2093° E")!!
        assertEquals(-33.8688, legacyLat, 1e-9)
        assertEquals(151.2093, legacyLon, 1e-9)
        assertNull(GeoMath.parseCoordinates("NAPOLI, IT"))
        assertNull(GeoMath.parseCoordinates("0,0000° E, 0,0000° N"))
    }

    @Test
    fun `known place contains points inside its radius only`() {
        val home = KnownPlace(1, "Home", gentKorenmarkt.first, gentKorenmarkt.second, 150)
        assertTrue(home.contains(51.0550, 3.7220)) // about 80 m away
        assertFalse(home.contains(51.0600, 3.7213)) // about 610 m away
    }

    @Test
    fun `overlapping known places pick the closest centre`() {
        val home = KnownPlace(1, "Home", 51.0545, 3.7213, 500)
        val work = KnownPlace(2, "Work", 51.0575, 3.7213, 500)
        assertEquals("Work", KnownPlace.match(listOf(home, work), 51.0570, 3.7213)?.name)
        assertEquals("Home", KnownPlace.match(listOf(home, work), 51.0550, 3.7213)?.name)
        assertNull(KnownPlace.match(listOf(home, work), 52.0, 4.0))
    }

    @Test
    fun `known place shows its name but stays out of search`() {
        val atHome = record(MemoryPlace(offlineLabel = "Gent, BE", geocoderLabel = "Korenmarkt, Gent, BE", knownPlaceId = 1, knownPlaceName = "Home"))
        assertEquals("Home", PlaceLabels.display(atHome))
        assertNull(PlaceLabels.searchable(atHome))
    }

    @Test
    fun `street name beats town name, bare coordinates are not searchable`() {
        val away = record(MemoryPlace(offlineLabel = "Gent, BE", geocoderLabel = "Korenmarkt, Gent, BE"))
        assertEquals("Korenmarkt, Gent, BE", PlaceLabels.display(away))
        assertEquals("Korenmarkt, Gent, BE", PlaceLabels.searchable(away))
        val town = record(MemoryPlace(offlineLabel = "Gent, BE"))
        assertEquals("Gent, BE", PlaceLabels.searchable(town))
        val unresolved = record(place = null)
        assertEquals("3,7213° E, 51,0545° N", PlaceLabels.display(unresolved))
        assertNull(PlaceLabels.searchable(unresolved))
    }

    @Test
    fun `suggestion finds the densest cluster outside known places`() {
        val home = List(8) { i -> 51.0545 + i * 0.0001 to 3.7213 }
        val elsewhere = List(3) { 52.37 to 4.89 }
        val suggestion = PlaceSuggester.suggest(home + elsewhere, emptyList())
        assertNotNull(suggestion)
        assertEquals(8, suggestion!!.memoryCount)
        assertEquals(51.0548, suggestion.latitude, 0.001)
        val known = KnownPlace(1, "Home", 51.0548, 3.7213, 300)
        assertNull(PlaceSuggester.suggest(home + elsewhere, listOf(known)))
    }

    @Test
    fun `street label drops blanks, house numbers and repeats`() {
        assertEquals("Korenmarkt, Gent, BE", PlaceLabelFormat.street("Korenmarkt", "Gent", "Gent", "be"))
        assertEquals("Gent, BE", PlaceLabelFormat.street(" ", null, "Gent", "BE"))
        assertNull(PlaceLabelFormat.street("12", null, null, "BE"))
    }

    @Test
    fun `distances format in metric with decimal comma`() {
        assertEquals("150 M", GeoMath.formatDistance(150.0))
        assertEquals("1,2 KM", GeoMath.formatDistance(1_240.0))
    }

    private fun record(place: MemoryPlace?) = MemoryRecord(
        raw = RawMemory(1, "MEM·001", MemoryKind.FACT, "parked on level 3", null, "2026-12-16T10:00:00", "2026-12-16", "10:00", null),
        derived = DerivedEnrichment(1, 1, false, null, null, null, emptyList(), 1, "m", EnrichmentStatus.INDEXED),
        space = Space(1, "INBOX", "Inbox", colorHex = 0),
        location = MemoryLocation(gentKorenmarkt.first, gentKorenmarkt.second, 8.0, LocationSource.DEVICE),
        place = place
    )
}
