package io.github.tebben.kist.ui.map

import android.annotation.SuppressLint
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.tebben.kist.core.model.GeoBounds
import io.github.tebben.kist.core.model.GeoMath
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.core.model.MapGeo
import kotlin.math.cos
import io.github.tebben.kist.ui.theme.MapColors
import io.github.tebben.kist.ui.theme.LocalMapColors
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.layers.TransitionOptions
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon

/** A memory on the map. */
data class MapPin(val memoryId: Long, val latitude: Double, val longitude: Double)

/** The known-place picker's live zone: centre follows the camera, drawn in the signal colour. */
data class DraftZone(val latitude: Double, val longitude: Double, val radiusMeters: Int, val label: String)

/** What the map draws on top of the base style. */
data class MapContent(
    /** Clustered memories: everything in view, or the search results. */
    val pins: List<MapPin> = emptyList(),
    /** Memories that are not results of the current search: small dim dots for context, never clustered. */
    val dimPins: List<MapPin> = emptyList(),
    /** Memories in the open tray: their dot, or the group holding them, turns yellow. */
    val selectedIds: Set<Long> = emptySet(),
    val zones: List<KnownPlace> = emptyList(),
    val draft: DraftZone? = null,
    /** Phone's current GPS position (`latitude to longitude`), rendered as a beacon. */
    val userLocation: Pair<Double, Double>? = null
)

/** How the base map is drawn. */
data class MapBase(
    /** Online tiles on, or saved offline areas exist: draw the OpenFreeMap source. */
    val useTiles: Boolean,
    /** Allow network requests; off means MapLibre serves only its offline database. */
    val online: Boolean
)

/**
 * Imperative handle for camera moves (fit search results, fly to a memory). Commands sent before the map is
 * ready are kept and run once it is.
 */
class KistMapController {
    internal var map: MapLibreMap? = null
    private var pending: ((MapLibreMap) -> Unit)? = null

    internal fun attach(map: MapLibreMap) {
        this.map = map
        pending?.invoke(map)
        pending = null
    }

    private fun run(block: (MapLibreMap) -> Unit) {
        val m = map
        if (m != null) block(m) else pending = block
    }

    fun fitBounds(
        bounds: GeoBounds,
        paddingPx: Int,
        animate: Boolean = true,
        minZoom: Double? = null,
        maxZoom: Double = 16.0
    ) = run { map ->
        val raw = map.getCameraForLatLngBounds(
            LatLngBounds.from(bounds.north, bounds.east, bounds.south, bounds.west),
            intArrayOf(paddingPx, paddingPx, paddingPx, paddingPx)
        )
        val update = if (raw != null) {
            val clampedZoom = raw.zoom.coerceIn(minZoom ?: 0.0, maxZoom)
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(raw.target)
                    .zoom(clampedZoom)
                    .bearing(0.0)
                    .tilt(0.0)
                    .build()
            )
        } else {
            CameraUpdateFactory.newLatLngBounds(
                LatLngBounds.from(bounds.north, bounds.east, bounds.south, bounds.west),
                paddingPx
            )
        }
        if (animate) map.animateCamera(update, 450) else map.moveCamera(update)
    }

    fun moveTo(latitude: Double, longitude: Double, zoom: Double, animate: Boolean = true) = run { map ->
        val update = CameraUpdateFactory.newCameraPosition(
            CameraPosition.Builder()
                .target(LatLng(latitude, longitude))
                .zoom(zoom)
                .bearing(0.0)
                .tilt(0.0)
                .build()
        )
        if (animate) map.animateCamera(update, 450) else map.moveCamera(update)
    }

    fun zoomBy(delta: Double) = run { map -> map.animateCamera(CameraUpdateFactory.zoomBy(delta), 250) }

    /** Current visible area, for "save this area". */
    fun visibleBounds(): GeoBounds? = map?.projection?.visibleRegion?.latLngBounds?.let {
        GeoBounds(it.latitudeSouth, it.longitudeWest, it.latitudeNorth, it.longitudeEast)
    }

    fun zoom(): Double? = map?.cameraPosition?.zoom
}

/** Whether MapLibre's native renderer can run: not under Robolectric, where screenshot tests get a placeholder. */
object MapRenderer {
    val isAvailable: Boolean = Build.FINGERPRINT != "robolectric"
}

/**
 * MapLibre map in the K.01 style (ADR 0017). Draws [content] over the built-in base or OpenFreeMap tiles,
 * clusters memories (MapLibre's own spatial index re-groups them on every zoom), and reports taps.
 */
@Composable
fun KistMap(
    content: MapContent,
    base: MapBase,
    controller: KistMapController,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
    initialCenter: Pair<Double, Double>? = null,
    initialZoom: Double = 12.0,
    /** Memories under a tap: one for a pin, all of a group for a cluster; empty for a tap on bare map. */
    onPinsTapped: (List<Long>) -> Unit = {},
    /** Camera centre and zoom while moving (the picker follows it). */
    onCameraMove: ((latitude: Double, longitude: Double, zoom: Double) -> Unit)? = null,
    /** The person started moving the map by hand (pan, pinch, fling); never called for camera moves from code. */
    onUserGesture: (() -> Unit)? = null
) {
    val colors = LocalMapColors.current
    if (!MapRenderer.isAvailable) {
        MapPlaceholder(content, colors, modifier)
        return
    }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentOnTap = rememberUpdatedState(onPinsTapped)
    val currentOnMove = rememberUpdatedState(onCameraMove)
    val currentOnGesture = rememberUpdatedState(onUserGesture)
    val palette = KistMapStyle.palette(colors)
    val styleJson = KistMapStyle.json(palette, base.useTiles)
    val markers = remember(colors) { MapMarkers(context, markerColors(colors)) }
    val binder = remember { MapBinder() }

    // Two overlapping outward emerald sonar pulses (new wave every 1.4 s, zero shrink-back).
    LaunchedEffect(content.userLocation != null) {
        if (content.userLocation == null) return@LaunchedEffect
        var step = 0
        val totalSteps = 84 // ~2.8 s per wave at 30 fps; second wave offset by 0.5 (1.4 s)
        while (true) {
            val t = step.toFloat() / totalSteps
            binder.updateUserPulse(t)
            step = (step + 1) % totalSteps
            delay(33L)
        }
    }

    val mapView = remember {
        MapLibre.getInstance(context.applicationContext)
        MapView(
            context,
            MapLibreMapOptions.createFromAttributes(context)
                .textureMode(true)
                .logoEnabled(false)
                .attributionEnabled(false)
                .compassEnabled(false)
        ).also { it.onCreate(null) }
    }

    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            binder.detach()
            controller.map = null
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = {
            mapView.addOnStyleImageMissingListener { id -> binder.provideImage(id) }
            mapView.getMapAsync { map ->
                binder.map = map
                applyMapGestures(map, binder.interactive)
                initialCenter?.let { (lat, lon) ->
                    map.moveCamera(
                        CameraUpdateFactory.newCameraPosition(
                            CameraPosition.Builder()
                                .target(LatLng(lat, lon))
                                .zoom(initialZoom)
                                .bearing(0.0)
                                .tilt(0.0)
                                .build()
                        )
                    )
                }
                map.addOnMapClickListener { point ->
                    val screen = map.projection.toScreenLocation(point)
                    currentOnTap.value(binder.idsAt(screen.x, screen.y))
                    true
                }
                map.addOnCameraMoveStartedListener { reason ->
                    if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) currentOnGesture.value?.invoke()
                }
                map.addOnCameraMoveListener {
                    val c = map.cameraPosition
                    c.target?.let { t -> currentOnMove.value?.invoke(t.latitude, t.longitude, c.zoom) }
                }
                controller.attach(map)
                binder.apply()
                map.cameraPosition.target?.let { t ->
                    currentOnMove.value?.invoke(t.latitude, t.longitude, map.cameraPosition.zoom)
                }
            }
            mapView
        },
        update = {
            binder.markers = markers
            binder.interactive = interactive
            binder.update(styleJson, base, content)
        }
    )
}

/** Keeps the map's style and overlay layers in step with the latest Compose state. */
private class MapBinder {
    var map: MapLibreMap? = null
    var markers: MapMarkers? = null
    var interactive: Boolean = true
    private var styleJson: String? = null
    private var loadedJson: String? = null
    private var base: MapBase? = null
    private var content = MapContent()
    private var style: Style? = null

    fun update(json: String, base: MapBase, content: MapContent) {
        this.styleJson = json
        this.base = base
        this.content = content
        apply()
    }

    fun detach() {
        map = null
        style = null
        loadedJson = null
        pushed = null
    }

    fun apply() {
        val map = map ?: return
        val json = styleJson ?: return
        applyMapGestures(map, interactive)
        base?.let { MapLibre.setConnected(it.online) }
        if (json != loadedJson) {
            loadedJson = json
            style = null
            // The new style starts with empty sources, so everything is pushed again.
            pushed = null
            map.setStyle(Style.Builder().fromJson(json)) { loaded ->
                style = loaded
                addOverlay(loaded)
                pushContent(loaded)
            }
            return
        }
        style?.let { pushContent(it) }
    }

    fun provideImage(id: String) {
        val s = style ?: return
        val m = markers ?: return
        val bitmap = when {
            id.startsWith(CLUSTER_PREFIX) -> m.clusterKey(id.removePrefix(CLUSTER_PREFIX), selected = false)
            id.startsWith(CLUSTER_SELECTED_PREFIX) -> m.clusterKey(id.removePrefix(CLUSTER_SELECTED_PREFIX), selected = true)
            id.startsWith(TAG_PREFIX) -> m.tag(id.removePrefix(TAG_PREFIX), accent = false)
            id.startsWith(DRAFT_TAG_PREFIX) -> m.tag(id.removePrefix(DRAFT_TAG_PREFIX), accent = true)
            else -> return
        }
        s.addImage(id, bitmap)
    }

    /** Memory ids under a screen point: collects all overlapping pins or every leaf of a tapped cluster. */
    fun idsAt(x: Float, y: Float): List<Long> {
        val map = map ?: return emptyList()
        val point = android.graphics.PointF(x, y)
        val hits = map.queryRenderedFeatures(point, CLUSTERS_LAYER, POINTS_LAYER, DIM_LAYER)
        if (hits.isEmpty()) return emptyList()
        val result = LinkedHashSet<Long>()
        val source = style?.getSourceAs<GeoJsonSource>(PINS_SOURCE)
        hits.forEach { feature ->
            if (feature.hasProperty("cluster") && feature.getBooleanProperty("cluster") == true) {
                val leaves = source?.getClusterLeaves(feature, Long.MAX_VALUE, 0)
                leaves?.features().orEmpty().mapNotNullTo(result) { it.getNumberProperty(ID)?.toLong() }
            } else {
                feature.getNumberProperty(ID)?.toLong()?.let(result::add)
            }
        }
        return result.toList()
    }

    /** Drives two overlapping outward emerald pulse waves; `TransitionOptions(0, 0)` prevents shrink-back on wrap. */
    fun updateUserPulse(phase: Float) {
        val s = style ?: return
        applyPulseWave(s.getLayerAs(USER_PULSE_A_LAYER), phase)
        applyPulseWave(s.getLayerAs(USER_PULSE_B_LAYER), (phase + 0.5f) % 1f)
    }

    private fun applyPulseWave(layer: CircleLayer?, phase: Float) {
        if (layer == null) return
        val eased = 1f - (1f - phase) * (1f - phase)
        val radius = 5.2f + 15.0f * eased
        // Smooth fade-in over first 8% so the reset is invisible, then steady fade to 0%.
        val fadeIn = (phase / 0.08f).coerceIn(0f, 1f)
        val fadeOut = (1f - phase) * (1f - phase)
        val opacity = 0.52f * fadeIn * fadeOut
        layer.setProperties(
            PropertyFactory.circleRadius(radius),
            PropertyFactory.circleOpacity(opacity.coerceIn(0f, 0.54f))
        )
    }

    private fun addOverlay(style: Style) {
        val m = markers ?: return
        style.addImage(DOT, m.dot(MapMarkers.DotKind.NORMAL))
        style.addImage(DOT_SELECTED, m.dot(MapMarkers.DotKind.SELECTED))
        style.addImage(DOT_DIM, m.dot(MapMarkers.DotKind.DIM))

        style.addSource(GeoJsonSource(ZONES_SOURCE))
        style.addSource(GeoJsonSource(ZONE_TAGS_SOURCE))
        style.addSource(GeoJsonSource(USER_SOURCE))
        style.addSource(GeoJsonSource(DIM_SOURCE))
        style.addSource(
            GeoJsonSource(
                PINS_SOURCE,
                // Cluster up to max zoom (24) so memories sharing the exact same spot always stay a count badge.
                GeoJsonOptions().withCluster(true).withClusterRadius(38).withClusterMaxZoom(24)
                    // Count selected members, so the group whose tray is open lights up yellow.
                    .withClusterProperty(SEL, Expression.literal("+"), Expression.get(SEL))
            )
        )
        style.addSource(GeoJsonSource(DRAFT_SOURCE))
        style.addSource(GeoJsonSource(DRAFT_TAG_SOURCE))

        val inkHex = m.inkHex
        val mutedHex = m.mutedHex
        val signalHex = m.signalHex
        val greenHex = m.ledGreenHex
        style.addLayer(
            FillLayer("kist-zones-fill", ZONES_SOURCE).withProperties(
                PropertyFactory.fillColor(inkHex),
                PropertyFactory.fillOpacity(0.05f)
            )
        )
        style.addLayer(
            LineLayer("kist-zones-line", ZONES_SOURCE).withProperties(
                PropertyFactory.lineColor(mutedHex),
                PropertyFactory.lineWidth(1f),
                PropertyFactory.lineDasharray(arrayOf(3f, 2f))
            )
        )
        // Known-place tags sit below pins/clusters with collision avoidance (`allowOverlap=false`) and
        // dynamic cardinal anchor placement so they never cover memory dots or cluster keys.
        style.addLayer(
            SymbolLayer("kist-zone-tags", ZONE_TAGS_SOURCE).withProperties(
                PropertyFactory.iconImage(Expression.concat(Expression.literal(TAG_PREFIX), Expression.get("label"))),
                PropertyFactory.iconAnchor(Expression.get("anchor")),
                PropertyFactory.iconAllowOverlap(false),
                PropertyFactory.iconOptional(true),
                PropertyFactory.iconPadding(6f)
            )
        )
        style.addLayer(
            FillLayer("kist-draft-fill", DRAFT_SOURCE).withProperties(
                PropertyFactory.fillColor(signalHex),
                PropertyFactory.fillOpacity(0.10f)
            )
        )
        style.addLayer(
            LineLayer("kist-draft-line", DRAFT_SOURCE).withProperties(
                PropertyFactory.lineColor(signalHex),
                PropertyFactory.lineWidth(1.5f)
            )
        )
        // Clean glowing emerald current-location LED: two overlapping outward pulse waves (zero shrink-back)
        // + soft ambient glow + pure dot with subtle specular pin.
        val instant = TransitionOptions(0L, 0L)
        listOf(USER_PULSE_A_LAYER, USER_PULSE_B_LAYER).forEach { id ->
            style.addLayer(
                CircleLayer(id, USER_SOURCE).apply {
                    setCircleRadiusTransition(instant)
                    setCircleOpacityTransition(instant)
                    setProperties(
                        PropertyFactory.circleColor(greenHex),
                        PropertyFactory.circleRadius(5.2f),
                        PropertyFactory.circleOpacity(0f),
                        PropertyFactory.circleBlur(0.18f)
                    )
                }
            )
        }
        style.addLayer(
            CircleLayer(USER_GLOW_LAYER, USER_SOURCE).withProperties(
                PropertyFactory.circleColor(greenHex),
                PropertyFactory.circleRadius(8.5f),
                PropertyFactory.circleOpacity(0.24f),
                PropertyFactory.circleBlur(0.6f)
            )
        )
        style.addLayer(
            CircleLayer(USER_CORE_LAYER, USER_SOURCE).withProperties(
                PropertyFactory.circleColor(greenHex),
                PropertyFactory.circleRadius(4.8f)
            )
        )
        style.addLayer(
            CircleLayer(USER_SPEC_LAYER, USER_SOURCE).withProperties(
                PropertyFactory.circleColor("#E6FFF0"),
                PropertyFactory.circleRadius(1.9f),
                PropertyFactory.circleOpacity(0.75f)
            )
        )
        style.addLayer(
            SymbolLayer(DIM_LAYER, DIM_SOURCE).withProperties(
                PropertyFactory.iconImage(DOT_DIM),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(false)
            )
        )
        style.addLayer(
            SymbolLayer(CLUSTERS_LAYER, PINS_SOURCE)
                .withFilter(Expression.has("point_count"))
                .withProperties(
                    PropertyFactory.iconImage(
                        Expression.concat(
                            Expression.switchCase(
                                Expression.gt(Expression.get(SEL), Expression.literal(0)),
                                Expression.literal(CLUSTER_SELECTED_PREFIX),
                                Expression.literal(CLUSTER_PREFIX)
                            ),
                            Expression.get("point_count_abbreviated")
                        )
                    ),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(false)
                )
        )
        style.addLayer(
            SymbolLayer(POINTS_LAYER, PINS_SOURCE)
                .withFilter(Expression.not(Expression.has("point_count")))
                .withProperties(
                    PropertyFactory.iconImage(
                        Expression.switchCase(
                            Expression.gt(Expression.get(SEL), Expression.literal(0)),
                            Expression.literal(DOT_SELECTED),
                            Expression.literal(DOT)
                        )
                    ),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(false)
                )
        )
        style.addLayer(
            SymbolLayer("kist-draft-tag", DRAFT_TAG_SOURCE).withProperties(
                PropertyFactory.iconImage(Expression.concat(Expression.literal(DRAFT_TAG_PREFIX), Expression.get("label"))),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true)
            )
        )
    }

    private var pushed: MapContent? = null

    private fun pushContent(style: Style) {
        val c = content
        if (pushed === c) return
        val last = pushed
        pushed = c
        if (last == null || last.zones != c.zones) {
            style.getSourceAs<GeoJsonSource>(ZONES_SOURCE)?.setGeoJson(
                FeatureCollection.fromFeatures(c.zones.map { circleFeature(it.latitude, it.longitude, it.radiusMeters.toDouble()) })
            )
        }
        if (last == null || last.zones != c.zones || last.pins != c.pins || last.dimPins != c.dimPins) {
            val allPins = c.pins + c.dimPins
            style.getSourceAs<GeoJsonSource>(ZONE_TAGS_SOURCE)?.setGeoJson(
                FeatureCollection.fromFeatures(
                    c.zones.map { zone ->
                        val (lat, lon, anchor) = bestZoneTagPlacement(zone, allPins)
                        Feature.fromGeometry(Point.fromLngLat(lon, lat)).also {
                            it.addStringProperty("label", zone.name.uppercase())
                            it.addStringProperty("anchor", anchor)
                        }
                    }
                )
            )
        }
        if (last == null || last.userLocation != c.userLocation) {
            val u = c.userLocation
            style.getSourceAs<GeoJsonSource>(USER_SOURCE)?.setGeoJson(
                FeatureCollection.fromFeatures(
                    listOfNotNull(u?.let { (lat, lon) -> Feature.fromGeometry(Point.fromLngLat(lon, lat)) })
                )
            )
        }
        if (last == null || last.pins != c.pins || last.selectedIds != c.selectedIds) {
            style.getSourceAs<GeoJsonSource>(PINS_SOURCE)?.setGeoJson(pinsCollection(c.pins, c.selectedIds))
        }
        if (last == null || last.dimPins != c.dimPins) {
            style.getSourceAs<GeoJsonSource>(DIM_SOURCE)?.setGeoJson(pinsCollection(c.dimPins, emptySet()))
        }
        if (last == null || last.draft != c.draft) {
            val draft = c.draft
            style.getSourceAs<GeoJsonSource>(DRAFT_SOURCE)?.setGeoJson(
                FeatureCollection.fromFeatures(
                    listOfNotNull(draft?.let { circleFeature(it.latitude, it.longitude, it.radiusMeters.toDouble()) })
                )
            )
            style.getSourceAs<GeoJsonSource>(DRAFT_TAG_SOURCE)?.setGeoJson(
                FeatureCollection.fromFeatures(
                    listOfNotNull(
                        draft?.let {
                            val (lon, lat) = MapGeo.eastEdge(it.latitude, it.longitude, it.radiusMeters.toDouble())
                            Feature.fromGeometry(Point.fromLngLat(lon, lat)).also { f -> f.addStringProperty("label", it.label) }
                        }
                    )
                )
            )
        }
    }

    private fun pinsCollection(pins: List<MapPin>, selected: Set<Long>): FeatureCollection = FeatureCollection.fromFeatures(
        pins.map { pin ->
            Feature.fromGeometry(Point.fromLngLat(pin.longitude, pin.latitude)).also {
                it.addNumberProperty(ID, pin.memoryId)
                it.addNumberProperty(SEL, if (pin.memoryId in selected) 1 else 0)
            }
        }
    )

    private fun circleFeature(latitude: Double, longitude: Double, radius: Double): Feature {
        val ring = MapGeo.circle(latitude, longitude, radius).map { (lon, lat) -> Point.fromLngLat(lon, lat) }
        return Feature.fromGeometry(Polygon.fromLngLats(listOf(ring)))
    }

    companion object {
        const val ID = "id"
        const val SEL = "sel"
        const val PINS_SOURCE = "kist-pins"
        const val DIM_SOURCE = "kist-dim"
        const val ZONES_SOURCE = "kist-zones"
        const val ZONE_TAGS_SOURCE = "kist-zone-tags"
        const val USER_SOURCE = "kist-user"
        const val DRAFT_SOURCE = "kist-draft"
        const val DRAFT_TAG_SOURCE = "kist-draft-tag"
        const val USER_PULSE_A_LAYER = "kist-user-pulse-a"
        const val USER_PULSE_B_LAYER = "kist-user-pulse-b"
        const val USER_GLOW_LAYER = "kist-user-glow"
        const val USER_CORE_LAYER = "kist-user-core"
        const val USER_SPEC_LAYER = "kist-user-spec"
        const val CLUSTERS_LAYER = "kist-clusters"
        const val POINTS_LAYER = "kist-points"
        const val DIM_LAYER = "kist-dim"
        const val DOT = "kist-dot"
        const val DOT_SELECTED = "kist-dot-selected"
        const val DOT_DIM = "kist-dot-dim"
        const val CLUSTER_PREFIX = "c-"
        const val CLUSTER_SELECTED_PREFIX = "s-"
        const val TAG_PREFIX = "t-"
        const val DRAFT_TAG_PREFIX = "d-"
    }
}

private fun applyMapGestures(map: MapLibreMap, interactive: Boolean) {
    map.uiSettings.apply {
        isRotateGesturesEnabled = false
        isTiltGesturesEnabled = false
        isCompassEnabled = false
        isLogoEnabled = false
        isAttributionEnabled = false
        isScrollGesturesEnabled = interactive
        isZoomGesturesEnabled = interactive
        isDoubleTapGesturesEnabled = interactive
        isQuickZoomGesturesEnabled = interactive
    }
}

/**
 * Picks the cardinal perimeter point (`N`, `S`, `E`, `W`, just outside the zone's dashed ring) furthest
 * from all memory pins so a known-place label sits cleanly beside the circle without overlapping pins.
 */
private fun bestZoneTagPlacement(zone: KnownPlace, pins: List<MapPin>): Triple<Double, Double, String> {
    val r = zone.radiusMeters * 1.15
    val dLat = r / 110_540.0
    val dLon = r / (111_320.0 * cos(Math.toRadians(zone.latitude)).coerceAtLeast(0.05))
    val candidates = listOf(
        Triple(zone.latitude + dLat, zone.longitude, "bottom"),
        Triple(zone.latitude - dLat, zone.longitude, "top"),
        Triple(zone.latitude, zone.longitude + dLon, "left"),
        Triple(zone.latitude, zone.longitude - dLon, "right")
    )
    if (pins.isEmpty()) return candidates.first()
    return candidates.maxByOrNull { (cLat, cLon, _) ->
        pins.minOf { p -> GeoMath.distanceMeters(cLat, cLon, p.latitude, p.longitude) }
    } ?: candidates.first()
}

private fun markerColors(colors: MapColors) = MapMarkers.Colors(
    canvas = colors.canvas.toArgb(),
    card = colors.card.toArgb(),
    ink = colors.ink.toArgb(),
    muted = colors.muted.toArgb(),
    find = colors.find.toArgb(),
    onKey = colors.onKey.toArgb(),
    signal = colors.signal.toArgb(),
    ledGreen = colors.ledGreen.toArgb(),
    display = colors.display.toArgb(),
    displayInk = colors.displayInk.toArgb()
)

private val MapMarkers.inkHex: String get() = hexOf(colors.ink)
private val MapMarkers.mutedHex: String get() = hexOf(colors.muted)
private val MapMarkers.signalHex: String get() = hexOf(colors.signal)
private val MapMarkers.ledGreenHex: String get() = hexOf(colors.ledGreen)

@SuppressLint("DefaultLocale")
private fun hexOf(argb: Int) = String.format("#%06X", argb and 0xFFFFFF)

/**
 * Stand-in for JVM screenshot tests: canvas colour, a faint grid and the pins at their relative positions, so
 * the chrome around the map can be checked without the native renderer.
 */
@Composable
private fun MapPlaceholder(content: MapContent, colors: MapColors, modifier: Modifier) {
    val all = content.pins + content.dimPins
    Box(modifier.background(colors.canvas)) {
        Canvas(Modifier.fillMaxSize()) {
            val step = 48f * density
            var x = 0f
            while (x < size.width) {
                drawLine(colors.border.copy(alpha = 0.5f), Offset(x, 0f), Offset(x, size.height), 1f)
                x += step
            }
            var y = 0f
            while (y < size.height) {
                drawLine(colors.border.copy(alpha = 0.5f), Offset(0f, y), Offset(size.width, y), 1f)
                y += step
            }
            val bounds = MapGeo.boundsOf(all.map { it.latitude to it.longitude }) ?: return@Canvas
            fun pos(p: MapPin) = Offset(
                (((p.longitude - bounds.west) / (bounds.east - bounds.west)) * size.width * 0.8 + size.width * 0.1).toFloat(),
                (((bounds.north - p.latitude) / (bounds.north - bounds.south)) * size.height * 0.8 + size.height * 0.1).toFloat()
            )
            val r = 5f * density
            content.dimPins.forEach { drawRect(colors.muted, pos(it) - Offset(r / 2, r / 2), Size(r, r)) }
            content.pins.forEach {
                val c = if (it.memoryId in content.selectedIds) colors.find else colors.ink
                drawRect(c, pos(it) - Offset(r, r), Size(r * 2, r * 2))
            }
        }
    }
}
