package io.github.tebben.kist.location

import android.content.Intent
import android.provider.MediaStore
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.location.PickPhotosWithLocation.Companion.ACTION_SYSTEM_FALLBACK_PICK_IMAGES
import io.github.tebben.kist.location.PickPhotosWithLocation.Companion.EXTRA_FALLBACK_REQUEST_LOCATION
import io.github.tebben.kist.location.PickPhotosWithLocation.Companion.EXTRA_REQUEST_LOCATION_METADATA_ACCESS
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The **img** picker must ask to keep GPS tags; without it the picker strips them (the "no place" bug). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class PickPhotosWithLocationTest {

    @Test
    fun `platform picker asks to keep location when it can`() {
        val intent = PickPhotosWithLocation.requestLocation(Intent(MediaStore.ACTION_PICK_IMAGES), platformSupportsLocation = true)
        assertTrue(intent.getBooleanExtra(EXTRA_REQUEST_LOCATION_METADATA_ACCESS, false))
    }

    @Test
    fun `older platform picker gets no unknown extra`() {
        val intent = PickPhotosWithLocation.requestLocation(Intent(MediaStore.ACTION_PICK_IMAGES), platformSupportsLocation = false)
        assertFalse(intent.hasExtra(EXTRA_REQUEST_LOCATION_METADATA_ACCESS))
    }

    @Test
    fun `play services fallback picker gets its own request`() {
        val intent = PickPhotosWithLocation.requestLocation(Intent(ACTION_SYSTEM_FALLBACK_PICK_IMAGES), platformSupportsLocation = false)
        assertTrue(intent.getBooleanExtra(EXTRA_FALLBACK_REQUEST_LOCATION, false))
    }

    @Test
    fun `extra names match the platform and androidx picker`() {
        assertEquals("android.provider.extra.REQUEST_LOCATION_METADATA_ACCESS", EXTRA_REQUEST_LOCATION_METADATA_ACCESS)
        // The real contract still builds an image-only picker intent.
        val intent = PickPhotosWithLocation().createIntent(
            ApplicationProvider.getApplicationContext(),
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
        assertEquals(MediaStore.ACTION_PICK_IMAGES, intent.action)
    }
}
