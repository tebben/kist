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
import androidx.compose.runtime.mutableIntStateOf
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
import io.github.tebben.kist.ui.components.ConfirmDialog
import io.github.tebben.kist.ui.components.FieldDialog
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
    val offlinePlaceCount: Int = 0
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
    onAddPlaceHere: (name: String, radiusMeters: Int) -> Unit,
    onAddSuggestedPlace: (name: String, radiusMeters: Int) -> Unit,
    onUpdatePlace: (id: Long, name: String, radiusMeters: Int) -> Unit,
    onDeletePlace: (id: Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    var editing by remember { mutableStateOf<KnownPlace?>(null) }
    var adding by remember { mutableStateOf<AddTarget?>(null) }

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
                FieldTextAction(label = "EDIT", onClick = { editing = place })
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
                    onClick = { adding = AddTarget.SUGGESTION },
                    color = colors.signal
                )
            }
        }
        KeyCap(
            color = colors.signal,
            armed = false,
            onClick = { adding = AddTarget.HERE },
            modifier = Modifier.fillMaxWidth().height(40.dp),
            showLed = false
        ) { ink ->
            Text("+ ADD PLACE WHERE I AM", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
        }
    }

    adding?.let { target ->
        val defaultName = KnownPlace.SUGGESTED_NAMES.firstOrNull { name ->
            state.knownPlaces.none { it.name.equals(name, ignoreCase = true) }
        } ?: ""
        KnownPlaceDialog(
            title = if (target == AddTarget.HERE) "Add a place where you are" else "Save this spot",
            initialName = defaultName,
            initialRadius = KnownPlace.DEFAULT_RADIUS_M,
            onSave = { name, radius ->
                adding = null
                if (target == AddTarget.HERE) onAddPlaceHere(name, radius) else onAddSuggestedPlace(name, radius)
            },
            onDelete = null,
            onDismiss = { adding = null }
        )
    }
    editing?.let { place ->
        KnownPlaceDialog(
            title = "Edit ${place.name}",
            initialName = place.name,
            initialRadius = place.radiusMeters,
            onSave = { name, radius ->
                editing = null
                onUpdatePlace(place.id, name, radius)
            },
            onDelete = {
                editing = null
                onDeletePlace(place.id)
            },
            onDismiss = { editing = null }
        )
    }
}

private enum class AddTarget { HERE, SUGGESTION }

/** Name + radius ("buffer") for a known place. */
@Composable
fun KnownPlaceDialog(
    title: String,
    initialName: String,
    initialRadius: Int,
    onSave: (name: String, radiusMeters: Int) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val colors = LocalKistColors.current
    var name by remember { mutableStateOf(initialName) }
    var radius by remember { mutableIntStateOf(initialRadius) }
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete && onDelete != null) {
        ConfirmDialog(
            title = "Delete this place?",
            message = "Its memories keep their location and get town or street names again.",
            confirmLabel = "DELETE",
            onConfirm = onDelete,
            onDismiss = { confirmDelete = false }
        )
        return
    }
    FieldDialog(onDismiss = onDismiss) {
        KnownPlaceForm(
            title = title,
            name = name,
            onNameChange = { name = it.take(40) },
            radius = radius,
            onRadiusChange = { radius = it },
            onSave = { onSave(name.trim(), radius) },
            onDelete = onDelete?.let { { confirmDelete = true } },
            onDismiss = onDismiss
        )
    }
}

/** The fields of [KnownPlaceDialog]: name with Home/Work keys, and the radius keys. */
@Composable
fun KnownPlaceForm(
    title: String,
    name: String,
    onNameChange: (String) -> Unit,
    radius: Int,
    onRadiusChange: (Int) -> Unit,
    onSave: () -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val colors = LocalKistColors.current
    Text(title, style = MaterialTheme.typography.titleMedium, color = colors.ink)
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
    FieldLabel("RADIUS · MEMORIES WITHIN COUNT AS ${name.ifBlank { "THIS PLACE" }.uppercase()}")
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
