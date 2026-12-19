package io.github.tebben.kist.location

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.data.KistDatabaseHelper
import io.github.tebben.kist.core.model.LocationSource
import io.github.tebben.kist.core.model.MemoryLocation
import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.core.model.SearchMode
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Location storage, place naming, known places and search exclusion against the real SQLite schema. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class PlacesRepositoryTest {

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()
    private val repo get() = app.container.repository

    private val korenmarkt = MemoryLocation(51.0545, 3.7213, 12.0, LocationSource.DEVICE)

    private fun note(text: String) = runBlocking {
        val record = repo.captureQuickMemory(rawText = text, scheduleAsyncEnrichment = false)!!
        repo.enrichMemory(record.raw.id)
        record.raw.id
    }

    private fun ftsHits(query: String) = runBlocking { repo.searchFtsIds(query, null, 30) }

    @Test
    fun `device location gets an offline town name that search finds`() = runBlocking {
        val id = note("Parked on level 3, row F")
        assertTrue("offline index", app.container.offlinePlaceCount() > 0)
        val located = repo.attachDeviceLocation(id, korenmarkt)!!
        assertEquals(LocationSource.DEVICE, located.location?.source)
        assertEquals("Gent, BE", located.place?.offlineLabel)
        assertEquals("Gent, BE", PlaceLabels.display(located))
        assertTrue(id in ftsHits("gent"))
        assertEquals(1, repo.placeStats().geocodableCount)
    }

    @Test
    fun `memories inside a known place show its name, leave search and are not geocoded`() = runBlocking {
        val home = note("Boiler service number 0412 34 56 78")
        val away = note("Great ramen place")
        repo.attachDeviceLocation(home, korenmarkt)
        repo.attachDeviceLocation(away, MemoryLocation(52.3731, 4.8922, 20.0))
        val place = repo.addKnownPlace("Home", korenmarkt.latitude, korenmarkt.longitude, 150)
        repo.resolvePlaces(recheckKnownPlaces = true)

        val homeRecord = repo.getRecordsByIds(listOf(home)).single()
        assertEquals("Home", PlaceLabels.display(homeRecord))
        assertNull(PlaceLabels.searchable(homeRecord))
        assertFalse(home in ftsHits("gent"))
        assertFalse(home in ftsHits("home"))
        // The note itself stays searchable.
        assertTrue(home in ftsHits("boiler"))
        assertTrue(away in ftsHits("amsterdam"))

        assertEquals(listOf(away), repo.geocodeCandidates().map { it.first })
        val filtered = repo.searchVault(knownPlaceId = place.id).records.map { it.raw.id }
        assertEquals(listOf(home), filtered)
        val stats = repo.placeStats()
        assertEquals(2, stats.locatedCount)
        assertEquals(1, stats.inKnownPlaceCount)
        assertEquals(1, stats.geocodableCount)

        // Deleting the place brings the town name back into search.
        repo.deleteKnownPlace(place.id)
        repo.resolvePlaces(recheckKnownPlaces = true)
        assertTrue(home in ftsHits("gent"))
    }

    @Test
    fun `near Den Haag lifts memories in Leidschendam, keeps notes without GPS and skips Home`() = runBlocking {
        val leidschendam = note("Nieuwe tegels uitgezocht")
        val quote = note("Offerte tegelzetter Den Haag badkamer")
        val home = note("Tegels over van de keuken")
        val gent = note("Tegels in de winkel gezien")
        repo.attachDeviceLocation(leidschendam, MemoryLocation(52.0833, 4.3889, 10.0))
        repo.attachDeviceLocation(home, MemoryLocation(52.0790, 4.3000, 10.0))
        repo.attachDeviceLocation(gent, korenmarkt)
        repo.addKnownPlace("Home", 52.0790, 4.3000, 150)
        repo.resolvePlaces(recheckKnownPlaces = true)

        val result = repo.searchVault("tegels near Den Haag")
        val ids = result.records.map { it.raw.id }
        // Leidschendam never says Den Haag, yet it ranks first; the GPS-less quote is still found by its words.
        assertEquals(leidschendam, ids.first())
        assertTrue(quote in ids)
        val distance = result.ranks.getValue(leidschendam).distanceMeters!!
        assertTrue(distance in 5_000.0..8_000.0)
        // Home stays out of the boost, Gent is too far: both rank on words only.
        assertNull(result.ranks[home]?.distanceMeters)
        assertNull(result.ranks[gent]?.distanceMeters)
        // A shop after "bij" is not a place.
        assertNull(repo.nearbyMatch("tegels bij de Lidl", null))
    }

    @Test
    fun `geocoded street name is stored once and indexed`() = runBlocking {
        val id = note("Bought flowers")
        repo.attachDeviceLocation(id, korenmarkt)
        val named = repo.storeGeocodedLabel(id, "Korenmarkt, Gent, BE")!!
        assertEquals("Korenmarkt, Gent, BE", PlaceLabels.display(named))
        assertTrue(id in ftsHits("korenmarkt"))
        assertTrue(repo.geocodeCandidates().isEmpty())
        assertEquals(0, repo.placeStats().geocodableCount)
        assertTrue(repo.searchVault("korenmarkt", mode = SearchMode.WORDS).records.any { it.raw.id == id })
    }

    @Test
    fun `re-indexing replaces the search row instead of adding one`() = runBlocking {
        val id = note("Tram 4 timetable")
        repo.enrichMemory(id)
        repo.attachDeviceLocation(id, korenmarkt)
        val rows = app.container.dbHelper.readableDatabase
            .rawQuery("SELECT COUNT(*) FROM memory_fts WHERE memory_id = $id", null)
            .use { c -> c.moveToFirst(); c.getInt(0) }
        assertEquals(1, rows)
    }

    @Test
    fun `a second fix never replaces the first`() = runBlocking {
        val id = note("Coffee")
        repo.attachDeviceLocation(id, korenmarkt)
        repo.attachDeviceLocation(id, MemoryLocation(52.3731, 4.8922, 5.0))
        assertEquals(51.0545, repo.getRecordsByIds(listOf(id)).single().location!!.latitude, 1e-9)
    }

    @Test
    fun `upgrade from version 4 copies legacy EXIF coordinates`() {
        val name = "kist-v4-test.db"
        app.deleteDatabase(name)
        val file = app.getDatabasePath(name).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL(
                "CREATE TABLE raw_memories (id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, raw_text TEXT NOT NULL, " +
                    "media_rel_path TEXT, captured_at_iso TEXT NOT NULL, captured_date TEXT NOT NULL, captured_time TEXT NOT NULL, " +
                    "exif_location TEXT, media_name TEXT)"
            )
            db.execSQL("CREATE TABLE spaces (id INTEGER PRIMARY KEY AUTOINCREMENT, code TEXT NOT NULL UNIQUE, name TEXT NOT NULL, description TEXT NOT NULL DEFAULT '', color_hex INTEGER NOT NULL, created_at_iso TEXT NOT NULL)")
            db.execSQL("CREATE TABLE derived_enrichments (memory_id INTEGER PRIMARY KEY, space_id INTEGER NOT NULL, space_user_locked INTEGER NOT NULL DEFAULT 0, ocr_text TEXT, summary TEXT, structured_facts TEXT, tags_json TEXT NOT NULL, pipeline_version INTEGER NOT NULL, model_id TEXT NOT NULL, status TEXT NOT NULL, updated_at_iso TEXT NOT NULL, media_type TEXT, media_sha256 TEXT, event_dates TEXT)")
            db.insert("raw_memories", null, ContentValues().apply {
                put("kind", "IMAGE"); put("raw_text", "Captured image"); put("captured_at_iso", "2026-07-01T12:00:00")
                put("captured_date", "2026-07-01"); put("captured_time", "12:00"); put("exif_location", "51,0545° N, 3,7213° E")
            })
            db.insert("raw_memories", null, ContentValues().apply {
                put("kind", "FACT"); put("raw_text", "No place"); put("captured_at_iso", "2026-07-01T12:00:00")
                put("captured_date", "2026-07-01"); put("captured_time", "12:00")
            })
            db.version = 4
        }
        val helper = object : KistDatabaseHelperForTest(app, name) {}
        helper.writableDatabase.rawQuery("SELECT memory_id, latitude, longitude, source FROM memory_locations", null).use { c ->
            assertEquals(1, c.count)
            c.moveToFirst()
            assertEquals(1L, c.getLong(0))
            assertEquals(51.0545, c.getDouble(1), 1e-9)
            assertEquals(3.7213, c.getDouble(2), 1e-9)
            assertEquals("EXIF", c.getString(3))
        }
        helper.close()
        app.deleteDatabase(name)
    }
}

/** Opens [KistDatabaseHelper]'s migrations on a scratch file instead of the app database. */
abstract class KistDatabaseHelperForTest(context: android.content.Context, private val name: String) :
    android.database.sqlite.SQLiteOpenHelper(context, name, null, KistDatabaseHelper.DATABASE_VERSION) {
    private val real = KistDatabaseHelper(context)
    override fun onConfigure(db: SQLiteDatabase) = real.onConfigure(db)
    override fun onCreate(db: SQLiteDatabase) = real.onCreate(db)
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = real.onUpgrade(db, oldVersion, newVersion)
}
