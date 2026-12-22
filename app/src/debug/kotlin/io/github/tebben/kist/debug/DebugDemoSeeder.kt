package io.github.tebben.kist.debug

import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.Log
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.data.KistDatabaseHelper
import io.github.tebben.kist.core.data.MediaStoreManager
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.LocationSource
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.ui.components.ThumbnailCache
import org.json.JSONArray
import java.io.File
import java.time.LocalDate
import kotlin.concurrent.thread
import kotlin.math.cos
import kotlin.math.sin

/**
 * Debug-only receiver triggered by `just seed-demo` to populate `Kist Dev` with 48 realistic,
 * diverse memories (tickets, events, receipts, PDFs, Markdown docs, recipes, photos, AI captions,
 * screenshots, known places, and spaces). Never packaged in release builds.
 */
class DebugDemoReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SEED_DEMO) return
        val pending = goAsync()
        val appContext = context.applicationContext
        thread(name = "kist-demo-seeder") {
            try {
                val count = DebugDemoSeeder.seed(appContext)
                Log.i(TAG, "Seeded $count demo memories into Kist Dev")
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to seed demo dataset", t)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_SEED_DEMO = "io.github.tebben.kist.debug.SEED_DEMO"
        private const val TAG = "KistDemoSeed"
    }
}

object DebugDemoSeeder {

    private data class DemoSpace(val code: String, val name: String, val desc: String, val colorHex: Long)
    private data class DemoPlace(val name: String, val lat: Double, val lon: Double, val radiusM: Int)
    private data class DemoEntry(
        val daysAgo: Long,
        val time: String,
        val kind: MemoryKind,
        val rawText: String,
        val spaceCode: String = "INBOX",
        val mediaType: MediaType? = null,
        val mediaArt: ArtStyle? = null,
        val fileName: String? = null,
        val fileContent: String? = null,
        val summary: String? = null,
        val receiptFacts: String? = null,
        val ocrText: String? = null,
        val tags: List<String> = emptyList(),
        val eventDaysOffset: Int? = null,
        val eventTime: String? = null,
        val placeName: String? = null
    )

    private enum class ArtStyle {
        DIAL, ESPRESSO, FOREST_TRAIL, RAMEN, VINYL, PLANT, WORKBENCH,
        CANAL, DESK_SETUP, SUNSET_PIER, RECEIPT_PAPER, SCREENSHOT_TRACK,
        SCREENSHOT_FLIGHT, SCREENSHOT_WEATHER, HARDWARE_SCREWS, BOARD_GAME
    }

    fun seed(context: Context): Int {
        val app = context.applicationContext as KistApplication
        val container = app.container
        val db = container.dbHelper.writableDatabase
        val mediaDir = File(context.filesDir, MediaStoreManager.MEDIA_DIR_NAME).apply { mkdirs() }

        // Clear existing debug vault files and thumbnails cleanly.
        mediaDir.listFiles()?.forEach { it.delete() }
        container.thumbnailStore.clear()
        ThumbnailCache.clear()

        val today = KistClock.today()
        val nowIso = "${today}T12:00:00"

        val spaces = listOf(
            DemoSpace("WORK", "Work", "Projects, deployments & architecture", 0xFF6B7CFF),
            DemoSpace("HOME", "Home", "House, maintenance & recipes", 0xFF36B37E),
            DemoSpace("FINANCE", "Finance", "Receipts, invoices & warranties", 0xFFE6A23C),
            DemoSpace("TRAVEL", "Travel", "Tickets, trips & places", 0xFF4AA8FF)
        )

        val places = listOf(
            // Home in Den Haag, Office in Leiden.
            DemoPlace("Home", 52.0790, 4.3000, 150),
            DemoPlace("Office", 52.1660, 4.4810, 200),
            DemoPlace("Amsterdam", 52.3676, 4.9041, 450),
            DemoPlace("Delft", 52.0116, 4.3571, 350)
        )

        val entries = buildEntries(today)

        db.beginTransaction()
        try {
            // Wipe tables in dependency-safe order; keep default Inbox space (id = 1).
            db.execSQL("DELETE FROM ${KistDatabaseHelper.FTS_TABLE}")
            db.execSQL("DELETE FROM ${KistDatabaseHelper.VECTOR_TABLE}")
            db.execSQL("DELETE FROM memory_places")
            db.execSQL("DELETE FROM memory_locations")
            db.execSQL("DELETE FROM memory_user_edits")
            db.execSQL("DELETE FROM memory_user_types")
            db.execSQL("DELETE FROM derived_enrichments")
            db.execSQL("DELETE FROM memory_file_readings")
            db.execSQL("DELETE FROM memory_files")
            db.execSQL("DELETE FROM raw_memories")
            db.execSQL("DELETE FROM known_places")
            db.execSQL("DELETE FROM spaces WHERE id != 1")
            db.execSQL("DELETE FROM sqlite_sequence WHERE name IN ('raw_memories', 'known_places', 'memory_files')")

            val spaceIds = mutableMapOf("INBOX" to 1L)
            for (sp in spaces) {
                val id = db.insert(
                    "spaces",
                    null,
                    ContentValues().apply {
                        put("code", sp.code)
                        put("name", sp.name)
                        put("description", sp.desc)
                        put("color_hex", sp.colorHex)
                        put("created_at_iso", nowIso)
                    }
                )
                spaceIds[sp.code] = id
            }

            val placeMap = mutableMapOf<String, Pair<Long, DemoPlace>>()
            for (pl in places) {
                val id = db.insert(
                    "known_places",
                    null,
                    ContentValues().apply {
                        put("name", pl.name)
                        put("latitude", pl.lat)
                        put("longitude", pl.lon)
                        put("radius_m", pl.radiusM)
                        put("created_at_iso", nowIso)
                    }
                )
                placeMap[pl.name] = id to pl
            }

            // Insert oldest -> newest so MEM·001..MEM·048 ascend naturally chronologically.
            entries.reversed().forEachIndexed { idx, entry ->
                val date = today.minusDays(entry.daysAgo)
                val dateStr = date.toString()
                val capturedIso = "${dateStr}T${entry.time}:00"

                var relPath: String? = null
                var mediaName: String? = entry.fileName
                if (entry.mediaArt != null) {
                    val fname = "KIST_DEMO_${"%03d".format(idx + 1)}.jpg"
                    val file = File(mediaDir, fname)
                    writeProceduralPhoto(file, entry.mediaArt, idx)
                    relPath = "${MediaStoreManager.MEDIA_DIR_NAME}/$fname"
                    if (mediaName == null) mediaName = fname
                } else if (entry.fileName != null) {
                    val ext = entry.fileName.substringAfterLast('.', "txt")
                    val fname = "KIST_DEMO_${"%03d".format(idx + 1)}.$ext"
                    val file = File(mediaDir, fname)
                    if (ext.equals("pdf", ignoreCase = true)) {
                        file.writeText(MINIMAL_PDF)
                    } else {
                        file.writeText(entry.fileContent ?: entry.rawText)
                    }
                    relPath = "${MediaStoreManager.MEDIA_DIR_NAME}/$fname"
                }

                val memId = db.insert(
                    "raw_memories",
                    null,
                    ContentValues().apply {
                        put("kind", entry.kind.name)
                        put("raw_text", entry.rawText)
                        put("media_rel_path", relPath)
                        put("captured_at_iso", capturedIso)
                        put("captured_date", dateStr)
                        put("captured_time", entry.time)
                        put("exif_location", entry.placeName)
                        put("media_name", mediaName)
                    }
                )

                if (relPath != null) {
                    db.insert(
                        "memory_files",
                        null,
                        ContentValues().apply {
                            put("memory_id", memId)
                            put("position", 0)
                            put("kind", if (entry.kind == MemoryKind.FILE) MemoryKind.FILE.name else MemoryKind.IMAGE.name)
                            put("media_rel_path", relPath)
                            put("media_name", mediaName)
                            put("added_at_iso", capturedIso)
                        }
                    )
                }

                val eventDatesJson = entry.eventDaysOffset?.let { offset ->
                    val evDate = today.plusDays(offset.toLong())
                    val token = if (entry.eventTime != null) "${evDate}T${entry.eventTime}" else evDate.toString()
                    JSONArray(listOf(token)).toString()
                }
                val tagsJson = JSONArray(entry.tags).toString()
                val spaceId = spaceIds[entry.spaceCode] ?: 1L
                val isReceipt = entry.mediaType == MediaType.RECEIPT

                db.insert(
                    "derived_enrichments",
                    null,
                    ContentValues().apply {
                        put("memory_id", memId)
                        put("space_id", spaceId)
                        put("space_user_locked", if (spaceId != 1L) 1 else 0)
                        put("ocr_text", entry.ocrText)
                        put("summary", entry.summary)
                        put("structured_facts", if (isReceipt) entry.receiptFacts else null)
                        put("tags_json", tagsJson)
                        put("pipeline_version", KistDatabaseHelper.PIPELINE_VERSION)
                        put("model_id", "gemma-4-e2b")
                        put("status", EnrichmentStatus.LLM_INDEXED.name)
                        put("updated_at_iso", capturedIso)
                        put("media_type", entry.mediaType?.name)
                        put("event_dates", eventDatesJson)
                    }
                )

                db.insert(
                    KistDatabaseHelper.FTS_TABLE,
                    null,
                    ContentValues().apply {
                        put("docid", memId)
                        put("memory_id", memId)
                        put("raw_text", entry.rawText)
                        put("ocr_text", entry.ocrText.orEmpty())
                        put("summary", entry.summary.orEmpty())
                        put("structured_facts", if (isReceipt) entry.receiptFacts.orEmpty() else "")
                        put("tags", entry.tags.joinToString(" "))
                        put("exif_location", entry.placeName.orEmpty())
                    }
                )

                entry.placeName?.let { pName ->
                    placeMap[pName]?.let { (placeId, pl) ->
                        // Slight deterministic jitter so nearby pins spread neatly on the Vault map.
                        val jitterLat = ((idx % 7) - 3) * 0.00045
                        val jitterLon = (((idx * 3) % 7) - 3) * 0.00055
                        db.insert(
                            "memory_locations",
                            null,
                            ContentValues().apply {
                                put("memory_id", memId)
                                put("latitude", pl.lat + jitterLat)
                                put("longitude", pl.lon + jitterLon)
                                put("accuracy_m", 12.0)
                                put("source", LocationSource.EXIF.name)
                                put("recorded_at_iso", capturedIso)
                            }
                        )
                        db.insert(
                            "memory_places",
                            null,
                            ContentValues().apply {
                                put("memory_id", memId)
                                put("known_place_id", placeId)
                                put("offline_label", pl.name)
                                put("pipeline_version", KistDatabaseHelper.PLACE_PIPELINE_VERSION)
                                put("resolved_at_iso", capturedIso)
                            }
                        )
                    }
                }
            }

            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        return entries.size
    }

    private fun buildEntries(today: LocalDate): List<DemoEntry> {
        val d0 = today.toString()
        val d1 = today.minusDays(1).toString()
        val d3 = today.minusDays(3).toString()
        val d4 = today.minusDays(4).toString()
        val d5 = today.minusDays(5).toString()
        val d14 = today.minusDays(14).toString()
        val d22 = today.minusDays(22).toString()
        val d36 = today.minusDays(36).toString()
        val d51 = today.minusDays(51).toString()

        return listOf(
            // ── TODAY (6) ───────────────────────────────────────────
            DemoEntry(
                daysAgo = 0, time = "12:18", kind = MemoryKind.FILE,
                rawText = "Concert Lucas Meijer in Paard, goeie reden om de kerstborrel op werk te skippen",
                spaceCode = "TRAVEL", mediaType = MediaType.TICKET,
                fileName = "Stager-Tickets-Paard-Lucas-Meijer.pdf",
                summary = "E-ticket for Lucas Meijer live at Paard, Den Haag.",
                ocrText = "Paard\nLucas Meijer Live\nAanvang 20:00\nPrijs € 24,50\nPrinsegracht 12, Den Haag",
                tags = listOf("#ticket", "#concert", "#paard", "#den-haag"),
                eventDaysOffset = 2, eventTime = "20:00", placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 0, time = "11:42", kind = MemoryKind.FACT,
                rawText = "Order M3 stainless hex bolts for the balcony planter rack",
                spaceCode = "HOME",
                tags = listOf("#balkon", "#klus", "#todo")
            ),
            DemoEntry(
                daysAgo = 0, time = "10:55", kind = MemoryKind.IMAGE,
                rawText = "Weekly groceries + oat milk and sourdough",
                spaceCode = "FINANCE", mediaType = MediaType.RECEIPT, mediaArt = ArtStyle.RECEIPT_PAPER,
                receiptFacts = "Albert Heijn · € 34,85 · $d0",
                summary = "Groceries at Albert Heijn including oat milk, sourdough loaf, eggs, and tomatoes.",
                ocrText = "ALBERT HEIJN\nHAVERMELK 2,19\nZUURDESEM 3,95\nTOTAAL EUR 34,85\n$d0",
                tags = listOf("#bon", "#boodschappen", "#albert-heijn"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 0, time = "09:30", kind = MemoryKind.IMAGE,
                rawText = "Captured photo",
                spaceCode = "INBOX", mediaType = MediaType.PHOTO, mediaArt = ArtStyle.ESPRESSO,
                summary = "Fresh double espresso extraction with tiger-stripe crema in a ceramic cup on a walnut counter.",
                tags = listOf("#koffie", "#espresso", "#ochtend"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 0, time = "08:50", kind = MemoryKind.FACT,
                rawText = "K·01 Release Checklist\n- Verify offline model unload after 2 min idle\n- Check dark & light contrast on Pixel 7 Pro\n- Run full JVM recall eval before tagging",
                spaceCode = "WORK",
                tags = listOf("#release", "#kist", "#android", "#checklist"),
                placeName = "Office"
            ),
            DemoEntry(
                daysAgo = 0, time = "08:15", kind = MemoryKind.FACT,
                rawText = "Call Marieke about Sunday dinner",
                spaceCode = "INBOX",
                tags = listOf("#familie")
            ),

            // ── YESTERDAY (8) ───────────────────────────────────────
            DemoEntry(
                daysAgo = 1, time = "21:40", kind = MemoryKind.FACT,
                rawText = "Dentist check-up with Dr. Kuipers, Parkweg 8 — bring insurance card",
                spaceCode = "HOME",
                tags = listOf("#afspraak", "#tandarts"),
                eventDaysOffset = 4, eventTime = "09:30", placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 1, time = "19:22", kind = MemoryKind.IMAGE,
                rawText = "Thermostaat woonkamer: overdag 19,5 °C, 's nachts 16 °C. Batterij vervangen voor de winter.",
                spaceCode = "HOME", mediaType = MediaType.PHOTO, mediaArt = ArtStyle.DIAL,
                summary = "Close-up of a round wall thermostat dial set to 19,5 °C.",
                tags = listOf("#thermostaat", "#verwarming", "#thuis"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 1, time = "17:05", kind = MemoryKind.IMAGE,
                rawText = "AEG dishwasher replacement order",
                spaceCode = "FINANCE", mediaType = MediaType.RECEIPT, mediaArt = ArtStyle.RECEIPT_PAPER,
                receiptFacts = "Coolblue B.V. · € 649,00 · $d1",
                summary = "Coolblue invoice for AEG SX74HY21CE built-in dishwasher with 2-year warranty.",
                ocrText = "COOLBLUE B.V.\nAEG SX74HY21CE\nEUR 649,00\n2 JAAR GARANTIE\n$d1",
                tags = listOf("#bon", "#coolblue", "#garantie", "#keuken"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 1, time = "16:10", kind = MemoryKind.FILE,
                rawText = "NS Intercity return Den Haag Centraal -> Amsterdam Centraal",
                spaceCode = "TRAVEL", mediaType = MediaType.TICKET,
                fileName = "NS-e-ticket-Amsterdam-Centraal.pdf",
                summary = "NS return train ticket between Den Haag Centraal and Amsterdam Centraal.",
                ocrText = "NS E-TICKET\nDen Haag Centraal - Amsterdam Centraal\n2e klas · Retour\n€ 32,40",
                tags = listOf("#ticket", "#ns", "#trein", "#amsterdam"),
                eventDaysOffset = 6, eventTime = "10:15", placeName = "Office"
            ),
            DemoEntry(
                daysAgo = 1, time = "14:35", kind = MemoryKind.FACT,
                rawText = "Shoyu Ramen Broth\n- 1,5 L chicken & kombu dashi simmered 4 h at 85 °C\n- 60 mL usukuchi soy sauce + 20 mL mirin\n- Soft-boiled egg 6 min 30 s, ice bath",
                spaceCode = "HOME", mediaType = MediaType.RECIPE,
                tags = listOf("#recept", "#ramen", "#koken"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 1, time = "12:15", kind = MemoryKind.IMAGE,
                rawText = "PostNL parcel tracking code 3SKIST904821NL — arrives Friday between 14:00 and 16:30",
                spaceCode = "INBOX", mediaType = MediaType.SCREENSHOT, mediaArt = ArtStyle.SCREENSHOT_TRACK,
                summary = "PostNL delivery window screenshot for package 3SKIST904821NL.",
                tags = listOf("#postnl", "#pakket", "#tracking")
            ),
            DemoEntry(
                daysAgo = 1, time = "10:05", kind = MemoryKind.FILE,
                rawText = "K·01 tactile keybed & anodized finish notes",
                spaceCode = "WORK", mediaType = MediaType.DOCUMENT,
                fileName = "k01-hardware-notes.md",
                fileContent = "# K·01 Hardware Notes\n\n- 1,5 dp modular seam grid\n- Bead-blasted aluminum micro-grain at 3,6%\n- Keyhole moat + radial PBT dish",
                summary = "Design notes on K·01 anodized chassis texture, seam grid, and keycap shading.",
                tags = listOf("#design", "#kist", "#docs"),
                placeName = "Office"
            ),
            DemoEntry(
                daysAgo = 1, time = "08:44", kind = MemoryKind.FACT,
                rawText = "Pan",
                spaceCode = "INBOX",
                tags = listOf("#keuken")
            ),

            // ── THIS WEEK (10) ──────────────────────────────────────
            DemoEntry(
                daysAgo = 2, time = "20:14", kind = MemoryKind.FACT,
                rawText = "Spelletjesavond bij Daan: Wingspan gewonnen met 92 punten, volgende keer Cascadia",
                spaceCode = "INBOX",
                tags = listOf("#bordspel", "#spelletjes", "#vrienden"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 2, time = "17:45", kind = MemoryKind.IMAGE,
                rawText = "Running shoes and a rain jacket",
                spaceCode = "FINANCE", mediaType = MediaType.RECEIPT, mediaArt = ArtStyle.RECEIPT_PAPER,
                receiptFacts = "Decathlon · € 89,95 · ${today.minusDays(2)}",
                summary = "Decathlon receipt for running shoes and a lightweight rain jacket.",
                ocrText = "DECATHLON\nHARDLOOPSCHOENEN 59,99\nREGENJAS 29,96\nTOTAAL € 89,95",
                tags = listOf("#bon", "#decathlon", "#hardlopen"),
                placeName = "Delft"
            ),
            DemoEntry(
                daysAgo = 2, time = "14:20", kind = MemoryKind.IMAGE,
                rawText = "Captured photo",
                spaceCode = "TRAVEL", mediaType = MediaType.PHOTO, mediaArt = ArtStyle.FOREST_TRAIL,
                summary = "Misty autumn trail through the Meijendel dunes with golden light filtering through pine trees.",
                tags = listOf("#natuur", "#wandelen", "#duinen"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 3, time = "19:30", kind = MemoryKind.FILE,
                rawText = "Filmhuis Den Haag — late screening Perfect Days (Row 6, Seats 11–12)",
                spaceCode = "TRAVEL", mediaType = MediaType.TICKET,
                fileName = "Filmhuis-Den-Haag-Ticket.pdf",
                summary = "Two cinema seats at Filmhuis Den Haag, Row 6 Seats 11–12.",
                ocrText = "FILMHUIS DEN HAAG\nPerfect Days\nRij 6 Stoel 11-12\n20:30",
                tags = listOf("#ticket", "#film", "#filmhuis"),
                eventDaysOffset = 9, eventTime = "20:30", placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 3, time = "15:12", kind = MemoryKind.IMAGE,
                rawText = "Birch plywood shelf brackets and wood glue",
                spaceCode = "FINANCE", mediaType = MediaType.RECEIPT, mediaArt = ArtStyle.RECEIPT_PAPER,
                receiptFacts = "Hornbach · € 47,20 · $d3",
                summary = "Hornbach hardware receipt for brackets, screws, and wood adhesive.",
                ocrText = "HORNBACH\nPLANKDRAGERS 28,50\nHOUTLIJM 8,95\nTOTAAL 47,20 EUR",
                tags = listOf("#bon", "#hornbach", "#klus"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 4, time = "18:05", kind = MemoryKind.FACT,
                rawText = "Sourdough Country Loaf (75% hydration)\n- 450 g strong bread flour + 50 g whole rye\n- 375 g water at 26 °C + 100 g active starter\n- 10 g sea salt, bulk 4,5 h at 21 °C, bake 230 °C",
                spaceCode = "HOME", mediaType = MediaType.RECIPE,
                tags = listOf("#recept", "#zuurdesem", "#bakken"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 4, time = "13:40", kind = MemoryKind.IMAGE,
                rawText = "Pegboard + cable trays for studio desk",
                spaceCode = "FINANCE", mediaType = MediaType.RECEIPT, mediaArt = ArtStyle.RECEIPT_PAPER,
                receiptFacts = "IKEA Delft · € 129,00 · $d4",
                summary = "IKEA receipt for SKADIS pegboard, hooks, and under-desk cable management.",
                ocrText = "IKEA DELFT\nSKADIS 49,00\nSIGNUM 30,00\nTOTAAL EUR 129,00",
                tags = listOf("#bon", "#ikea", "#bureau"),
                placeName = "Delft"
            ),
            DemoEntry(
                daysAgo = 5, time = "21:10", kind = MemoryKind.IMAGE,
                rawText = "Picked up De Vlinders – Nachtvlucht on 180 g vinyl",
                spaceCode = "HOME", mediaType = MediaType.PHOTO, mediaArt = ArtStyle.VINYL,
                summary = "Black vinyl LP spinning on a matte aluminum turntable platter.",
                tags = listOf("#vinyl", "#muziek", "#platenzaak"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 5, time = "11:20", kind = MemoryKind.FILE,
                rawText = "Annual electricity & gas fixed tariff renewal (0,27 €/kWh)",
                spaceCode = "FINANCE", mediaType = MediaType.DOCUMENT,
                fileName = "Vattenfall-Contract-2026.pdf",
                summary = "Vattenfall 1-year fixed energy contract starting January 2026.",
                ocrText = "VATTENFALL\nVast contract 1 jaar\nStroom: € 0,27 / kWh\nGas: € 1,28 / m3",
                tags = listOf("#contract", "#energie", "#pdf"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 5, time = "10:02", kind = MemoryKind.IMAGE,
                rawText = "Lunch with team after sprint demo",
                spaceCode = "FINANCE", mediaType = MediaType.RECEIPT, mediaArt = ArtStyle.RECEIPT_PAPER,
                receiptFacts = "Lunchroom De Klok · € 28,50 · $d5",
                summary = "Lunch receipt at Lunchroom De Klok in Leiden.",
                ocrText = "LUNCHROOM DE KLOK\n2x SOEP + BROOD\n2x FLAT WHITE\nTOTAAL € 28,50",
                tags = listOf("#bon", "#lunch", "#werk"),
                placeName = "Office"
            ),

            // ── ARCHIVE — LAST MONTH & EARLIER (24) ─────────────────
            DemoEntry(
                daysAgo = 9, time = "16:40", kind = MemoryKind.FACT,
                rawText = "Reading List 2026\n- Dieter Rams: As Little Design as Possible\n- Designing Data-Intensive Applications\n- The Timeless Way of Building",
                spaceCode = "WORK",
                tags = listOf("#boeken", "#design", "#architectuur")
            ),
            DemoEntry(
                daysAgo = 11, time = "11:15", kind = MemoryKind.FILE,
                rawText = "Stedelijk Museum Amsterdam — Bauhaus & Industrial Design exhibition",
                spaceCode = "TRAVEL", mediaType = MediaType.TICKET,
                fileName = "Stedelijk-Museum-Pass.pdf",
                summary = "Timed entry ticket for Stedelijk Museum Amsterdam.",
                ocrText = "STEDELIJK MUSEUM AMSTERDAM\nMuseumplein 10\nEntree 11:30\n€ 22,50",
                tags = listOf("#ticket", "#museum", "#amsterdam", "#design"),
                placeName = "Amsterdam"
            ),
            DemoEntry(
                daysAgo = 12, time = "18:55", kind = MemoryKind.IMAGE,
                rawText = "Captured photo",
                spaceCode = "HOME", mediaType = MediaType.PHOTO, mediaArt = ArtStyle.RAMEN,
                summary = "Steaming bowl of homemade shoyu ramen topped with jammy egg, nori, and sliced scallions.",
                tags = listOf("#eten", "#ramen", "#thuis"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 14, time = "17:20", kind = MemoryKind.IMAGE,
                rawText = "Weekend groceries & sparkling water",
                spaceCode = "FINANCE", mediaType = MediaType.RECEIPT, mediaArt = ArtStyle.RECEIPT_PAPER,
                receiptFacts = "Jumbo · € 51,15 · $d14",
                summary = "Jumbo supermarket receipt for weekly produce, pasta, and drinks.",
                ocrText = "JUMBO SUPERMARKTEN\nGROENTE & FRUIT\nOLIJFOLIE 8,49\nTOTAAL € 51,15",
                tags = listOf("#bon", "#jumbo", "#boodschappen"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 15, time = "15:10", kind = MemoryKind.FACT,
                rawText = "Oma’s Appeltaart\n- 1,2 kg Elstar apples + 2 tsp cinnamon + 50 g raisins\n- 300 g flour, 200 g cold butter, 150 g caster sugar\n- Bake 55 min at 180 °C in 24 cm springform",
                spaceCode = "HOME", mediaType = MediaType.RECIPE,
                tags = listOf("#recept", "#appeltaart", "#bakken"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 17, time = "09:12", kind = MemoryKind.IMAGE,
                rawText = "Croissants and bread rolls for office stand-up",
                spaceCode = "FINANCE", mediaType = MediaType.RECEIPT, mediaArt = ArtStyle.RECEIPT_PAPER,
                receiptFacts = "Bakker Bart · € 12,40 · ${today.minusDays(17)}",
                summary = "Bakery receipt from Bakker Bart for 6 croissants.",
                ocrText = "BAKKER BART\n6x CROISSANT\nTOTAAL € 12,40",
                tags = listOf("#bon", "#bakker", "#werk"),
                placeName = "Office"
            ),
            DemoEntry(
                daysAgo = 19, time = "14:05", kind = MemoryKind.IMAGE,
                rawText = "Captured photo",
                spaceCode = "WORK", mediaType = MediaType.PHOTO, mediaArt = ArtStyle.PLANT,
                summary = "A small terracotta potted maranta plant on a warm oak shelf beside design monographs.",
                tags = listOf("#plant", "#kantoor", "#interieur"),
                placeName = "Office"
            ),
            DemoEntry(
                daysAgo = 21, time = "22:15", kind = MemoryKind.IMAGE,
                rawText = "Cascadia opgezet voor de spelletjesavond, uitbreiding nog in de doos",
                spaceCode = "HOME", mediaType = MediaType.PHOTO, mediaArt = ArtStyle.BOARD_GAME,
                summary = "Hexagonal board game tiles and wooden tokens laid out on a dark table.",
                tags = listOf("#bordspel", "#cascadia", "#spelletjes"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 22, time = "16:30", kind = MemoryKind.IMAGE,
                rawText = "KLM KL1143 Amsterdam -> Oslo booking ref R7W2QD",
                spaceCode = "TRAVEL", mediaType = MediaType.SCREENSHOT, mediaArt = ArtStyle.SCREENSHOT_FLIGHT,
                summary = "Flight itinerary screenshot for KLM KL1143 AMS to OSL.",
                tags = listOf("#vlucht", "#klm", "#oslo", "#reizen"),
                eventDaysOffset = 21, eventTime = "08:40", placeName = "Amsterdam"
            ),
            DemoEntry(
                daysAgo = 24, time = "10:45", kind = MemoryKind.FILE,
                rawText = "Apartment parking bay & storage locker addendum",
                spaceCode = "HOME", mediaType = MediaType.DOCUMENT,
                fileName = "Huurovereenkomst-Addendum-Berging.pdf",
                summary = "Signed addendum covering storage unit B14 and bike bay access.",
                ocrText = "ADDENDUM HUUROVEREENKOMST\nBerging B14 · Fietsenstalling\nIngangsdatum 2026-01-01",
                tags = listOf("#huis", "#contract", "#berging"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 26, time = "19:50", kind = MemoryKind.FACT,
                rawText = "Pasta Carbonara (no cream)\n- 200 g guanciale rendered crisp over medium-low heat\n- 3 egg yolks + 1 whole egg + 80 g Pecorino Romano\n- Emulsify off heat with starchy pasta water",
                spaceCode = "HOME", mediaType = MediaType.RECIPE,
                tags = listOf("#recept", "#pasta", "#italiaans"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 28, time = "16:15", kind = MemoryKind.IMAGE,
                rawText = "Evening walk along Brouwersgracht after rain",
                spaceCode = "TRAVEL", mediaType = MediaType.PHOTO, mediaArt = ArtStyle.CANAL,
                summary = "Reflected warm streetlamp glow over an Amsterdam canal at dusk.",
                tags = listOf("#amsterdam", "#gracht", "#foto"),
                placeName = "Amsterdam"
            ),
            DemoEntry(
                daysAgo = 32, time = "13:20", kind = MemoryKind.IMAGE,
                rawText = "Buienradar: zaterdag droog tussen 10:00 en 14:00, daarna regen",
                spaceCode = "HOME", mediaType = MediaType.SCREENSHOT, mediaArt = ArtStyle.SCREENSHOT_WEATHER,
                summary = "Weather app screenshot with a dry window on Saturday morning and rain after 14:00.",
                tags = listOf("#weer", "#buienradar", "#weekend")
            ),
            DemoEntry(
                daysAgo = 34, time = "11:00", kind = MemoryKind.FACT,
                rawText = "Mesh wifi in de meterkast\n- Serial: MW-5531-7720\n- Guest network: Gasten-5G\n- Admin PIN in the password manager",
                spaceCode = "HOME",
                tags = listOf("#netwerk", "#wifi", "#thuis"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 36, time = "09:40", kind = MemoryKind.FACT,
                rawText = "Colombia Huila — 18 g in, 36 g out in 28 s at 93 °C, caramel & red apple finish",
                spaceCode = "HOME",
                tags = listOf("#koffie", "#espresso", "#bonen"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 38, time = "14:55", kind = MemoryKind.FILE,
                rawText = "USB-C GaN 100 W travel charger + braided cable invoice",
                spaceCode = "FINANCE", mediaType = MediaType.RECEIPT,
                fileName = "Bol-Factuur-9928410.pdf",
                receiptFacts = "Bol.com · € 74,90 · ${today.minusDays(38)}",
                summary = "Bol.com PDF invoice for Anker 100 W GaN USB-C charger.",
                ocrText = "BOL.COM FACTUUR\nAnker 100W GaN Charger\nTotaal incl. BTW € 74,90",
                tags = listOf("#bon", "#bol", "#elektronica")
            ),
            DemoEntry(
                daysAgo = 40, time = "20:05", kind = MemoryKind.IMAGE,
                rawText = "Workbench in de schuur opgeruimd: zaagjes links, schroevendraaiers rechts",
                spaceCode = "HOME", mediaType = MediaType.PHOTO, mediaArt = ArtStyle.WORKBENCH,
                summary = "Tidy workbench with hand tools hung on a pegboard above it.",
                tags = listOf("#schuur", "#gereedschap", "#klus"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 42, time = "12:30", kind = MemoryKind.FILE,
                rawText = "Kunstmuseum Den Haag — Mondriaan & De Stijl exhibition pass",
                spaceCode = "TRAVEL", mediaType = MediaType.TICKET,
                fileName = "Kunstmuseum-Den-Haag-Pass.pdf",
                summary = "Exhibition pass for Mondriaan & De Stijl at Kunstmuseum Den Haag.",
                ocrText = "KUNSTMUSEUM DEN HAAG\nMondriaan & De Stijl\nStadhouderslaan 41\n€ 27,50",
                tags = listOf("#ticket", "#museum", "#den-haag", "#design"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 45, time = "15:25", kind = MemoryKind.IMAGE,
                rawText = "Clean minimal studio desk setup after cable routing",
                spaceCode = "WORK", mediaType = MediaType.PHOTO, mediaArt = ArtStyle.DESK_SETUP,
                summary = "Minimal matte workstation with mechanical keyboard, studio monitors, and warm task lamp.",
                tags = listOf("#bureau", "#setup", "#werk"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 48, time = "08:30", kind = MemoryKind.FACT,
                rawText = "Tire pressure cold: front 2,3 bar, rear 2,5 bar (winter tyres)",
                spaceCode = "HOME",
                tags = listOf("#auto", "#banden", "#onderhoud")
            ),
            DemoEntry(
                daysAgo = 51, time = "16:10", kind = MemoryKind.FILE,
                rawText = "AEG SX74HY21CE extended 5-year motor warranty certificate",
                spaceCode = "FINANCE", mediaType = MediaType.DOCUMENT,
                fileName = "AEG-Warranty-SX74HY21CE.pdf",
                summary = "Extended manufacturer warranty certificate valid through 2031.",
                ocrText = "AEG HOME APPLIANCES\nModel SX74HY21CE\n5-Year Warranty Certificate\nDate: $d51",
                tags = listOf("#garantie", "#aeg", "#pdf")
            ),
            DemoEntry(
                daysAgo = 56, time = "18:45", kind = MemoryKind.IMAGE,
                rawText = "Captured photo",
                spaceCode = "TRAVEL", mediaType = MediaType.PHOTO, mediaArt = ArtStyle.SUNSET_PIER,
                summary = "Warm orange sunset reflecting across the North Sea past the Scheveningen pier silhouette.",
                tags = listOf("#strand", "#zonsondergang", "#foto"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 61, time = "21:00", kind = MemoryKind.FACT,
                rawText = "Weekend Packing List\n- Rain shell + merino midlayer\n- USB-C 100 W charger + Pixel cable\n- Earplugs, passport, NS card",
                spaceCode = "TRAVEL",
                tags = listOf("#paklijst", "#reizen", "#weekend")
            ),
            DemoEntry(
                daysAgo = 66, time = "10:15", kind = MemoryKind.FACT,
                rawText = "Office locker #17 — badge + keypad code stored in password manager",
                spaceCode = "WORK",
                tags = listOf("#kantoor", "#kluisje"),
                placeName = "Office"
            ),
            DemoEntry(
                daysAgo = 72, time = "14:40", kind = MemoryKind.IMAGE,
                rawText = "Spare M4 and M5 stainless bolts sorted in workshop tray",
                spaceCode = "HOME", mediaType = MediaType.PHOTO, mediaArt = ArtStyle.HARDWARE_SCREWS,
                summary = "Compartmentalized organizer box of stainless steel hex bolts and washers.",
                tags = listOf("#gereedschap", "#klus", "#thuis"),
                placeName = "Home"
            ),
            DemoEntry(
                daysAgo = 79, time = "11:50", kind = MemoryKind.IMAGE,
                rawText = "Annual boiler service and pressure top-up",
                spaceCode = "FINANCE", mediaType = MediaType.RECEIPT, mediaArt = ArtStyle.RECEIPT_PAPER,
                receiptFacts = "Installatiebedrijf Kok · € 115,00 · ${today.minusDays(79)}",
                summary = "Heating installer receipt for the yearly boiler service.",
                ocrText = "INSTALLATIEBEDRIJF KOK\nONDERHOUD CV-KETEL\nTOTAAL € 115,00",
                tags = listOf("#bon", "#cv-ketel", "#onderhoud"),
                placeName = "Home"
            )
        )
    }

    /**
     * Renders clean, tasteful editorial procedural JPEGs (640×480 px) completely offline so demo thumbnails
     * and inspector heroes look genuinely photographic/architectural instead of flat colour blocks.
     */
    private fun writeProceduralPhoto(dest: File, style: ArtStyle, seed: Int) {
        val w = 640
        val h = 480
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        when (style) {
            ArtStyle.DIAL -> {
                p.shader = RadialGradient(w * 0.45f, h * 0.45f, w * 0.7f, Color.rgb(122, 118, 110), Color.rgb(34, 32, 30), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.shader = null
                p.color = Color.rgb(72, 62, 50)
                c.drawCircle(w * 0.5f, h * 0.52f, 150f, p)
                p.color = Color.rgb(168, 160, 146)
                p.style = Paint.Style.STROKE
                p.strokeWidth = 10f
                for (i in 0 until 12) {
                    val a = i * 30.0 * Math.PI / 180.0
                    c.drawLine(w * 0.5f + cos(a).toFloat() * 55f, h * 0.52f + sin(a).toFloat() * 55f, w * 0.5f + cos(a).toFloat() * 240f, h * 0.52f + sin(a).toFloat() * 240f, p)
                }
                p.style = Paint.Style.FILL
                p.color = Color.rgb(112, 92, 68)
                c.drawCircle(w * 0.5f, h * 0.52f, 92f, p)
                p.color = Color.rgb(42, 38, 34)
                c.drawCircle(w * 0.5f, h * 0.52f, 44f, p)
            }
            ArtStyle.ESPRESSO -> {
                p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.rgb(88, 62, 44), Color.rgb(38, 26, 19), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.shader = null
                p.color = Color.rgb(228, 224, 214)
                c.drawCircle(w * 0.5f, h * 0.52f, 148f, p)
                p.shader = RadialGradient(w * 0.48f, h * 0.48f, 120f, Color.rgb(186, 114, 52), Color.rgb(64, 32, 16), Shader.TileMode.CLAMP)
                c.drawCircle(w * 0.5f, h * 0.52f, 118f, p)
            }
            ArtStyle.FOREST_TRAIL -> {
                p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), Color.rgb(198, 178, 138), Color.rgb(44, 58, 42), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.shader = null
                for (i in 0 until 10) {
                    p.color = Color.rgb(34 + i * 3, 46 + i * 2, 32)
                    val x = 35f + i * 62f
                    c.drawRect(x, 40f + (i % 3) * 20f, x + 18f, h.toFloat(), p)
                }
                p.color = Color.rgb(148, 116, 78)
                c.drawOval(RectF(w * 0.25f, h * 0.62f, w * 0.78f, h * 1.15f), p)
            }
            ArtStyle.RAMEN -> {
                p.color = Color.rgb(54, 46, 38)
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = Color.rgb(30, 32, 36)
                c.drawCircle(w * 0.5f, h * 0.5f, 188f, p)
                p.shader = RadialGradient(w * 0.5f, h * 0.5f, 165f, Color.rgb(196, 126, 54), Color.rgb(112, 62, 24), Shader.TileMode.CLAMP)
                c.drawCircle(w * 0.5f, h * 0.5f, 165f, p)
                p.shader = null
                p.color = Color.rgb(245, 240, 224)
                c.drawOval(RectF(w * 0.54f, h * 0.28f, w * 0.74f, h * 0.52f), p)
                p.color = Color.rgb(232, 138, 28)
                c.drawCircle(w * 0.64f, h * 0.40f, 34f, p)
                p.color = Color.rgb(66, 128, 62)
                for (i in 0 until 14) {
                    c.drawCircle(w * 0.34f + (i * 19 % 110), h * 0.46f + (i * 23 % 90), 8f, p)
                }
            }
            ArtStyle.VINYL -> {
                p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.rgb(192, 188, 178), Color.rgb(132, 128, 120), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.shader = null
                p.color = Color.rgb(24, 25, 28)
                c.drawCircle(w * 0.46f, h * 0.52f, 182f, p)
                p.style = Paint.Style.STROKE
                p.color = Color.argb(45, 255, 255, 255)
                p.strokeWidth = 2f
                for (r in 85..170 step 14) c.drawCircle(w * 0.46f, h * 0.52f, r.toFloat(), p)
                p.style = Paint.Style.FILL
                p.color = Color.rgb(236, 92, 42)
                c.drawCircle(w * 0.46f, h * 0.52f, 58f, p)
                p.color = Color.rgb(220, 218, 212)
                c.drawCircle(w * 0.46f, h * 0.52f, 10f, p)
            }
            ArtStyle.PLANT -> {
                p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.rgb(214, 188, 152), Color.rgb(164, 132, 92), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.shader = null
                p.color = Color.rgb(186, 106, 62)
                c.drawCircle(w * 0.5f, h * 0.62f, 108f, p)
                p.color = Color.rgb(66, 52, 40)
                c.drawCircle(w * 0.5f, h * 0.60f, 84f, p)
                p.color = Color.rgb(62, 118, 66)
                c.drawOval(RectF(w * 0.34f, h * 0.18f, w * 0.54f, h * 0.48f), p)
                p.color = Color.rgb(84, 142, 78)
                c.drawOval(RectF(w * 0.48f, h * 0.24f, w * 0.70f, h * 0.54f), p)
            }
            ArtStyle.BOARD_GAME, ArtStyle.WORKBENCH, ArtStyle.DESK_SETUP -> {
                p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.rgb(46, 48, 54), Color.rgb(24, 26, 30), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.shader = null
                p.color = Color.rgb(206, 204, 196)
                c.drawRoundRect(RectF(72f, 110f, w - 72f, h - 110f), 18f, 18f, p)
                p.color = Color.rgb(16, 18, 20)
                c.drawRoundRect(RectF(108f, 146f, 270f, 232f), 8f, 8f, p)
                val knobColors = listOf(Color.rgb(52, 96, 188), Color.rgb(184, 142, 76), Color.rgb(138, 140, 146), Color.rgb(244, 92, 36))
                knobColors.forEachIndexed { i, kc ->
                    p.color = kc
                    c.drawCircle(320f + i * 68f, 190f, 22f, p)
                }
                p.color = Color.rgb(184, 182, 174)
                for (i in 0 until 8) {
                    c.drawRoundRect(RectF(108f + i * 54f, 268f, 152f + i * 54f, 342f), 10f, 10f, p)
                }
            }
            ArtStyle.CANAL, ArtStyle.SUNSET_PIER -> {
                val top = if (style == ArtStyle.SUNSET_PIER) Color.rgb(238, 128, 62) else Color.rgb(46, 62, 88)
                val bot = if (style == ArtStyle.SUNSET_PIER) Color.rgb(44, 52, 76) else Color.rgb(20, 26, 38)
                p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), top, bot, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.shader = null
                p.color = Color.rgb(252, 214, 136)
                c.drawCircle(w * 0.52f, h * 0.42f, 44f, p)
                p.color = Color.rgb(24, 28, 36)
                c.drawRect(0f, h * 0.56f, w.toFloat(), h * 0.62f, p)
                p.color = Color.argb(120, 252, 186, 104)
                for (y in (h * 0.65f).toInt() until h step 18) {
                    val half = 90f - (y - h * 0.65f) * 0.35f
                    if (half > 10f) c.drawRect(w * 0.52f - half, y.toFloat(), w * 0.52f + half, y + 6f, p)
                }
            }
            ArtStyle.RECEIPT_PAPER -> {
                p.color = Color.rgb(44, 46, 52)
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = Color.rgb(238, 236, 228)
                c.drawRect(130f, 24f, w - 130f, h - 24f, p)
                p.color = Color.rgb(46, 48, 52)
                for (row in 0 until 10) {
                    val y = 66f + row * 34f
                    val len = if (row % 3 == 0) 290f else 190f + ((row * 37 + seed * 19) % 100)
                    c.drawRect(164f, y, 164f + len.coerceAtMost(310f), y + 8f, p)
                }
            }
            ArtStyle.SCREENSHOT_TRACK, ArtStyle.SCREENSHOT_FLIGHT, ArtStyle.SCREENSHOT_WEATHER -> {
                p.color = Color.rgb(24, 27, 34)
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = Color.rgb(40, 44, 54)
                c.drawRoundRect(RectF(46f, 44f, w - 46f, h - 44f), 16f, 16f, p)
                p.color = when (style) {
                    ArtStyle.SCREENSHOT_FLIGHT -> Color.rgb(74, 152, 245)
                    ArtStyle.SCREENSHOT_TRACK -> Color.rgb(255, 122, 42)
                    else -> Color.rgb(54, 198, 122)
                }
                c.drawRoundRect(RectF(80f, 84f, 240f, 114f), 8f, 8f, p)
                p.color = Color.rgb(186, 190, 200)
                for (i in 0 until 5) {
                    val y = 152f + i * 44f
                    c.drawRoundRect(RectF(80f, y, w - 90f - (i % 3) * 65f, y + 14f), 6f, 6f, p)
                }
            }
            ArtStyle.HARDWARE_SCREWS -> {
                p.color = Color.rgb(66, 68, 72)
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = Color.rgb(42, 44, 48)
                for (r in 0..1) {
                    for (col in 0..2) {
                        val left = 36f + col * 194f
                        val top = 36f + r * 210f
                        c.drawRoundRect(RectF(left, top, left + 176f, top + 190f), 10f, 10f, p)
                        p.color = Color.rgb(188, 192, 198)
                        for (k in 0..4) {
                            c.drawCircle(left + 44f + (k * 27 % 90), top + 52f + (k * 31 % 95), 14f, p)
                        }
                        p.color = Color.rgb(42, 44, 48)
                    }
                }
            }
        }

        dest.outputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
        }
        bmp.recycle()
    }

    private const val MINIMAL_PDF =
        "%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n" +
            "2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj\n" +
            "3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]>>endobj\n" +
            "trailer<</Root 1 0 R>>\n%%EOF\n"
}
