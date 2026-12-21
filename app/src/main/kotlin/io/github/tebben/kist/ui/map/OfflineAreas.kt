package io.github.tebben.kist.ui.map

import android.content.Context
import io.github.tebben.kist.core.data.MapSettings
import io.github.tebben.kist.core.model.GeoBounds
import io.github.tebben.kist.core.model.MapGeo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition

/**
 * Areas saved for offline use (ADR 0017). Each save downloads OpenFreeMap tiles for the area on screen into
 * MapLibre's offline database, capped at [MapGeo.MAX_OFFLINE_TILES] per download as OpenFreeMap asks. With
 * online tiles off the map then shows saved areas without any network request.
 */
class OfflineAreas(private val context: Context, private val settings: MapSettings) {

    data class State(
        val areaCount: Int = 0,
        val bytes: Long = 0,
        /** 0..1 while a save runs, `null` otherwise. */
        val progress: Float? = null,
        val error: String? = null
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val manager: OfflineManager by lazy {
        MapLibre.getInstance(context.applicationContext)
        OfflineManager.getInstance(context.applicationContext)
    }

    /** Re-reads how many areas are saved and their size. */
    fun refresh() {
        manager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) {
                // An area saved before the style moved into the database points at a file the downloader could
                // never read: it holds nothing, so it is dropped instead of being counted.
                val (dead, regions) = offlineRegions.orEmpty().partition { region ->
                    (region.definition as? OfflineTilePyramidRegionDefinition)?.styleURL?.startsWith("file://") == true
                }
                dead.forEach { region ->
                    region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                        override fun onDelete() = Unit
                        override fun onError(error: String) = Unit
                    })
                }
                settings.setHasSavedAreas(regions.isNotEmpty())
                if (regions.isEmpty()) {
                    _state.value = _state.value.copy(areaCount = 0, bytes = 0)
                    return
                }
                var pending = regions.size
                var total = 0L
                regions.forEach { region ->
                    region.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
                        override fun onStatus(status: OfflineRegionStatus?) {
                            total += status?.completedResourceSize ?: 0
                            if (--pending == 0) _state.value = _state.value.copy(areaCount = regions.size, bytes = total)
                        }

                        override fun onError(error: String?) {
                            if (--pending == 0) _state.value = _state.value.copy(areaCount = regions.size, bytes = total)
                        }
                    })
                }
            }

            override fun onError(error: String) {
                _state.value = _state.value.copy(error = error)
            }
        })
    }

    /**
     * Saves [bounds] from zoom 0 to the deepest zoom that fits the tile cap. Returns false (and does nothing)
     * when the area is too large for one download; the caller asks the user to zoom in.
     */
    fun save(bounds: GeoBounds, styleJson: String): Boolean {
        val maxZoom = MapGeo.offlineMaxZoom(bounds) ?: return false
        // The downloader only fetches a style over http(s), and Kist's style is built on the phone. So the style is
        // put into MapLibre's own database under a name that resolves nowhere; the download finds it there and
        // never asks the network for it. Tiles, glyphs and sprites then come from the URLs the style names.
        val now = System.currentTimeMillis() / 1000
        manager.putResourceWithUrl(OFFLINE_STYLE_URL, styleJson.toByteArray(Charsets.UTF_8), now, now + STYLE_KEEP_SECONDS, null, false)
        val definition = OfflineTilePyramidRegionDefinition(
            OFFLINE_STYLE_URL,
            LatLngBounds.from(bounds.north, bounds.east, bounds.south, bounds.west),
            0.0,
            maxZoom.toDouble(),
            context.resources.displayMetrics.density
        )
        _state.value = _state.value.copy(progress = 0f, error = null)
        manager.createOfflineRegion(definition, ByteArray(0), object : OfflineManager.CreateOfflineRegionCallback {
            override fun onCreate(offlineRegion: OfflineRegion) {
                offlineRegion.setObserver(object : OfflineRegion.OfflineRegionObserver {
                    override fun onStatusChanged(status: OfflineRegionStatus) {
                        val required = status.requiredResourceCount.coerceAtLeast(1)
                        if (status.isComplete) {
                            offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                            _state.value = _state.value.copy(progress = null)
                            refresh()
                        } else {
                            _state.value = _state.value.copy(progress = status.completedResourceCount.toFloat() / required)
                        }
                    }

                    override fun onError(error: OfflineRegionError) {
                        // A download that cannot even start must not sit at 0 % for ever.
                        val stuck = (_state.value.progress ?: 0f) == 0f
                        if (stuck) offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                        _state.value = _state.value.copy(progress = if (stuck) null else _state.value.progress, error = error.message)
                    }

                    override fun mapboxTileCountLimitExceeded(limit: Long) {
                        offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                        _state.value = _state.value.copy(progress = null, error = "Area too large")
                    }
                })
                offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE)
            }

            override fun onError(error: String) {
                _state.value = _state.value.copy(progress = null, error = error)
            }
        })
        return true
    }

    /** Deletes every saved area and the cache of tiles seen while browsing online. */
    fun deleteAll() {
        manager.resetDatabase(object : OfflineManager.FileSourceCallback {
            override fun onSuccess() {
                settings.setHasSavedAreas(false)
                _state.value = State()
            }

            override fun onError(message: String) {
                _state.value = _state.value.copy(error = message)
            }
        })
    }

    private companion object {
        /** `.invalid` never resolves (RFC 2606): the style under this name can only come from the database. */
        const val OFFLINE_STYLE_URL = "https://offline-style.kist.invalid/style.json"
        const val STYLE_KEEP_SECONDS = 20L * 365 * 24 * 3600
    }
}
