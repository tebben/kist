package io.github.tebben.kist.ui.engine

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.tebben.kist.core.model.GeoMath
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.ui.components.CloseGlyph
import io.github.tebben.kist.ui.components.ConfirmDialog
import io.github.tebben.kist.ui.map.DraftZone
import io.github.tebben.kist.ui.map.KistMap
import io.github.tebben.kist.ui.map.KistMapController
import io.github.tebben.kist.ui.map.KistMapStyle
import io.github.tebben.kist.ui.map.MapBase
import io.github.tebben.kist.ui.map.MapContent
import io.github.tebben.kist.ui.map.MapPin
import io.github.tebben.kist.ui.theme.KistSpacing
import io.github.tebben.kist.ui.theme.LocalKistColors
import io.github.tebben.kist.ui.vault.MapKey

/** Where a known place starts in the editor, and what is already set. */
data class KnownPlaceDraft(
    /** `null` for a new place. */
    val id: Long?,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Int,
    /** Start zoomed out (no good starting point): the user pans to the spot. */
    val roughStart: Boolean = false
)

/**
 * Full-screen editor for a known place (ADR 0013 / 0017): drag the map under a fixed pin to set the real
 * coordinates, pick the radius and watch the circle, and see which memories fall inside.
 */
@Composable
fun KnownPlaceEditor(
    draft: KnownPlaceDraft,
    otherPlaces: List<KnownPlace>,
    locatedPoints: List<Pair<Double, Double>>,
    base: MapBase,
    onSave: (name: String, latitude: Double, longitude: Double, radiusMeters: Int) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
    /** Asks for the phone's position; the callback gets `null` without permission or a fix. */
    onRequestMyLocation: ((Pair<Double, Double>?) -> Unit) -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        KnownPlaceEditorContent(draft, otherPlaces, locatedPoints, base, onSave, onDelete, onDismiss, onRequestMyLocation)
    }
}

/** The editor without its window, so screenshot tests can render it in place. */
@Composable
fun KnownPlaceEditorContent(
    draft: KnownPlaceDraft,
    otherPlaces: List<KnownPlace>,
    locatedPoints: List<Pair<Double, Double>>,
    base: MapBase,
    onSave: (name: String, latitude: Double, longitude: Double, radiusMeters: Int) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
    onRequestMyLocation: ((Pair<Double, Double>?) -> Unit) -> Unit
) {
    val colors = LocalKistColors.current
    var name by remember { mutableStateOf(draft.name) }
    var radius by remember { mutableIntStateOf(draft.radiusMeters) }
    var latitude by remember { mutableDoubleStateOf(draft.latitude) }
    var longitude by remember { mutableDoubleStateOf(draft.longitude) }
    var confirmDelete by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }
    val controller = remember { KistMapController() }
    val pins = remember(locatedPoints) {
        locatedPoints.mapIndexed { i, (lat, lon) -> MapPin(i.toLong(), lat, lon) }
    }
    val inside = remember(locatedPoints, latitude, longitude, radius) {
        locatedPoints.count { (lat, lon) -> GeoMath.distanceMeters(latitude, longitude, lat, lon) <= radius }
    }

    if (confirmDelete && onDelete != null) {
        ConfirmDialog(
            title = "Delete this place?",
            message = "Its memories keep their location and get town or street names again.",
            confirmLabel = "DELETE",
            onConfirm = onDelete,
            onDismiss = { confirmDelete = false }
        )
    }

    Surface(modifier = Modifier.fillMaxSize(), color = colors.canvas) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = KistSpacing.screenPad, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Display strip, as on the other full-screen sheets.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.display)
                    .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                    .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (draft.id == null) "ADD PLACE" else "EDIT PLACE",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.displayInk
                )
                Text(
                    text = "KNOWN PLACES · ${otherPlaces.size + if (draft.id == null) 0 else 1}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.displayMuted,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .semantics { contentDescription = "Close" }
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) { CloseGlyph(color = colors.displayInk, size = 13.dp) }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 220.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .border(1.dp, colors.border, RoundedCornerShape(10.dp))
            ) {
                KistMap(
                    content = MapContent(
                        dimPins = pins,
                        zones = otherPlaces,
                        draft = DraftZone(latitude, longitude, radius, GeoMath.formatDistance(radius.toDouble()))
                    ),
                    base = base,
                    controller = controller,
                    modifier = Modifier.fillMaxSize(),
                    initialCenter = draft.latitude to draft.longitude,
                    initialZoom = if (draft.roughStart) 6.0 else 15.5,
                    onCameraMove = { lat, lon, _ ->
                        latitude = lat
                        longitude = lon
                    }
                )
                CenterPin(Modifier.align(Alignment.Center))
                Text(
                    text = "DRAG MAP TO MOVE PIN",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(colors.canvas.copy(alpha = 0.85f))
                        .border(1.dp, colors.border, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                )
                MapKey(
                    label = if (locating) "…" else "HERE",
                    description = "Move the pin to where I am",
                    onClick = {
                        locating = true
                        onRequestMyLocation { fix ->
                            locating = false
                            fix?.let { (lat, lon) -> controller.moveTo(lat, lon, 16.0) }
                        }
                    },
                    modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
                )
                Text(
                    text = if (base.useTiles) KistMapStyle.ATTRIBUTION else KistMapStyle.BUILT_IN_ATTRIBUTION,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize * 0.75f),
                    color = colors.muted,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 6.dp)
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    GeoMath.formatCoordinates(latitude, longitude).uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
                Text(
                    if (inside == 1) "1 MEM INSIDE" else "$inside MEM INSIDE",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (inside > 0) colors.ink else colors.muted
                )
            }

            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KnownPlaceForm(
                    title = null,
                    name = name,
                    onNameChange = { name = it.take(40) },
                    radius = radius,
                    onRadiusChange = { radius = it },
                    onSave = { onSave(name.trim(), latitude, longitude, radius) },
                    onDelete = onDelete?.let { { confirmDelete = true } },
                    onDismiss = onDismiss
                )
            }
        }
    }
}

/** Fixed crosshair pin in the map's centre: the map moves under it. Signal orange, square, like the keys. */
@Composable
private fun CenterPin(modifier: Modifier = Modifier) {
    val colors = LocalKistColors.current
    Canvas(modifier.size(60.dp)) {
        val c = size.width / 2
        val stroke = 1.5.dp.toPx()
        val gap = 8.dp.toPx()
        val arm = 26.dp.toPx()
        drawLine(colors.signal, Offset(c, c - arm), Offset(c, c - gap), stroke)
        drawLine(colors.signal, Offset(c, c + gap), Offset(c, c + arm), stroke)
        drawLine(colors.signal, Offset(c - arm, c), Offset(c - gap, c), stroke)
        drawLine(colors.signal, Offset(c + gap, c), Offset(c + arm, c), stroke)
        val box = 14.dp.toPx()
        drawRect(colors.canvas, Offset(c - box / 2 - 2, c - box / 2 - 2), Size(box + 4, box + 4))
        drawRect(colors.signal, Offset(c - box / 2, c - box / 2), Size(box, box))
        val hole = 4.dp.toPx()
        drawRect(colors.canvas, Offset(c - hole / 2, c - hole / 2), Size(hole, hole))
    }
}

/** Where the editor opens for a new place: a suggestion, the last memory with a location, or the Low Countries. */
fun newPlaceStart(
    suggestion: SuggestedPlace?,
    knownPlaces: List<KnownPlace>,
    locatedPoints: List<Pair<Double, Double>>
): KnownPlaceDraft {
    val name = KnownPlace.SUGGESTED_NAMES.firstOrNull { n -> knownPlaces.none { it.name.equals(n, ignoreCase = true) } } ?: ""
    val start = suggestion?.let { it.latitude to it.longitude } ?: locatedPoints.lastOrNull()
    return KnownPlaceDraft(
        id = null,
        name = name,
        latitude = start?.first ?: 51.5,
        longitude = start?.second ?: 4.5,
        radiusMeters = KnownPlace.DEFAULT_RADIUS_M,
        roughStart = start == null
    )
}
