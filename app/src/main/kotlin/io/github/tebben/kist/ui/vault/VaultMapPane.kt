package io.github.tebben.kist.ui.vault

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.model.GeoBounds
import io.github.tebben.kist.core.model.GeoMath
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.core.model.MapGeo
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.ui.index.Ix
import io.github.tebben.kist.ui.index.IxMapKey
import io.github.tebben.kist.ui.index.IxMapLabel
import io.github.tebben.kist.ui.index.IxMapNotice
import io.github.tebben.kist.ui.index.IxMapTray
import io.github.tebben.kist.ui.index.LocalIndexColors
import io.github.tebben.kist.ui.components.rememberKistHaptics
import io.github.tebben.kist.ui.map.KistMap
import io.github.tebben.kist.ui.map.KistMapController
import io.github.tebben.kist.ui.map.MapBase
import io.github.tebben.kist.ui.map.MapContent
import io.github.tebben.kist.ui.map.MapPin
import java.io.File

/** What the Vault map is showing; see [VaultMapPane]. */
data class VaultMapData(
    /** Memories matching the Vault filters (and the search, when there is one): clustered pins. */
    val records: List<MemoryRecord> = emptyList(),
    /** While searching: every other located memory, drawn as dim dots for context. */
    val others: List<MemoryRecord> = emptyList(),
    val isSearching: Boolean = false
)

/**
 * The Map page (ADR 0017): a full-bleed map with its keys, labels and tray in the Index look (needs
 * `LocalIndexColors`). Shows the live `lon, lat` of its centre under a hairline reticle, avoids world-level zooms
 * on wide searches, and offers a recentre key whenever panned away from the phone's position.
 *
 * The camera follows the phone's position until something else claims it: the person moves the map by hand, the
 * map opens on a memory, a search frames its results, or Fit all. So a fresher fix that arrives after opening
 * (the usual case: a cached fix first, a live one seconds later) still moves the map, and "My location" hands
 * the camera back to the phone.
 */
@Composable
fun VaultMapPane(
    data: VaultMapData,
    knownPlaces: List<KnownPlace>,
    base: MapBase,
    /** Changes when the filters or the search change: the map then frames the new results smartly. */
    fitKey: String,
    onOpenMemory: (MemoryRecord) -> Unit,
    onShowList: () -> Unit,
    resolveMediaFile: (String?) -> File?,
    modifier: Modifier = Modifier,
    controller: KistMapController = remember { KistMapController() },
    /** Open the map on this memory (from its page), then call [onFocusConsumed]. */
    focusMemoryId: Long? = null,
    onFocusConsumed: () -> Unit = {},
    /** Phone's current GPS position (`latitude to longitude`), when location permission is granted. */
    userLocation: Pair<Double, Double>? = null,
    /** No phone position yet: the "My location" key calls this to ask for the permission or a fresh fix. */
    onFindMe: (() -> Unit)? = null,
    /** Online tiles on: offer saving the visible area for offline use. */
    canSaveArea: Boolean = false,
    saveProgress: Float? = null,
    onSaveArea: () -> Unit = {}
) {
    val ix = LocalIndexColors.current
    val haptics = rememberKistHaptics()
    val located = remember(data.records) { data.records.filter { it.location != null } }
    val notOnMap = data.records.size - located.size
    val pins = remember(located) {
        located.map { MapPin(it.raw.id, it.location!!.latitude, it.location!!.longitude) }
    }
    val dimPins = remember(data.others, located) {
        val shown = located.mapTo(HashSet()) { it.raw.id }
        data.others.filter { it.location != null && it.raw.id !in shown }
            .map { MapPin(it.raw.id, it.location!!.latitude, it.location!!.longitude) }
    }
    var selectedIds by rememberSaveable(fitKey) { mutableStateOf(emptyList<Long>()) }
    val padPx = with(LocalDensity.current) { 56.dp.roundToPx() }

    // Initial center when opening the map normally (never stuck on an old inspected memory):
    // phone location -> first known place -> newest located memory -> Europe fallback.
    val defaultCenter = remember(focusMemoryId) {
        userLocation
            ?: knownPlaces.firstOrNull()?.let { it.latitude to it.longitude }
            ?: pins.firstOrNull()?.let { it.latitude to it.longitude }
            ?: (50.8503 to 4.3517)
    }
    val defaultZoom = remember(focusMemoryId) {
        when {
            userLocation != null -> PHONE_ZOOM
            knownPlaces.isNotEmpty() || pins.isNotEmpty() -> 12.0
            else -> 6.5
        }
    }

    var cameraCenter by remember { mutableStateOf(defaultCenter) }
    // The phone owns the camera until the person, a memory or a search takes it.
    var followPhone by remember { mutableStateOf(focusMemoryId == null) }
    // The camera already sits on a phone fix (so a newer fix keeps the zoom the person is at).
    var onPhone by remember { mutableStateOf(focusMemoryId == null && userLocation != null) }

    fun frameSmart(animate: Boolean) {
        val bounds = smartBoundsForPins(pins, reference = cameraCenter) ?: return
        controller.fitBounds(bounds, padPx, animate = animate, minZoom = 6.5, maxZoom = 15.5)
    }

    fun frameAllExplicit(animate: Boolean) {
        MapGeo.boundsOf(pins.map { it.latitude to it.longitude })?.let {
            controller.fitBounds(it, padPx, animate = animate, maxZoom = 15.5)
        }
    }

    // Every newer phone fix moves the camera while the phone owns it.
    LaunchedEffect(userLocation) {
        val loc = userLocation ?: return@LaunchedEffect
        if (!followPhone || focusMemoryId != null || data.isSearching) return@LaunchedEffect
        val zoom = if (onPhone) controller.zoom() ?: PHONE_ZOOM else PHONE_ZOOM
        onPhone = true
        cameraCenter = loc
        controller.moveTo(loc.first, loc.second, zoom, animate = true)
    }

    // Frame smartly only when the user actually changes search or filters (not on fresh normal open,
    // which opens cleanly on the phone's current location).
    var lastFitKey by remember { mutableStateOf(fitKey) }
    LaunchedEffect(fitKey, pins) {
        if (focusMemoryId == null && fitKey != lastFitKey) {
            lastFitKey = fitKey
            if (pins.isNotEmpty()) {
                followPhone = false
                frameSmart(animate = true)
            }
        }
    }

    LaunchedEffect(focusMemoryId, pins) {
        val id = focusMemoryId ?: return@LaunchedEffect
        val pin = pins.firstOrNull { it.memoryId == id } ?: (data.others + data.records)
            .firstOrNull { it.raw.id == id }?.location?.let { MapPin(id, it.latitude, it.longitude) }
        if (pin != null) {
            followPhone = false
            cameraCenter = pin.latitude to pin.longitude
            controller.moveTo(pin.latitude, pin.longitude, 16.0, animate = false)
            selectedIds = listOf(id)
            lastFitKey = fitKey
        } else if (data.records.isEmpty() && data.others.isEmpty()) {
            // The map data is still loading: keep the focus until the pins are in.
            return@LaunchedEffect
        }
        onFocusConsumed()
    }

    val movedAwayFromPhone = userLocation != null &&
        GeoMath.distanceMeters(cameraCenter.first, cameraCenter.second, userLocation.first, userLocation.second) > 120.0

    val byId = remember(data.records, data.others) { (data.records + data.others).associateBy { it.raw.id } }
    val trayRecords = remember(selectedIds, byId) { selectedIds.mapNotNull { byId[it] } }

    Column(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
        ) {
            KistMap(
                content = MapContent(
                    pins = pins,
                    dimPins = dimPins,
                    selectedIds = selectedIds.toSet(),
                    zones = knownPlaces,
                    userLocation = userLocation
                ),
                base = base,
                controller = controller,
                modifier = Modifier.fillMaxSize(),
                initialCenter = defaultCenter,
                initialZoom = defaultZoom,
                onPinsTapped = { ids -> selectedIds = ids },
                onCameraMove = { lat, lon, _ -> cameraCenter = lat to lon },
                onUserGesture = { followPhone = false }
            )

            // Subtle non-interactive center reticle crosshair aligned with the live lon/lat readout below.
            MapCenterReticle(
                color = ix.ink.copy(alpha = 0.55f),
                shadowColor = ix.bg.copy(alpha = 0.70f),
                modifier = Modifier.align(Alignment.Center)
            )

            // Top left: what is on the map.
            IxMapLabel(
                text = buildString {
                    append(if (data.isSearching) "${pins.size} found" else "${pins.size} on map")
                    if (dimPins.isNotEmpty()) append(" · ${dimPins.size} others")
                },
                modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
            )

            // Top right: the map keys (recentre on the phone, fit all pins, save the area for offline use).
            Column(
                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.End
            ) {
                if (userLocation != null && movedAwayFromPhone) {
                    IxMapKey(
                        label = "My location",
                        description = "Center on phone location",
                        onClick = {
                            haptics.tick()
                            followPhone = true
                            onPhone = true
                            controller.moveTo(userLocation.first, userLocation.second, 14.5, animate = true)
                        }
                    )
                } else if (userLocation == null && onFindMe != null) {
                    IxMapKey(
                        label = "My location",
                        description = "Find the phone's location",
                        onClick = {
                            haptics.tick()
                            followPhone = true
                            onPhone = false
                            onFindMe()
                        }
                    )
                }
                if (pins.isNotEmpty()) {
                    IxMapKey(
                        label = "Fit all",
                        description = "Show all on the map",
                        onClick = {
                            haptics.tick()
                            followPhone = false
                            frameAllExplicit(animate = true)
                        }
                    )
                }
                if (canSaveArea) {
                    IxMapKey(
                        label = saveProgress?.let { "Saving ${(it * 100).toInt()} %" } ?: "Save area",
                        description = "Save this area for offline use",
                        onClick = {
                            if (saveProgress == null) {
                                haptics.keyPress()
                                onSaveArea()
                            }
                        }
                    )
                }
            }

            // Bottom left: the live `lon, lat` of the centre, and the key for what has no place.
            Column(
                modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.Start
            ) {
                if (notOnMap > 0) {
                    IxMapKey(
                        label = "$notOnMap not on map",
                        description = "Show the list",
                        onClick = onShowList
                    )
                }
                val coordinates = GeoMath.formatCoordinates(cameraCenter.first, cameraCenter.second)
                IxMapLabel(coordinates)
            }

            Text(
                text = if (base.useTiles) "© OpenFreeMap · © OpenMapTiles · © OpenStreetMap" else "Natural Earth",
                style = Ix.label.copy(fontSize = 9.sp, letterSpacing = 0.sp),
                color = ix.ink3,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 6.dp)
            )
            if (pins.isEmpty() && dimPins.isEmpty()) {
                IxMapNotice(
                    if (data.isSearching) "Nothing found with a place." else "Nothing saved with a place yet.",
                    Modifier.align(Alignment.Center)
                )
            }
        }

        if (trayRecords.isNotEmpty()) {
            IxMapTray(
                records = trayRecords,
                onClose = { selectedIds = emptyList() },
                onOpenMemory = onOpenMemory,
                resolveMediaFile = resolveMediaFile
            )
        }
    }
}

/** Zoom the map opens at on the phone's position: streets around you. */
private const val PHONE_ZOOM = 13.5

/**
 * Picks smart framing bounds for search results on the map so far-flung global hits don't force an
 * unhelpful world-view zoom. When all hits lie within ~80 km, frames every hit; otherwise frames the
 * densest local cluster (within ~40 km), breaking ties toward [reference].
 */
internal fun smartBoundsForPins(pins: List<MapPin>, reference: Pair<Double, Double>?): GeoBounds? {
    if (pins.isEmpty()) return null
    val allBounds = MapGeo.boundsOf(pins.map { it.latitude to it.longitude }) ?: return null
    val spanMeters = GeoMath.distanceMeters(allBounds.south, allBounds.west, allBounds.north, allBounds.east)
    if (spanMeters <= 80_000.0 || pins.size == 1) return allBounds

    val clusterRadiusM = 40_000.0
    val bestCluster = pins.map { seed ->
        pins.filter { other ->
            GeoMath.distanceMeters(seed.latitude, seed.longitude, other.latitude, other.longitude) <= clusterRadiusM
        }
    }.maxWithOrNull(
        compareBy<List<MapPin>> { it.size }
            .thenBy { cluster ->
                if (reference == null) 0.0
                else {
                    val avgLat = cluster.map { it.latitude }.average()
                    val avgLon = cluster.map { it.longitude }.average()
                    -GeoMath.distanceMeters(reference.first, reference.second, avgLat, avgLon)
                }
            }
    ) ?: pins
    return MapGeo.boundsOf(bestCluster.map { it.latitude to it.longitude }) ?: allBounds
}

/** Subtle non-interactive reticle crosshair marking the map center for the live `lon, lat` readout. */
@Composable
private fun MapCenterReticle(color: Color, shadowColor: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(18.dp)) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val gap = 3.dp.toPx()
        val arm = size.width / 2f
        val bgStroke = 2.dp.toPx()
        val fgStroke = 1.dp.toPx()
        fun drawCross(c: Color, w: Float) {
            drawLine(c, Offset(0f, cy), Offset(cx - gap, cy), strokeWidth = w)
            drawLine(c, Offset(cx + gap, cy), Offset(arm * 2f, cy), strokeWidth = w)
            drawLine(c, Offset(cx, 0f), Offset(cx, cy - gap), strokeWidth = w)
            drawLine(c, Offset(cx, cy + gap), Offset(cx, arm * 2f), strokeWidth = w)
        }
        drawCross(shadowColor, bgStroke)
        drawCross(color, fgStroke)
    }
}
