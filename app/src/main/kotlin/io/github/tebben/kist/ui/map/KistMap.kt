package io.github.tebben.kist.ui.map

import android.annotation.SuppressLint
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.core.model.MapGeo
import io.github.tebben.kist.ui.theme.KistColorTokens
import io.github.tebben.kist.ui.theme.LocalKistColors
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
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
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
    val draft: DraftZone? = null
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

    fun fitBounds(bounds: GeoBounds, paddingPx: Int, animate: Boolean = true) = run { map ->
        val update = CameraUpdateFactory.newLatLngBounds(
            LatLngBounds.from(bounds.north, bounds.east, bounds.south, bounds.west),
            paddingPx
        )
        if (animate) map.animateCamera(update, 450) else map.moveCamera(update)
    }

    fun moveTo(latitude: Double, longitude: Double, zoom: Double, animate: Boolean = true) = run { map ->
        val update = CameraUpdateFactory.newCameraPosition(
            CameraPosition.Builder().target(LatLng(latitude, longitude)).zoom(zoom).build()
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
    onCameraMove: ((latitude: Double, longitude: Double, zoom: Double) -> Unit)? = null
) {
    val colors = LocalKistColors.current
    if (!MapRenderer.isAvailable) {
        MapPlaceholder(content, colors, modifier)
        return
    }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentOnTap = rememberUpdatedState(onPinsTapped)
    val currentOnMove = rememberUpdatedState(onCameraMove)
    val palette = KistMapStyle.palette(colors)
    val styleJson = KistMapStyle.json(palette, base.useTiles)
    val markers = remember(colors) { MapMarkers(context, markerColors(colors)) }
    val binder = remember { MapBinder() }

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
                map.uiSettings.apply {
                    isRotateGesturesEnabled = false
                    isTiltGesturesEnabled = false
                    isCompassEnabled = false
                    isLogoEnabled = false
                    isAttributionEnabled = false
                    setAllGesturesEnabled(binder.interactive)
                }
                initialCenter?.let { (lat, lon) ->
                    map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), initialZoom))
                }
                map.addOnMapClickListener { point ->
                    val screen = map.projection.toScreenLocation(point)
                    currentOnTap.value(binder.idsAt(screen.x, screen.y))
                    true
                }
                map.addOnCameraMoveListener {
                    val c = map.cameraPosition
                    c.target?.let { t -> currentOnMove.value?.invoke(t.latitude, t.longitude, c.zoom) }
                }
                controller.attach(map)
                binder.apply()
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
    }

    fun apply() {
        val map = map ?: return
        val json = styleJson ?: return
        map.uiSettings.setAllGesturesEnabled(interactive)
        base?.let { MapLibre.setConnected(it.online) }
        if (json != loadedJson) {
            loadedJson = json
            style = null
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

    /** Memory ids under a screen point: a pin's own id, or every memory of a tapped group. */
    fun idsAt(x: Float, y: Float): List<Long> {
        val map = map ?: return emptyList()
        val point = android.graphics.PointF(x, y)
        val hits = map.queryRenderedFeatures(point, CLUSTERS_LAYER, POINTS_LAYER, DIM_LAYER)
        val first = hits.firstOrNull() ?: return emptyList()
        if (first.hasProperty("cluster") && first.getBooleanProperty("cluster") == true) {
            val source = style?.getSourceAs<GeoJsonSource>(PINS_SOURCE) ?: return emptyList()
            val leaves = source.getClusterLeaves(first, Long.MAX_VALUE, 0)
            return leaves.features().orEmpty().mapNotNull { it.getNumberProperty(ID)?.toLong() }
        }
        return listOfNotNull(first.getNumberProperty(ID)?.toLong())
    }

    private fun addOverlay(style: Style) {
        val m = markers ?: return
        style.addImage(DOT, m.dot(MapMarkers.DotKind.NORMAL))
        style.addImage(DOT_SELECTED, m.dot(MapMarkers.DotKind.SELECTED))
        style.addImage(DOT_DIM, m.dot(MapMarkers.DotKind.DIM))

        style.addSource(GeoJsonSource(ZONES_SOURCE))
        style.addSource(GeoJsonSource(ZONE_TAGS_SOURCE))
        style.addSource(GeoJsonSource(DIM_SOURCE))
        style.addSource(
            GeoJsonSource(
                PINS_SOURCE,
                GeoJsonOptions().withCluster(true).withClusterRadius(44).withClusterMaxZoom(17)
                    // Count selected members, so the group whose tray is open lights up yellow.
                    .withClusterProperty(SEL, Expression.literal("+"), Expression.get(SEL))
            )
        )
        style.addSource(GeoJsonSource(DRAFT_SOURCE))
        style.addSource(GeoJsonSource(DRAFT_TAG_SOURCE))

        val inkHex = m.inkHex
        val mutedHex = m.mutedHex
        val signalHex = m.signalHex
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
        style.addLayer(
            SymbolLayer("kist-zone-tags", ZONE_TAGS_SOURCE).withProperties(
                PropertyFactory.iconImage(Expression.concat(Expression.literal(TAG_PREFIX), Expression.get("label"))),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconAnchor("bottom")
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
        style.addLayer(
            SymbolLayer(DIM_LAYER, DIM_SOURCE).withProperties(
                PropertyFactory.iconImage(DOT_DIM),
                PropertyFactory.iconAllowOverlap(true)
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
                    PropertyFactory.iconIgnorePlacement(true)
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
                    PropertyFactory.iconIgnorePlacement(true)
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
            style.getSourceAs<GeoJsonSource>(ZONE_TAGS_SOURCE)?.setGeoJson(
                FeatureCollection.fromFeatures(
                    c.zones.map { zone ->
                        // The tag sits on the north edge of the circle.
                        val north = zone.latitude + zone.radiusMeters / 110_540.0
                        Feature.fromGeometry(Point.fromLngLat(zone.longitude, north)).also {
                            it.addStringProperty("label", "@" + zone.name.uppercase())
                        }
                    }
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
        const val DRAFT_SOURCE = "kist-draft"
        const val DRAFT_TAG_SOURCE = "kist-draft-tag"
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

private fun markerColors(colors: KistColorTokens) = MapMarkers.Colors(
    canvas = colors.canvas.toArgb(),
    card = colors.card.toArgb(),
    ink = colors.ink.toArgb(),
    muted = colors.muted.toArgb(),
    find = colors.find.toArgb(),
    onKey = colors.onKey.toArgb(),
    signal = colors.signal.toArgb()
)

private val MapMarkers.inkHex: String get() = hexOf(colors.ink)
private val MapMarkers.mutedHex: String get() = hexOf(colors.muted)
private val MapMarkers.signalHex: String get() = hexOf(colors.signal)

@SuppressLint("DefaultLocale")
private fun hexOf(argb: Int) = String.format("#%06X", argb and 0xFFFFFF)

/**
 * Stand-in for JVM screenshot tests: canvas colour, a faint grid and the pins at their relative positions, so
 * the chrome around the map can be checked without the native renderer.
 */
@Composable
private fun MapPlaceholder(content: MapContent, colors: KistColorTokens, modifier: Modifier) {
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
