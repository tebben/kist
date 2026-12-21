package io.github.tebben.kist.ui.index

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.tebben.kist.KistContainer
import io.github.tebben.kist.core.data.MediaStoreManager
import io.github.tebben.kist.core.data.GeocodeWorker
import io.github.tebben.kist.core.data.PlaceResolveWorker
import io.github.tebben.kist.core.engine.PlannedReminder
import io.github.tebben.kist.core.engine.ReminderTiming
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.core.model.GeoMath
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.core.model.PlaceStats
import io.github.tebben.kist.location.DeviceLocator
import io.github.tebben.kist.ui.engine.PlacesUiState
import io.github.tebben.kist.ui.engine.RemindersUiState
import io.github.tebben.kist.ui.engine.SuggestedPlace
import io.github.tebben.kist.ui.engine.timingNote
import io.github.tebben.kist.ui.map.MapBase
import io.github.tebben.kist.ui.map.MapRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the Places group shows and can do. */
@Stable
internal class PlacesBinding(
    val state: PlacesUiState,
    val onSetRecordLocation: (Boolean) -> Unit,
    val onAllowSharedPhotoLocation: () -> Unit,
    val onSetGeocoder: (Boolean) -> Unit,
    val onStartBackfill: () -> Unit,
    val onCancelBackfill: () -> Unit,
    val onAddPlace: (name: String, latitude: Double, longitude: Double, radiusMeters: Int) -> Unit,
    val onUpdatePlace: (id: Long, name: String, latitude: Double, longitude: Double, radiusMeters: Int) -> Unit,
    val onDeletePlace: (id: Long) -> Unit,
    val onSetOnlineTiles: (Boolean) -> Unit,
    val onDeleteSavedAreas: () -> Unit,
    val onRequestMyLocation: ((Pair<Double, Double>?) -> Unit) -> Unit
) {
    val locationOn: Boolean get() = state.recordLocation && state.hasPermission

    /** One line for the settings list. */
    val status: String
        get() = (if (locationOn) "Location on" else "Location off") + " · " +
            countWords(state.knownPlaces.size, "known place")
}

/** Settings, permissions, workers and the repository behind the Places group. */
@Composable
internal fun rememberPlacesBinding(container: KistContainer, onPlacesChanged: () -> Unit): PlacesBinding {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by container.locationSettings.state.collectAsStateWithLifecycle()
    val backfill by remember { GeocodeWorker.backfillProgress(container.appContext) }
        .collectAsStateWithLifecycle(initialValue = GeocodeWorker.Progress(false, 0, 0))
    var hasPermission by remember { mutableStateOf(container.deviceLocator.hasPermission()) }
    var canReadSharedPhotoLocation by remember { mutableStateOf(container.mediaManager.canFindSharedPhotoOriginals()) }
    var reloadKey by remember { mutableIntStateOf(0) }
    // On the switch to allowed (here or in Android's settings): photos saved earlier without GPS get their original's.
    val refreshSharedPhotoAccess = {
        val allowed = container.mediaManager.canFindSharedPhotoOriginals()
        if (allowed && !canReadSharedPhotoLocation) {
            container.appScope.launch {
                val located = container.repository.backfillSharedPhotoLocations()
                container.afterLocated(located)
                withContext(Dispatchers.Main) {
                    if (located.isNotEmpty()) {
                        Toast.makeText(context, countWords(located.size, "photo") + " got a location", Toast.LENGTH_SHORT).show()
                    }
                    reloadKey++
                }
            }
        }
        canReadSharedPhotoLocation = allowed
    }
    val mediaLocationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ -> refreshSharedPhotoAccess() }
    var stats by remember { mutableStateOf(PlaceStats()) }
    var knownPlaces by remember { mutableStateOf<List<KnownPlace>>(emptyList()) }
    var suggestion by remember { mutableStateOf<SuggestedPlace?>(null) }
    var offlineCount by remember { mutableIntStateOf(0) }
    var locatedPoints by remember { mutableStateOf<List<Pair<Double, Double>>>(emptyList()) }
    val mapSettings by container.mapSettings.state.collectAsStateWithLifecycle()
    val offlineAreas by container.offlineAreas.state.collectAsStateWithLifecycle()
    // What to do once the permission prompt answers.
    var afterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }

    LaunchedEffect(reloadKey, backfill.running, backfill.done) {
        stats = container.repository.placeStats()
        knownPlaces = container.repository.listKnownPlaces()
        locatedPoints = container.repository.locatedPoints()
        suggestion = container.repository.suggestKnownPlace()?.let { s ->
            val label = withContext(Dispatchers.IO) { container.offlinePlaceLabel(s.latitude, s.longitude) }
            SuggestedPlace(s.latitude, s.longitude, s.memoryCount, label)
        }
        if (offlineCount == 0) offlineCount = withContext(Dispatchers.IO) { container.offlinePlaceCount() }
    }
    LaunchedEffect(Unit) {
        if (MapRenderer.isAvailable) container.offlineAreas.refresh()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasPermission = container.deviceLocator.hasPermission()
        refreshSharedPhotoAccess()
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

    return PlacesBinding(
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
        onSetRecordLocation = { on ->
            if (on) {
                withPermission { container.locationSettings.setRecordCaptureLocation(true) }
            } else {
                container.locationSettings.setRecordCaptureLocation(false)
            }
        },
        onAllowSharedPhotoLocation = {
            mediaLocationLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_MEDIA_LOCATION, MediaStoreManager.PHOTO_LIBRARY_PERMISSION)
            )
        },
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
        },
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
        }
    )
}

/** The Places group: saving where you are, known places, street names and map tiles. */
@Composable
internal fun PlacesSettings(binding: PlacesBinding) {
    val c = LocalIndexColors.current
    val state = binding.state
    var editing by remember { mutableStateOf<KnownPlaceDraft?>(null) }

    SetBody(Modifier.padding(top = 14.dp)) {
        SetSwitch("Save where you are", on = state.recordLocation, onChange = binding.onSetRecordLocation)
        if (state.recordLocation && !state.hasPermission) {
            SetNote("Android has not given Kist the location permission, so nothing is saved yet.", alert = true)
        }
        SetNote(
            "Saves where you are when you write a note or take a photo in Kist. It stays on this phone. " +
                "Imported photos keep their own GPS tags."
        )
        Column {
            SetFact("With a location", countWords(state.stats.locatedCount, "memory", "memories"))
            SetFact("In known places", countWords(state.stats.inKnownPlaceCount, "memory", "memories"))
        }
        if (!state.canReadSharedPhotoLocation) {
            SetNote(
                "Google Photos, Files and chat apps often share a copy without its GPS. Allow it and Kist reads the " +
                    "location from the original on this phone, only for photos you share. Photos only in the cloud " +
                    "stay without one."
            )
            IxKey("Allow photo locations", binding.onAllowSharedPhotoLocation, Modifier.fillMaxWidth())
        }

        SetSubhead("Known places", countWords(state.knownPlaces.size, "place"))
        SetNote(
            "Memories inside a known place show its name, are never looked up for a street name, and stay out of " +
                "search so Home does not fill every result. You can filter on them."
        )
        if (state.knownPlaces.isNotEmpty()) {
            Column {
                state.knownPlaces.forEach { place ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        IxIcon(IxGlyph.PIN, c.ink, 18.dp)
                        Text(place.name, style = Ix.title, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        IxLabel("within " + GeoMath.formatDistance(place.radiusMeters.toDouble()))
                        IxKey(
                            "Edit",
                            { editing = KnownPlaceDraft(place.id, place.name, place.latitude, place.longitude, place.radiusMeters) },
                            height = 36.dp,
                            description = "Edit ${place.name}"
                        )
                    }
                    IxRule(thick = 1.dp, color = c.hair)
                }
            }
        }
        state.suggestion?.let { suggestion ->
            val first = state.knownPlaces.isEmpty()
            SetNote("${countWords(suggestion.memoryCount, "memory", "memories")} near ${suggestion.label ?: "one spot"}.")
            IxKey(
                if (first) "Save that spot as Home" else "Save that spot as a place",
                {
                    editing = newPlaceStart(suggestion, state.knownPlaces, state.locatedPoints)
                        .copy(name = if (first) "Home" else "")
                },
                Modifier.fillMaxWidth()
            )
        }
        IxKey(
            "Add a place on the map",
            { editing = newPlaceStart(null, state.knownPlaces, state.locatedPoints) },
            Modifier.fillMaxWidth(),
            icon = IxGlyph.PLUS
        )

        SetSubhead(
            "Street names",
            when {
                !state.geocoderAvailable -> "Not on this phone"
                state.geocoderEnabled -> "Android geocoder"
                else -> "Towns only"
            }
        )
        SetSwitch(
            "Look up street names",
            on = state.geocoderEnabled,
            onChange = binding.onSetGeocoder,
            canTurnOn = state.geocoderAvailable
        )
        SetNote(
            "Town names come from a list built into Kist and never leave the phone. Street names use Android's " +
                "geocoder, which sends only the coordinates (two numbers) to its provider, Google on most phones. " +
                "Never your notes, photos, text or files, and never anything inside a known place."
        )
        if (state.geocoderEnabled && state.geocoderAvailable) {
            val todo = state.stats.geocodableCount
            SetNote(
                when {
                    state.backfillRunning && state.backfillTotal > 0 ->
                        "Naming ${state.backfillDone} of ${state.backfillTotal}, one every 1,5 s."
                    state.backfillRunning -> "Waiting for a network connection…"
                    todo == 0 -> "Every memory with a location has a name."
                    else -> "${countWords(todo, "memory", "memories")} can still get a street name."
                },
                alert = state.backfillRunning
            )
            if (state.backfillRunning) {
                if (state.backfillTotal > 0) SetProgress(state.backfillDone.toFloat() / state.backfillTotal)
                IxKey("Stop", binding.onCancelBackfill, Modifier.fillMaxWidth(), icon = IxGlyph.STOP)
            } else if (todo > 0) {
                IxKey("Name $todo now", binding.onStartBackfill, Modifier.fillMaxWidth())
            }
        }
        IxLabel(
            "Offline towns · ${"%,d".format(state.offlinePlaceCount).replace(',', ' ')} places · GeoNames CC BY 4.0",
            maxLines = 2
        )

        SetSubhead("Map", if (state.onlineTiles) "OpenFreeMap" else "Built-in")
        SetSwitch("Street maps from the internet", on = state.onlineTiles, onChange = binding.onSetOnlineTiles)
        SetNote(
            "Off: maps show coastlines and borders built into Kist, plus areas you saved. On: street maps come from " +
                "OpenFreeMap (OpenStreetMap data, no account). It then sees which area you look at, never your " +
                "memories or pins. Save an area from the map to use it offline."
        )
        SetFact(
            "Saved areas",
            if (state.savedAreaCount == 0) "None" else "${state.savedAreaCount} · ${EuropeanFormat.formatBytes(state.savedAreaBytes)}"
        )
        if (state.savedAreaCount > 0) {
            IxKey("Delete saved areas", binding.onDeleteSavedAreas, Modifier.fillMaxWidth(), icon = IxGlyph.TRASH)
        }
    }

    editing?.let { draft ->
        KnownPlaceEditor(
            draft = draft,
            otherPlaces = state.knownPlaces.filter { it.id != draft.id },
            locatedPoints = state.locatedPoints,
            base = MapBase(useTiles = state.onlineTiles || state.savedAreaCount > 0, online = state.onlineTiles),
            onSave = { name, lat, lon, radius ->
                editing = null
                val id = draft.id
                if (id == null) binding.onAddPlace(name, lat, lon, radius) else binding.onUpdatePlace(id, name, lat, lon, radius)
            },
            onDelete = draft.id?.let { id ->
                {
                    editing = null
                    binding.onDeletePlace(id)
                }
            },
            onDismiss = { editing = null },
            onRequestMyLocation = binding.onRequestMyLocation
        )
    }
}

/** What the Reminders group shows and can do. */
@Stable
internal class RemindersBinding(
    val state: RemindersUiState,
    val onSetEnabled: (Boolean) -> Unit,
    val onSetTiming: (ReminderTiming) -> Unit,
    val onOpenNotificationSettings: () -> Unit,
    val onAllowExactTiming: () -> Unit,
    val onUnmuteAll: () -> Unit
) {
    /** One line for the settings list. */
    val status: String
        get() = when {
            !state.enabled -> "Off"
            !state.canNotify -> "Blocked by Android"
            else -> state.upcoming.firstOrNull()?.let { "Next on ${dayMonthYear(it.at.toLocalDate())}" } ?: "On, nothing coming up"
        }

    val blocked: Boolean get() = state.enabled && !state.canNotify
}

/** Settings, the notification permission and the scheduler behind the Reminders group. */
@Composable
internal fun rememberRemindersBinding(container: KistContainer): RemindersBinding {
    val context = LocalContext.current
    val scheduler = container.reminderScheduler
    val settings by scheduler.settings.state.collectAsStateWithLifecycle()
    val vaultVersion by container.repository.changes.collectAsStateWithLifecycle()
    var canNotify by remember { mutableStateOf(scheduler.canPostNotifications()) }
    var exact by remember { mutableStateOf(scheduler.canScheduleExact()) }
    var upcoming by remember { mutableStateOf<List<PlannedReminder>>(emptyList()) }
    var resumeKey by remember { mutableIntStateOf(0) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        canNotify = scheduler.canPostNotifications()
        exact = scheduler.canScheduleExact()
        resumeKey++
    }
    LaunchedEffect(settings, vaultVersion, resumeKey) {
        upcoming = if (settings.enabled) withContext(Dispatchers.IO) { scheduler.upcoming() } else emptyList()
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        canNotify = granted && scheduler.canPostNotifications()
        // On even when refused: the group then says Android blocks it, with a way to settings.
        scheduler.settings.setEnabled(true, KistClock.now())
    }

    return RemindersBinding(
        state = RemindersUiState(
            enabled = settings.enabled,
            timing = settings.timing,
            upcoming = upcoming,
            mutedCount = settings.muted.size,
            canNotify = canNotify,
            exactTiming = exact
        ),
        onSetEnabled = { on ->
            if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !scheduler.canPostNotifications()) {
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                scheduler.settings.setEnabled(on, KistClock.now())
            }
        },
        onSetTiming = scheduler.settings::setTiming,
        onOpenNotificationSettings = {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                )
            }
        },
        onAllowExactTiming = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
                    )
                }
            }
        },
        onUnmuteAll = { settings.muted.forEach { scheduler.settings.setMuted(it, false) } }
    )
}

/** The Reminders group: on or off, when they fire, what comes next, and silenced memories. */
@Composable
internal fun RemindersSettings(binding: RemindersBinding) {
    val c = LocalIndexColors.current
    val state = binding.state
    SetBody(Modifier.padding(top = 14.dp)) {
        SetSwitch("Reminders", on = state.enabled, onChange = binding.onSetEnabled)
        SetNote(
            "Notifies you of events, tickets and due dates found in your memories. Planned on this phone, and they " +
                "follow the dates you correct."
        )
        if (binding.blocked) {
            SetNote("Android blocks notifications from Kist. Allow them to get reminders.", alert = true)
            IxKey("Open notification settings", binding.onOpenNotificationSettings, Modifier.fillMaxWidth(), style = IxKeyStyle.PRIMARY)
        }

        SetLabel("When")
        SetChoice(
            options = listOf(
                ReminderTiming.ON_THE_DAY to "On the day",
                ReminderTiming.EVENING_AND_DAY to "Evening + day",
                ReminderTiming.EVENING_BEFORE to "Evening before"
            ),
            selected = state.timing,
            onSelect = binding.onSetTiming,
            enabled = state.enabled
        )
        SetNote(timingNote(state.timing))

        if (state.enabled) {
            SetSubhead("Coming up", countWords(state.upcoming.size, "reminder"))
            if (state.upcoming.isEmpty()) {
                SetNote("Nothing coming up. Reminders appear here as soon as a memory names a date.")
            } else {
                Column {
                    state.upcoming.forEach { reminder ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(dayMonthYearTime(reminder.at), style = Ix.mono, color = c.ink)
                            Text(reminder.title, style = Ix.body, color = c.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IxRule(thick = 1.dp, color = c.hair)
                    }
                }
            }
            if (state.mutedCount > 0) {
                SetNote("${countWords(state.mutedCount, "memory", "memories")} silenced.")
                IxKey("Remind me of those again", binding.onUnmuteAll, Modifier.fillMaxWidth(), icon = IxGlyph.BELL)
            }
            if (!state.exactTiming) {
                SetNote("Android may deliver a reminder a few minutes late. Allow alarms for on-the-minute timing.")
                IxKey("Allow exact timing", binding.onAllowExactTiming, Modifier.fillMaxWidth())
            }
        }
        SetNote("\"Stop reminding\" on a notification silences that memory.")
    }
}
