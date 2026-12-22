package io.github.tebben.kist.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import io.github.tebben.kist.core.model.LocationSource
import io.github.tebben.kist.core.model.MemoryLocation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors
import kotlin.coroutines.resume

/**
 * The phone's location from the platform [LocationManager] only (no Play services SDK, ADR 0001). Works with
 * "approximate" permission too, which Android serves as a coarse (about 2 km) fix. Nothing is sent anywhere.
 */
class DeviceLocator(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(LocationManager::class.java)
    private val executor = Executors.newSingleThreadExecutor()

    fun hasPermission(): Boolean = PERMISSIONS.any {
        ContextCompat.checkSelfPermission(appContext, it) == PackageManager.PERMISSION_GRANTED
    }

    /** Instant cached platform fix (up to 24 h old) for centering the map without waiting for GPS lock. */
    @SuppressLint("MissingPermission")
    fun cachedLocation(): MemoryLocation? {
        if (!hasPermission() || manager == null || !LocationManagerCompat.isLocationEnabled(manager)) return null
        return lastKnown(maxAgeMs = 24 * 60 * 60_000L)?.toMemoryLocation()
    }

    /** A fresh fix within [timeoutMs], else one from the last few minutes, else `null`. */
    @SuppressLint("MissingPermission")
    suspend fun currentLocation(timeoutMs: Long = 10_000): MemoryLocation? {
        if (!hasPermission() || manager == null || !LocationManagerCompat.isLocationEnabled(manager)) return null
        val provider = bestProvider() ?: return null
        val recent = lastKnown(maxAgeMs = 2 * 60_000L)
        if (recent != null && (recent.accuracy <= 50f || provider == LocationManager.NETWORK_PROVIDER)) {
            return recent.toMemoryLocation()
        }
        val fresh = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Location?> { cont ->
                val signal = CancellationSignal()
                cont.invokeOnCancellation { signal.cancel() }
                runCatching {
                    LocationManagerCompat.getCurrentLocation(manager, provider, signal, executor) { location ->
                        if (cont.isActive) cont.resume(location)
                    }
                }.onFailure { if (cont.isActive) cont.resume(null) }
            }
        }
        return (fresh ?: lastKnown(maxAgeMs = MAX_FALLBACK_AGE_MS))?.toMemoryLocation()
    }

    private fun bestProvider(): String? {
        val enabled = runCatching { manager?.getProviders(true).orEmpty() }.getOrDefault(emptyList())
        val fine = ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val order = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            if (fine) add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }
        return order.firstOrNull { it in enabled }
    }

    @SuppressLint("MissingPermission")
    private fun lastKnown(maxAgeMs: Long): Location? {
        val now = SystemClock.elapsedRealtimeNanos()
        return runCatching { manager?.getProviders(true).orEmpty() }.getOrDefault(emptyList())
            .mapNotNull { runCatching { manager?.getLastKnownLocation(it) }.getOrNull() }
            .filter { (now - it.elapsedRealtimeNanos) / 1_000_000 <= maxAgeMs }
            .let(::freshestFix)
    }

    /**
     * The newest fix, or a more accurate one from about the same moment. Never trades recency for accuracy across
     * hours: a sharp GPS fix from this morning is the wrong place, a rough network fix from a minute ago is not.
     */
    private fun freshestFix(fixes: List<Location>): Location? {
        val newest = fixes.maxOfOrNull { it.elapsedRealtimeNanos } ?: return null
        return fixes
            .filter { newest - it.elapsedRealtimeNanos <= SAME_MOMENT_NS }
            .minByOrNull { if (it.hasAccuracy()) it.accuracy else Float.MAX_VALUE }
    }

    private fun Location.toMemoryLocation() = MemoryLocation(
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = if (hasAccuracy()) accuracy.toDouble() else null,
        source = LocationSource.DEVICE
    )

    companion object {
        /** A new memory gets no place rather than the one you were at half an hour ago. */
        private const val MAX_FALLBACK_AGE_MS = 3 * 60_000L
        private const val SAME_MOMENT_NS = 2 * 60_000_000_000L
        val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    }
}
