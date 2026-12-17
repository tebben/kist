package io.github.tebben.kist.ui.engine

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.tebben.kist.KistContainer
import io.github.tebben.kist.core.data.GeocodeWorker
import io.github.tebben.kist.core.data.PlaceResolveWorker
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.core.model.PlaceStats
import io.github.tebben.kist.location.DeviceLocator
import io.github.tebben.kist.ui.map.MapRenderer
import io.github.tebben.kist.ui.theme.LocalKistColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Local Engine **09 Places**: wires [PlacesCard] to settings, permission, workers and the repository. */
@Composable
fun PlacesSection(container: KistContainer, onPlacesChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LocalKistColors.current
    val settings by container.locationSettings.state.collectAsStateWithLifecycle()
    val backfill by remember { GeocodeWorker.backfillProgress(container.appContext) }
        .collectAsStateWithLifecycle(initialValue = GeocodeWorker.Progress(false, 0, 0))
    var hasPermission by remember { mutableStateOf(container.deviceLocator.hasPermission()) }
    var canReadSharedPhotoLocation by remember { mutableStateOf(container.mediaManager.canReadMediaLocation()) }
    val mediaLocationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        canReadSharedPhotoLocation = granted
    }
    var stats by remember { mutableStateOf(PlaceStats()) }
    var knownPlaces by remember { mutableStateOf<List<KnownPlace>>(emptyList()) }
    var suggestion by remember { mutableStateOf<SuggestedPlace?>(null) }
    var offlineCount by remember { mutableIntStateOf(0) }
    var locatedPoints by remember { mutableStateOf<List<Pair<Double, Double>>>(emptyList()) }
    val mapSettings by container.mapSettings.state.collectAsStateWithLifecycle()
    val offlineAreas by container.offlineAreas.state.collectAsStateWithLifecycle()
    var reloadKey by remember { mutableIntStateOf(0) }
    // What to do once the permission prompt answers.
    var afterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }

    suspend fun reload() {
        stats = container.repository.placeStats()
        knownPlaces = container.repository.listKnownPlaces()
        locatedPoints = container.repository.locatedPoints()
        suggestion = container.repository.suggestKnownPlace()?.let { s ->
            val label = withContext(Dispatchers.IO) { container.offlinePlaceLabel(s.latitude, s.longitude) }
            SuggestedPlace(s.latitude, s.longitude, s.memoryCount, label)
        }
    }

    LaunchedEffect(reloadKey, backfill.running, backfill.done) {
        reload()
        if (offlineCount == 0) offlineCount = withContext(Dispatchers.IO) { container.offlinePlaceCount() }
    }
    LaunchedEffect(Unit) {
        if (MapRenderer.isAvailable) container.offlineAreas.refresh()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasPermission = container.deviceLocator.hasPermission()
        canReadSharedPhotoLocation = container.mediaManager.canReadMediaLocation()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasPermission = result.values.any { it }
        val next = afterPermission
        afterPermission = null
        if (hasPermission) next?.invoke()
    }

    fun withPermission(action: () -> Unit) {
        if (container.deviceLocator.hasPermission()) {
            action()
        } else {
            afterPermission = action
            permissionLauncher.launch(DeviceLocator.PERMISSIONS)
        }
    }

    /** Known places changed: re-zone every located memory in the background, then refresh. */
    fun rezone() {
        PlaceResolveWorker.enqueue(container.appContext, recheckKnownPlaces = true)
        scope.launch {
            // Re-zoning is local and quick for the counts; the re-embed of changed memories continues after.
            delay(600)
            reloadKey++
            onPlacesChanged()
        }
    }

    EngineSection(
        number = "09",
        title = "PLACES",
        led = if (settings.recordCaptureLocation && hasPermission) colors.ledGreen else colors.muted,
        value = (if (settings.recordCaptureLocation && hasPermission) "GPS ON" else "GPS OFF") +
            " · ${knownPlaces.size} KNOWN"
    ) {
        PlacesCard(
            state = PlacesUiState(
                recordLocation = settings.recordCaptureLocation,
                hasPermission = hasPermission,
                canReadSharedPhotoLocation = canReadSharedPhotoLocation,
                geocoderEnabled = settings.geocoderEnabled,
                geocoderAvailable = container.geocoder.isAvailable,
                stats = stats,
                backfillRunning = backfill.running,
                backfillDone = backfill.done,
                backfillTotal = backfill.total,
                knownPlaces = knownPlaces,
                suggestion = suggestion,
                offlinePlaceCount = offlineCount,
                onlineTiles = mapSettings.onlineTiles,
                savedAreaCount = offlineAreas.areaCount,
                savedAreaBytes = offlineAreas.bytes,
                locatedPoints = locatedPoints
            ),
            onSetOnlineTiles = { container.mapSettings.setOnlineTiles(it) },
            onDeleteSavedAreas = { container.offlineAreas.deleteAll() },
            onRequestMyLocation = { done ->
                withPermission {
                    scope.launch {
                        val fix = container.deviceLocator.currentLocation()
                        if (fix == null) Toast.makeText(context, "No location fix. Is location on?", Toast.LENGTH_SHORT).show()
                        done(fix?.let { it.latitude to it.longitude })
                    }
                }
            },
            onSetRecordLocation = { on ->
                if (on) {
                    withPermission { container.locationSettings.setRecordCaptureLocation(true) }
                } else {
                    container.locationSettings.setRecordCaptureLocation(false)
                }
            },
            onAllowSharedPhotoLocation = { mediaLocationLauncher.launch(Manifest.permission.ACCESS_MEDIA_LOCATION) },
            onSetGeocoder = { on ->
                container.locationSettings.setGeocoderEnabled(on)
                if (!on) GeocodeWorker.cancelBackfill(container.appContext)
            },
            onStartBackfill = { GeocodeWorker.enqueueBackfill(container.appContext) },
            onCancelBackfill = { GeocodeWorker.cancelBackfill(container.appContext) },
            onAddPlace = { name, lat, lon, radius ->
                scope.launch {
                    container.repository.addKnownPlace(name, lat, lon, radius)
                    rezone()
                }
            },
            onUpdatePlace = { id, name, lat, lon, radius ->
                scope.launch {
                    container.repository.updateKnownPlace(id, name, radius, lat, lon)
                    rezone()
                }
            },
            onDeletePlace = { id ->
                scope.launch {
                    container.repository.deleteKnownPlace(id)
                    rezone()
                }
            }
        )
    }
}
