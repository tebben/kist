package io.github.tebben.kist.core.data

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import io.github.tebben.kist.core.model.PlaceLabelFormat
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Street-level place names from Android's platform [Geocoder] (opt-in, ADR 0013).
 *
 * PRIVACY: [streetLabel] takes two numbers and nothing else. The platform geocoder (on a Pixel, Google Play
 * services) receives only that latitude/longitude pair. No note text, OCR, image, file name or id is ever
 * passed in here, and this class must never gain a parameter that could carry one.
 */
class PlatformGeocoder(context: Context) {
    private val appContext = context.applicationContext

    /** `false` on phones without a geocoding backend (e.g. de-Googled ROMs); the offline index still works. */
    val isAvailable: Boolean get() = Geocoder.isPresent()

    /**
     * Street, area, town and country for one coordinate pair, or `null` when nothing is known there.
     * Throws [IOException] when the service is unreachable or refuses (rate limit); callers back off.
     */
    suspend fun streetLabel(latitude: Double, longitude: Double): String? {
        val geocoder = Geocoder(appContext, Locale.getDefault())
        val address = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            suspendCancellableCoroutine { cont ->
                geocoder.getFromLocation(latitude, longitude, 1, object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) {
                        if (cont.isActive) cont.resume(addresses.firstOrNull())
                    }

                    override fun onError(errorMessage: String?) {
                        if (cont.isActive) cont.resumeWithException(IOException(errorMessage ?: "Geocoder error"))
                    }
                })
            }
        } else {
            @Suppress("DEPRECATION")
            geocoder.getFromLocation(latitude, longitude, 1)?.firstOrNull()
        } ?: return null
        return PlaceLabelFormat.street(
            thoroughfare = address.thoroughfare,
            subLocality = address.subLocality,
            locality = address.locality ?: address.subAdminArea,
            countryCode = address.countryCode
        )
    }
}
