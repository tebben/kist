package io.github.tebben.kist.core.engine

/** Rate limits for the opt-in Android Geocoder: gentle enough for the free platform service. */
object GeocodePacing {
    /** At most one request per 1,5 s. */
    const val MIN_INTERVAL_MS = 1_500L
    private const val FIRST_BACKOFF_MS = 5_000L
    private const val MAX_BACKOFF_MS = 5 * 60_000L

    /** Pause after the [failures]-th consecutive error: 5 s, 10 s, 20 s, ... capped at 5 min. */
    fun backoffMs(failures: Int): Long {
        if (failures <= 0) return 0
        val shift = (failures - 1).coerceAtMost(16)
        return (FIRST_BACKOFF_MS shl shift).coerceAtMost(MAX_BACKOFF_MS)
    }
}
