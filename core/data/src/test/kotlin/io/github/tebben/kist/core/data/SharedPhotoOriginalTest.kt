package io.github.tebben.kist.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Google Photos and chat-app shares: finding the phone's original so its GPS is not lost. */
class SharedPhotoOriginalTest {

    @Test
    fun `Google Photos share URI gives its wrapped MediaStore original`() {
        // Uri.getPathSegments decodes once, so the wrapped URI arrives as one plain segment.
        val segments = listOf("-1", "1", "content://media/external/images/media/1000012345", "ORIGINAL", "NONE", "image/jpeg", "123")
        assertEquals(
            "content://media/external/images/media/1000012345",
            SharedPhotoOriginal.embeddedMediaStoreUri("com.google.android.apps.photos.contentprovider", segments)
        )
    }

    @Test
    fun `a segment still URL encoded is decoded`() {
        val segments = listOf("-1", "1", "content%3A%2F%2Fmedia%2Fexternal%2Fimages%2Fmedia%2F42", "ORIGINAL")
        assertEquals(
            "content://media/external/images/media/42",
            SharedPhotoOriginal.embeddedMediaStoreUri("com.google.android.apps.photos.contentprovider", segments)
        )
    }

    @Test
    fun `cloud-only Photos items, other providers, videos and picker URIs give nothing`() {
        val cloud = listOf("-1", "2", "mediaKey%3A%2Flocal%253AAF1Qip", "ORIGINAL", "NONE", "image/jpeg")
        assertNull(SharedPhotoOriginal.embeddedMediaStoreUri("com.google.android.apps.photos.contentprovider", cloud))
        assertNull(SharedPhotoOriginal.embeddedMediaStoreUri("com.whatsapp.provider.media", listOf("item", "abc.jpg")))
        assertNull(
            SharedPhotoOriginal.embeddedMediaStoreUri("x", listOf("content://media/external/video/media/7"))
        )
        assertNull(
            SharedPhotoOriginal.embeddedMediaStoreUri("x", listOf("content://media/picker/0/com.android.providers.media.photopicker/media/5"))
        )
        assertNull(SharedPhotoOriginal.embeddedMediaStoreUri("media", listOf("external", "images", "media", "5")))
    }

    @Test
    fun `a photo found by name counts only with the same size or capture time`() {
        assertTrue(SharedPhotoOriginal.sameByNameMatch(2_000_000, 2_000_000, null, null))
        assertTrue(SharedPhotoOriginal.sameByNameMatch(900_000, 2_000_000, "2026:12:20 14:03:11", "2026:12:20 14:03:11"))
        // IMG_0001.jpg from another phone: other size, other time.
        assertFalse(SharedPhotoOriginal.sameByNameMatch(900_000, 2_000_000, "2026:12:20 14:03:11", "2025:06:01 09:00:00"))
        // A copy with no EXIF time and another size proves nothing.
        assertFalse(SharedPhotoOriginal.sameByNameMatch(900_000, 2_000_000, null, null))
    }
}
