package io.github.tebben.kist.ui.index

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.tebben.kist.core.model.GeoMath
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.ui.engine.SuggestedPlace
import io.github.tebben.kist.ui.map.DraftZone
import io.github.tebben.kist.ui.map.KistMap
import io.github.tebben.kist.ui.map.KistMapController
import io.github.tebben.kist.ui.map.KistMapStyle
import io.github.tebben.kist.ui.map.MapBase
import io.github.tebben.kist.ui.map.MapContent
import io.github.tebben.kist.ui.map.MapPin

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
 * Full-screen page for a known place (ADR 0013 / 0017): drag the map under a fixed pin to set the real
 * coordinates, pick the radius and watch the circle, and see how many memories fall inside.
 */
@Composable
internal fun KnownPlaceEditor(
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

/**
 * The page without its window, so screenshot tests can render it in place: the name of the page large on top,
 * the map, the name and radius under it, and Cancel / Delete / Save in the foot.
 */
@Composable
internal fun KnownPlaceEditorContent(
    draft: KnownPlaceDraft,
    otherPlaces: List<KnownPlace>,
    locatedPoints: List<Pair<Double, Double>>,
    base: MapBase,
    onSave: (name: String, latitude: Double, longitude: Double, radiusMeters: Int) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
    onRequestMyLocation: ((Pair<Double, Double>?) -> Unit) -> Unit
) {
    val c = LocalIndexColors.current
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
        IxDialog(onDismiss = { confirmDelete = false }) {
            Text("Delete this place?", style = Ix.heavy(26f, -0.03f), color = c.ink)
            Text(
                "Its memories keep their location and get town or street names again.",
                style = Ix.body,
                color = c.ink2,
                modifier = Modifier.padding(top = 8.dp, bottom = 16.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IxKey("Keep", { confirmDelete = false }, Modifier.weight(1f))
                IxKey("Delete", onDelete, Modifier.weight(1f), icon = IxGlyph.TRASH, style = IxKeyStyle.FILLED)
            }
        }
    }

    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
        PageHeader("", if (draft.id == null) "New place" else "Edit place", {}) {
            IxLabel(countWords(inside, "memory", "memories") + " inside", Modifier.padding(bottom = 8.dp), color = if (inside > 0) c.ink else c.ink3)
        }
        IxRule()
        Box(Modifier.weight(1f).heightIn(min = 220.dp).fillMaxWidth()) {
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
            IxMapLabel("Drag the map to move the pin", Modifier.align(Alignment.TopStart).padding(10.dp))
            IxMapKey(
                label = if (locating) "…" else "Here",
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
            IxMapLabel(GeoMath.formatCoordinates(latitude, longitude), Modifier.align(Alignment.BottomStart).padding(10.dp))
            Text(
                text = if (base.useTiles) KistMapStyle.ATTRIBUTION else KistMapStyle.BUILT_IN_ATTRIBUTION,
                style = Ix.label.copy(fontSize = 9.sp, letterSpacing = 0.sp),
                color = c.ink3,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 6.dp)
            )
        }
        IxRule()
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp)) {
            KnownPlaceFields(name, { name = it.take(40) }, radius, { radius = it })
        }
        PageFoot("Cancel", onDismiss) {
            if (onDelete != null) IxKey("Delete", { confirmDelete = true }, icon = IxGlyph.TRASH)
            IxKey(
                "Save",
                { if (name.isNotBlank()) onSave(name.trim(), latitude, longitude, radius) },
                icon = IxGlyph.CHECK,
                style = if (name.isNotBlank()) IxKeyStyle.PRIMARY else IxKeyStyle.OFF
            )
        }
    }
}

/** The fields under the map: the name with its usual suggestions, and the radius as a row of steps. */
@Composable
internal fun KnownPlaceFields(name: String, onNameChange: (String) -> Unit, radius: Int, onRadiusChange: (Int) -> Unit) {
    val c = LocalIndexColors.current
    IxLabel("Name", modifier = Modifier.padding(bottom = 6.dp))
    SetField(name, onNameChange, "Home, Work, Gym…")
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        KnownPlace.SUGGESTED_NAMES.forEach { suggestion ->
            IxChip(suggestion, selected = name.equals(suggestion, ignoreCase = true), onClick = { onNameChange(suggestion) })
        }
    }
    IxLabel("Radius", modifier = Modifier.padding(top = 16.dp))
    Text(
        "Memories within this distance count as ${name.ifBlank { "this place" }}.",
        style = Ix.body.copy(fontSize = 13.5.sp, lineHeight = 18.sp),
        color = c.ink3,
        modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
    )
    // A fixed grid of equal steps, so a label never touches an edge or scrolls out of view.
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RADIUS_STEPS.chunked(RADIUS_KEYS_PER_ROW).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { step ->
                    IxChip(GeoMath.formatDistance(step.toDouble()), selected = radius == step, onClick = { onRadiusChange(step) }, modifier = Modifier.weight(1f))
                }
                repeat(RADIUS_KEYS_PER_ROW - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

private val RADIUS_STEPS = listOf(50, 100, 150, 250, 500, 1_000, 2_000)
private const val RADIUS_KEYS_PER_ROW = 4

/** Fixed crosshair pin in the map's centre: the map moves under it. Orange and square, like the wordmark's stop. */
@Composable
private fun CenterPin(modifier: Modifier = Modifier) {
    val c = LocalIndexColors.current
    Canvas(modifier.size(60.dp)) {
        val mid = size.width / 2
        val stroke = 1.5.dp.toPx()
        val gap = 8.dp.toPx()
        val arm = 26.dp.toPx()
        drawLine(c.accent, Offset(mid, mid - arm), Offset(mid, mid - gap), stroke)
        drawLine(c.accent, Offset(mid, mid + gap), Offset(mid, mid + arm), stroke)
        drawLine(c.accent, Offset(mid - arm, mid), Offset(mid - gap, mid), stroke)
        drawLine(c.accent, Offset(mid + gap, mid), Offset(mid + arm, mid), stroke)
        val box = 14.dp.toPx()
        drawRect(c.bg, Offset(mid - box / 2 - 2, mid - box / 2 - 2), Size(box + 4, box + 4))
        drawRect(c.accent, Offset(mid - box / 2, mid - box / 2), Size(box, box))
        val hole = 4.dp.toPx()
        drawRect(c.bg, Offset(mid - hole / 2, mid - hole / 2), Size(hole, hole))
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
