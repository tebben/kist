package io.github.tebben.kist.ui.vault

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.model.GeoBounds
import io.github.tebben.kist.core.model.GeoMath
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.core.model.MapGeo
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.ui.components.CloseGlyph
import io.github.tebben.kist.ui.components.Led
import io.github.tebben.kist.ui.components.MemoryCardView
import io.github.tebben.kist.ui.components.Op1SeamWidth
import io.github.tebben.kist.ui.components.Op1TileCorner
import io.github.tebben.kist.ui.components.op1Palette
import io.github.tebben.kist.ui.components.op1TopCatchlight
import io.github.tebben.kist.ui.components.rememberKistHaptics
import io.github.tebben.kist.ui.map.KistMap
import io.github.tebben.kist.ui.map.KistMapController
import io.github.tebben.kist.ui.map.KistMapStyle
import io.github.tebben.kist.ui.map.MapBase
import io.github.tebben.kist.ui.map.MapContent
import io.github.tebben.kist.ui.map.MapPin
import io.github.tebben.kist.ui.theme.LocalKistColors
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
 * Vault **MAP** view (ADR 0017): flush full-bleed K·01 instrument map filling the available Vault deck.
 * Opens on the phone's current location (unless opened directly from a specific memory), tracks live
 * `lon, lat` center coordinates beneath a hairline reticle, avoids world-level zooms on wide searches,
 * and offers a hardware recenter key whenever panned away from the phone's position.
 */
@Composable
fun VaultMapPane(
    data: VaultMapData,
    knownPlaces: List<KnownPlace>,
    base: MapBase,
    /** Changes when the filters or the search change: the map then frames the new results smartly. */
    fitKey: String,
    onOpenMemory: (MemoryRecord) -> Unit,
    onOpenMedia: (MemoryRecord) -> Unit,
    onShowList: () -> Unit,
    resolveMediaFile: (String?) -> File?,
    modifier: Modifier = Modifier,
    controller: KistMapController = remember { KistMapController() },
    /** Open the map on this memory (from the inspector), then call [onFocusConsumed]. */
    focusMemoryId: Long? = null,
    onFocusConsumed: () -> Unit = {},
    /** Phone's current GPS position (`latitude to longitude`), when location permission is granted. */
    userLocation: Pair<Double, Double>? = null,
    /** Online tiles on: offer saving the visible area for offline use. */
    canSaveArea: Boolean = false,
    saveProgress: Float? = null,
    onSaveArea: () -> Unit = {}
) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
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
            userLocation != null -> 13.5
            knownPlaces.isNotEmpty() || pins.isNotEmpty() -> 12.0
            else -> 6.5
        }
    }

    var cameraCenter by remember { mutableStateOf(defaultCenter) }
    var userHasInteracted by remember { mutableStateOf(false) }
    var centeredOnLiveGps by remember { mutableStateOf(userLocation != null) }

    fun frameSmart(animate: Boolean) {
        val bounds = smartBoundsForPins(pins, reference = cameraCenter) ?: return
        controller.fitBounds(bounds, padPx, animate = animate, minZoom = 6.5, maxZoom = 15.5)
    }

    fun frameAllExplicit(animate: Boolean) {
        MapGeo.boundsOf(pins.map { it.latitude to it.longitude })?.let {
            controller.fitBounds(it, padPx, animate = animate, maxZoom = 15.5)
        }
    }

    // If a fresh GPS fix arrives shortly after opening normally (and no memory/search has claimed the camera),
    // smoothly glide to the phone's position once.
    LaunchedEffect(userLocation) {
        val loc = userLocation ?: return@LaunchedEffect
        if (!centeredOnLiveGps && !userHasInteracted && focusMemoryId == null && !data.isSearching) {
            centeredOnLiveGps = true
            cameraCenter = loc
            controller.moveTo(loc.first, loc.second, 13.5, animate = true)
        }
    }

    // Frame smartly only when the user actually changes search or filters (not on fresh normal open,
    // which opens cleanly on the phone's current location).
    var lastFitKey by remember { mutableStateOf(fitKey) }
    LaunchedEffect(fitKey, pins) {
        if (focusMemoryId == null && fitKey != lastFitKey) {
            lastFitKey = fitKey
            if (pins.isNotEmpty()) {
                userHasInteracted = true
                frameSmart(animate = true)
            }
        }
    }

    LaunchedEffect(focusMemoryId, pins) {
        val id = focusMemoryId ?: return@LaunchedEffect
        val pin = pins.firstOrNull { it.memoryId == id } ?: (data.others + data.records)
            .firstOrNull { it.raw.id == id }?.location?.let { MapPin(id, it.latitude, it.longitude) }
        if (pin != null) {
            userHasInteracted = true
            cameraCenter = pin.latitude to pin.longitude
            controller.moveTo(pin.latitude, pin.longitude, 16.0, animate = false)
            selectedIds = listOf(id)
            lastFitKey = fitKey
        }
        onFocusConsumed()
    }

    val movedAwayFromPhone = userLocation != null &&
        GeoMath.distanceMeters(cameraCenter.first, cameraCenter.second, userLocation.first, userLocation.second) > 120.0

    val byId = remember(data.records, data.others) { (data.records + data.others).associateBy { it.raw.id } }
    val trayRecords = remember(selectedIds, byId) { selectedIds.mapNotNull { byId[it] } }

    Column(
        modifier = modifier.fillMaxSize().background(palette.seam),
        verticalArrangement = Arrangement.spacedBy(Op1SeamWidth)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(Op1TileCorner))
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
                onCameraMove = { lat, lon, _ ->
                    if (GeoMath.distanceMeters(lat, lon, cameraCenter.first, cameraCenter.second) > 25.0) {
                        userHasInteracted = true
                    }
                    cameraCenter = lat to lon
                }
            )

            // Subtle non-interactive center reticle crosshair aligned with the live lon/lat readout below.
            MapCenterReticle(
                color = colors.ink.copy(alpha = 0.55f),
                shadowColor = colors.display.copy(alpha = 0.70f),
                modifier = Modifier.align(Alignment.Center)
            )

            // Top left: what is on the map.
            MapCornerLabel(
                text = buildString {
                    append(if (data.isSearching) "${pins.size} HITS" else "${pins.size} MEM")
                    if (dimPins.isNotEmpty()) append(" · ${dimPins.size} DIM")
                },
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
            )

            // Top right: tactile K·01 map controls (recenter to phone GPS, fit pins, save offline area).
            Column(
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
                horizontalAlignment = Alignment.End
            ) {
                if (userLocation != null && movedAwayFromPhone) {
                    MapKey(
                        label = "◎ LOC",
                        description = "Center on phone location",
                        accent = colors.ledGreen,
                        onClick = {
                            haptics.tick()
                            controller.moveTo(userLocation.first, userLocation.second, 14.5, animate = true)
                        }
                    )
                }
                if (pins.isNotEmpty()) {
                    MapKey(
                        label = "FIT",
                        description = "Show all on the map",
                        onClick = {
                            haptics.tick()
                            frameAllExplicit(animate = true)
                        }
                    )
                }
                if (canSaveArea) {
                    MapKey(
                        label = saveProgress?.let { "${(it * 100).toInt()} %" } ?: "SAVE AREA",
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

            // Bottom left: live center `LON, LAT` hardware coordinate readout (plus `NOT ON MAP` chip if needed).
            Column(
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
                horizontalAlignment = Alignment.Start
            ) {
                if (notOnMap > 0) {
                    MapKey(
                        label = "$notOnMap NOT ON MAP",
                        description = "Show the list",
                        onClick = onShowList
                    )
                }
                MapCornerLabel(
                    text = GeoMath.formatCoordinates(cameraCenter.first, cameraCenter.second)
                )
            }

            Text(
                text = if (base.useTiles) KistMapStyle.ATTRIBUTION else KistMapStyle.BUILT_IN_ATTRIBUTION,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize * 0.72f),
                color = colors.muted,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 6.dp)
            )
            if (pins.isEmpty() && dimPins.isEmpty()) {
                Text(
                    text = if (data.isSearching) "No hits with a location." else "No memories with a location yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.displayInk,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(3.dp))
                        .background(colors.display.copy(alpha = 0.88f))
                        .border(1.dp, palette.oledRim, RoundedCornerShape(3.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        if (trayRecords.isNotEmpty()) {
            MapTray(
                records = trayRecords,
                onClose = { selectedIds = emptyList() },
                onOpenMemory = onOpenMemory,
                onOpenMedia = onOpenMedia,
                resolveMediaFile = resolveMediaFile
            )
        }
    }
}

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

/** Subtle non-interactive hardware reticle crosshair marking the map center for the live `lon, lat` readout. */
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

/** Memories under the tapped key: flush K·01 tray header + uniform Vault slots, tap to open. */
@Composable
private fun MapTray(
    records: List<MemoryRecord>,
    onClose: () -> Unit,
    onOpenMemory: (MemoryRecord) -> Unit,
    onOpenMedia: (MemoryRecord) -> Unit,
    resolveMediaFile: (String?) -> File?
) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    val isLight = palette.tileFlat.luminance() > 0.5f
    val place = records.firstNotNullOfOrNull { r ->
        r.place?.knownPlaceName?.let { "@" + it.uppercase() } ?: r.place?.geocoderLabel ?: r.place?.offlineLabel
    }
    Column(
        modifier = Modifier.fillMaxWidth().background(palette.seam),
        verticalArrangement = Arrangement.spacedBy(Op1SeamWidth)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Op1TileCorner))
                .background(palette.trackBg)
                .op1TopCatchlight(isLight)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Led(color = colors.find)
            Text(
                text = buildString {
                    append(if (records.size == 1) "1 MEM" else "${records.size} MEM")
                    place?.let { append(" · ").append(it.uppercase()) }
                },
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = palette.ink,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .semantics { contentDescription = "Close" }
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center
            ) { CloseGlyph(color = palette.inkMuted, size = 12.dp) }
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp),
            contentPadding = PaddingValues(0.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            items(records, key = { it.raw.id }) { record ->
                MemoryCardView(
                    record = record,
                    mediaFile = resolveMediaFile(record.raw.mediaRelPath),
                    showTags = true,
                    onClick = { onOpenMemory(record) },
                    onOpenMedia = { onOpenMedia(record) }
                )
            }
        }
    }
}

@Composable
private fun MapCornerLabel(text: String, modifier: Modifier = Modifier) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.5.sp),
        color = colors.displayInk.copy(alpha = 0.90f),
        fontWeight = FontWeight.Medium,
        modifier = modifier
            .clip(RoundedCornerShape(3.dp))
            .background(colors.display.copy(alpha = 0.86f))
            .border(1.dp, palette.oledRim, RoundedCornerShape(3.dp))
            .padding(horizontal = 7.dp, vertical = 4.dp)
    )
}

/** Tactile K·01 hardware pill key floating on the map. */
@Composable
fun MapKey(
    label: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color? = null
) {
    val palette = op1Palette()
    val isLight = palette.tileFlat.luminance() > 0.5f
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, letterSpacing = 0.4.sp),
        fontWeight = FontWeight.Bold,
        color = accent ?: palette.ink,
        modifier = modifier
            .clip(RoundedCornerShape(3.dp))
            .background(palette.tileFlat.copy(alpha = 0.94f))
            .op1TopCatchlight(isLight)
            .border(
                1.dp,
                accent?.copy(alpha = 0.55f) ?: palette.seam.copy(alpha = if (isLight) 0.32f else 0.85f),
                RoundedCornerShape(3.dp)
            )
            .semantics { contentDescription = description }
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp)
    )
}
