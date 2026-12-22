package io.github.tebben.kist.location

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.ext.SdkExtensions
import android.provider.MediaStore
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import io.github.tebben.kist.core.model.MemoryFile

/**
 * The system photo picker for one or more photos, asking it to keep GPS tags in the picked photo (ADR 0013).
 *
 * By default the picker hands apps a copy with location stripped, whatever permissions the app holds, so
 * photos added with **img** never got a place. Newer pickers (Android 13+ with SDK extension 23, updated through
 * Google Play system updates) accept a request for location; the picker may ask the user, and their answer is
 * final. Older pickers ignore the extra and keep stripping, which is no worse than before.
 */
class PickPhotosWithLocation : ActivityResultContracts.PickMultipleVisualMedia(MemoryFile.MAX_PER_MEMORY) {

    override fun createIntent(context: Context, input: PickVisualMediaRequest): Intent =
        requestLocation(super.createIntent(context, input), platformPickerSupportsLocation())

    companion object {
        /** `MediaStore.EXTRA_REQUEST_LOCATION_METADATA_ACCESS`, newer than the compile SDK's android.jar. */
        const val EXTRA_REQUEST_LOCATION_METADATA_ACCESS = "android.provider.extra.REQUEST_LOCATION_METADATA_ACCESS"
        const val ACTION_SYSTEM_FALLBACK_PICK_IMAGES = "androidx.activity.result.contract.action.PICK_IMAGES"
        const val EXTRA_FALLBACK_REQUEST_LOCATION =
            "androidx.activity.result.contract.extra.PICK_IMAGES_REQUEST_LOCATION_METADATA_ACCESS"

        /** Adds the picker's "keep location" request to [intent]; other intents are returned unchanged. */
        fun requestLocation(intent: Intent, platformSupportsLocation: Boolean): Intent = intent.apply {
            when (action) {
                MediaStore.ACTION_PICK_IMAGES -> if (platformSupportsLocation) {
                    putExtra(EXTRA_REQUEST_LOCATION_METADATA_ACCESS, true)
                }
                // Play services backport of the picker on phones without the platform one.
                ACTION_SYSTEM_FALLBACK_PICK_IMAGES -> putExtra(EXTRA_FALLBACK_REQUEST_LOCATION, true)
            }
        }

        fun platformPickerSupportsLocation(): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                SdkExtensions.getExtensionVersion(Build.VERSION_CODES.TIRAMISU) >= 23
    }
}
