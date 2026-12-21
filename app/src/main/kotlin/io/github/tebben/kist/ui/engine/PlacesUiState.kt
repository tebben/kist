package io.github.tebben.kist.ui.engine

import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.core.model.PlaceStats

/** Everything the Places page in Settings shows (ADR 0013). */
data class PlacesUiState(
    val recordLocation: Boolean = false,
    val hasPermission: Boolean = false,
    /** ACCESS_MEDIA_LOCATION + photo library read: keep or recover the GPS of photos other apps share. */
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
