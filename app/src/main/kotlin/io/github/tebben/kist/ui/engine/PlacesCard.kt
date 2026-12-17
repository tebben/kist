package io.github.tebben.kist.ui.engine

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.model.GeoMath
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.core.model.PlaceStats
import io.github.tebben.kist.ui.map.MapBase
import io.github.tebben.kist.ui.components.FieldNote
import io.github.tebben.kist.ui.components.FieldDialogActions
import io.github.tebben.kist.ui.components.FieldLabel
import io.github.tebben.kist.ui.components.FieldTextAction
import io.github.tebben.kist.ui.components.FieldTextInput
import io.github.tebben.kist.ui.components.KeyCap
import io.github.tebben.kist.ui.components.Led
import io.github.tebben.kist.ui.theme.LocalKistColors

/** Everything Local Engine's **Places** card shows (ADR 0013). */
data class PlacesUiState(
    val recordLocation: Boolean = false,
    val hasPermission: Boolean = false,
    /** ACCESS_MEDIA_LOCATION: keep GPS of photos other apps share. */
    val canReadSharedPhotoLocation: Boolean = true,
    val geocoderEnabled: Boolean = false,
    val geocoderAvailable: Boolean = true,
    val stats: PlaceStats = PlaceStats(),
    val backfillRunning: Boolean = false,
    val backfillDone: Int = 0,
    val backfillTotal: Int = 0,
    val knownPlaces: List<KnownPlace> = emptyList(),
    /** "Most memories are here" cluster with its offline town name, offered as Home. */
    val suggestion: SuggestedPlace? = null,
    val offlinePlaceCount: Int = 0,
    /** Map tiles (ADR 0017): OpenFreeMap online, off by default. */
    val onlineTiles: Boolean = false,
    val savedAreaCount: Int = 0,
    val savedAreaBytes: Long = 0,
    /** Every capture location, for the dots on the known-place map. */
    val locatedPoints: List<Pair<Double, Double>> = emptyList()
)

data class SuggestedPlace(val latitude: Double, val longitude: Double, val memoryCount: Int, val label: String?)

/**
 * Local Engine **Places**: record location, how places get their names (offline towns, opt-in Android Geocoder
 * with a slow backfill), and known places such as Home and Work that stay out of search.
 */
@Composable
fun PlacesCard(
    state: PlacesUiState,
    onSetRecordLocation: (Boolean) -> Unit,
    onSetGeocoder: (Boolean) -> Unit,
    onAllowSharedPhotoLocation: () -> Unit = {},
    onStartBackfill: () -> Unit,
    onCancelBackfill: () -> Unit,
    onAddPlace: (name: String, latitude: Double, longitude: Double, radiusMeters: Int) -> Unit,
    onUpdatePlace: (id: Long, name: String, latitude: Double, longitude: Double, radiusMeters: Int) -> Unit,
    onDeletePlace: (id: Long) -> Unit,
    modifier: Modifier = Modifier,
    onSetOnlineTiles: (Boolean) -> Unit = {},
    onDeleteSavedAreas: () -> Unit = {},
    /** Asks for the phone's position (permission first); the callback gets `null` without a fix. */
    onRequestMyLocation: ((Pair<Double, Double>?) -> Unit) -> Unit = { it(null) }
) {
    val colors = LocalKistColors.current
    var editing by remember { mutableStateOf<KnownPlaceDraft?>(null) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Record location
        CardTitle(
            title = "RECORD LOCATION",
            status = when {
                !state.recordLocation -> "OFF"
                !state.hasPermission -> "NO PERMISSION"
                else -> "ON"
            },
            ledOn = state.recordLocation && state.hasPermission
        )
        Body("Saves where you are when you save a note or take a photo in Kist. It stays on this phone. Imported photos keep their own GPS tags.")
        OnOffKeys(selected = state.recordLocation, onSelect = onSetRecordLocation)
        Text(
            "%d LOCATED · %d IN KNOWN PLACES".format(state.stats.locatedCount, state.stats.inKnownPlaceCount),
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted
        )
        if (!state.canReadSharedPhotoLocation) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Android hides GPS in photos that apps like Files or Gallery share with Kist, until you allow it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                    modifier = Modifier.weight(1f)
                )
                FieldTextAction(label = "ALLOW", onClick = onAllowSharedPhotoLocation, color = colors.signal)
            }
        }

        HorizontalDivider(thickness = 1.dp, color = colors.border)

        // Place names
        CardTitle(
            title = "STREET NAMES",
            status = when {
                !state.geocoderAvailable -> "NOT ON THIS PHONE"
                state.geocoderEnabled -> "ANDROID GEOCODER"
                else -> "OFF · TOWNS ONLY"
            },
            ledOn = state.geocoderEnabled && state.geocoderAvailable
        )
        Body(
            "Town names come from a list built into Kist and never leave the phone. Street names use Android's " +
                "geocoder, which sends only the coordinates (two numbers) to its provider, Google on most phones. " +
                "Never your notes, photos, text or files, and never anything inside a known place."
        )
        OnOffKeys(
            selected = state.geocoderEnabled,
            onSelect = onSetGeocoder,
            onEnabled = state.geocoderAvailable
        )
        if (state.geocoderEnabled && state.geocoderAvailable) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = when {
                        state.backfillRunning && state.backfillTotal > 0 ->
                            "NAMING ${state.backfillDone} / ${state.backfillTotal} · 1 PER 1,5 S"
                        state.backfillRunning -> "WAITING FOR NETWORK…"
                        state.stats.geocodableCount == 0 -> "ALL LOCATED MEMORIES NAMED"
                        else -> "${state.stats.geocodableCount} CAN BE GEOCODED"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state.backfillRunning) colors.signal else colors.ink,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (state.backfillRunning) {
                    FieldTextAction(label = "STOP", onClick = onCancelBackfill, color = colors.signal)
                } else {
                    KeyCap(
                        color = colors.signal,
                        armed = false,
                        onClick = onStartBackfill,
                        enabled = state.stats.geocodableCount > 0,
                        modifier = Modifier.height(38.dp).widthIn(min = 112.dp),
                        showLed = false
                    ) { ink ->
                        Text("NAME ${state.stats.geocodableCount}", style = MaterialTheme.typography.labelSmall, color = ink, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Text(
            "OFFLINE TOWNS · %,d PLACES · GEONAMES CC BY 4.0".format(state.offlinePlaceCount).replace(',', ' '),
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted
        )

        HorizontalDivider(thickness = 1.dp, color = colors.border)

        // Known places
        CardTitle(title = "KNOWN PLACES", status = "${state.knownPlaces.size}", ledOn = state.knownPlaces.isNotEmpty())
        Body("Memories inside a known place show its name, are never geocoded, and stay out of search so Home doesn't fill every result. Filter on them in Vault.")
        state.knownPlaces.forEach { place ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .border(1.dp, colors.border, RoundedCornerShape(6.dp))
                    .padding(start = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Led(color = colors.ledGreen)
                Text(
                    place.name.uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.ink,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "± " + GeoMath.formatDistance(place.radiusMeters.toDouble()),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
                FieldTextAction(
                    label = "EDIT",
                    onClick = {
                        editing = KnownPlaceDraft(place.id, place.name, place.latitude, place.longitude, place.radiusMeters)
                    }
                )
            }
        }
        state.suggestion?.let { suggestion ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${suggestion.memoryCount} MEMORIES NEAR ${suggestion.label?.uppercase() ?: "ONE SPOT"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.ink,
                    modifier = Modifier.weight(1f)
                )
                FieldTextAction(
                    label = if (state.knownPlaces.isEmpty()) "SAVE AS HOME" else "SAVE AS PLACE",
                    onClick = {
                        editing = newPlaceStart(suggestion, state.knownPlaces, state.locatedPoints)
                            .copy(name = if (state.knownPlaces.isEmpty()) "Home" else "")
                    },
                    color = colors.signal
                )
            }
        }
        KeyCap(
            color = colors.signal,
            armed = false,
            onClick = { editing = newPlaceStart(null, state.knownPlaces, state.locatedPoints) },
            modifier = Modifier.fillMaxWidth().height(40.dp),
            showLed = false
        ) { ink ->
            Text("+ ADD PLACE ON MAP", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
        }

        HorizontalDivider(thickness = 1.dp, color = colors.border)

        // Map tiles (ADR 0017)
        CardTitle(
            title = "MAP TILES",
            status = if (state.onlineTiles) "OPENFREEMAP" else "OFF · BUILT-IN",
            ledOn = state.onlineTiles
        )
        Body(
            "Off: maps show coastlines and borders built into Kist, plus areas you saved. On: street maps come from " +
                "OpenFreeMap (OpenStreetMap data, no account). It then sees which area you look at, never your " +
                "memories or pins. Save an area from the Vault map to use it offline."
        )
        OnOffKeys(selected = state.onlineTiles, onSelect = onSetOnlineTiles)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = if (state.savedAreaCount == 0) {
                    "NO SAVED AREAS"
                } else {
                    "${state.savedAreaCount} SAVED ${if (state.savedAreaCount == 1) "AREA" else "AREAS"} · " +
                        formatMegabytes(state.savedAreaBytes)
                },
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
                modifier = Modifier.weight(1f)
            )
            if (state.savedAreaCount > 0) {
                FieldTextAction(label = "DELETE", onClick = onDeleteSavedAreas, color = colors.danger)
            }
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
                if (id == null) onAddPlace(name, lat, lon, radius) else onUpdatePlace(id, name, lat, lon, radius)
            },
            onDelete = draft.id?.let { id ->
                {
                    editing = null
                    onDeletePlace(id)
                }
            },
            onDismiss = { editing = null },
            onRequestMyLocation = onRequestMyLocation
        )
    }
}

private fun formatMegabytes(bytes: Long): String {
    val tenths = (bytes / 100_000.0).toLong()
    return "${tenths / 10},${tenths % 10} MB"
}


/** The fields of the known-place editor: name with Home/Work keys, the radius keys, and the actions. */
@Composable
fun KnownPlaceForm(
    title: String?,
    name: String,
    onNameChange: (String) -> Unit,
    radius: Int,
    onRadiusChange: (Int) -> Unit,
    onSave: () -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val colors = LocalKistColors.current
    if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, color = colors.ink)
    FieldLabel("NAME")
    FieldTextInput(value = name, onValueChange = onNameChange, placeholder = "Home, Work, Gym…", singleLine = true)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        KnownPlace.SUGGESTED_NAMES.forEach { suggestion ->
            KeyCap(
                color = colors.signal,
                armed = name.equals(suggestion, ignoreCase = true),
                onClick = { onNameChange(suggestion) },
                modifier = Modifier.height(38.dp).widthIn(min = 84.dp),
                showLed = false
            ) { ink ->
                Text(
                    suggestion.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = ink,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
            }
        }
    }
    FieldLabel("RADIUS")
    FieldNote("Memories within this distance count as ${name.ifBlank { "this place" }}.")
    // Fixed grid of equal keys, so labels never touch the key edge or scroll out of view.
    RADIUS_STEPS.chunked(RADIUS_KEYS_PER_ROW).forEach { row ->
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            row.forEach { step ->
                KeyCap(
                    color = colors.signal,
                    armed = radius == step,
                    onClick = { onRadiusChange(step) },
                    modifier = Modifier.weight(1f).height(38.dp),
                    showLed = false
                ) { ink ->
                    Text(
                        GeoMath.formatDistance(step.toDouble()),
                        style = MaterialTheme.typography.labelSmall,
                        color = ink,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
            repeat(RADIUS_KEYS_PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    FieldDialogActions(
        confirmLabel = "SAVE",
        onConfirm = onSave,
        onDismiss = onDismiss,
        confirmEnabled = name.isNotBlank(),
        leading = onDelete?.let { { FieldTextAction(label = "DELETE", onClick = it, color = colors.danger) } }
    )
}

private val RADIUS_STEPS = listOf(50, 100, 150, 250, 500, 1_000, 2_000)
private const val RADIUS_KEYS_PER_ROW = 4

@Composable
private fun CardTitle(title: String, status: String, ledOn: Boolean) {
    val colors = LocalKistColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.labelSmall, color = colors.ink, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(status, style = MaterialTheme.typography.labelSmall, color = colors.muted, fontWeight = FontWeight.Bold)
            Led(color = if (ledOn) colors.ledGreen else colors.border)
        }
    }
}

@Composable
private fun Body(text: String) {
    Text(text = text, style = MaterialTheme.typography.bodyMedium, color = LocalKistColors.current.muted)
}

@Composable
private fun OnOffKeys(selected: Boolean, onSelect: (Boolean) -> Unit, onEnabled: Boolean = true) {
    val colors = LocalKistColors.current
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(true to "on", false to "off").forEach { (value, label) ->
            KeyCap(
                color = colors.signal,
                armed = selected == value,
                onClick = { onSelect(value) },
                enabled = onEnabled || !value,
                modifier = Modifier.weight(1f).height(42.dp),
                showLed = false
            ) { ink ->
                Text(label, style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
            }
        }
    }
    Spacer(Modifier.height(0.dp))
}
