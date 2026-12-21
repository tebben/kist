package io.github.tebben.kist.core.data

/**
 * Finding the phone's own original of a shared photo (ADR 0013), so Kist can read the GPS tags that the sending
 * app's copy left out. Google Photos, chat apps and some galleries share through their own content provider and
 * decide themselves which bytes to send; Android's location redaction and Kist's `ACCESS_MEDIA_LOCATION` never
 * reach those copies. Pure string logic here; the MediaStore lookups live in [MediaStoreManager].
 */
object SharedPhotoOriginal {

    /**
     * The `content://media/...` image URI that a provider's share URI wraps, when it wraps one. Google Photos shares
     * local photos as `content://com.google.android.apps.photos.contentprovider/-1/1/content%3A%2F%2Fmedia%2F
     * external%2Fimages%2Fmedia%2F1234/ORIGINAL/NONE/...`: one path segment is the original, URL-encoded once.
     * [pathSegments] are already decoded (as `Uri.getPathSegments` returns them). Photo picker URIs are left out:
     * the picker keeps or strips GPS by its own request.
     */
    fun embeddedMediaStoreUri(authority: String?, pathSegments: List<String>): String? {
        if (authority == MEDIA_AUTHORITY) return null
        return pathSegments.firstNotNullOfOrNull { segment ->
            val candidate = if (segment.startsWith(MEDIA_PREFIX)) segment else decodeOnce(segment)
            candidate?.takeIf { it.startsWith(MEDIA_PREFIX) && IMAGE_ID.containsMatchIn(it) && "picker" !in it }
        }
    }

    /**
     * Whether a MediaStore photo found by its file name is the same photo as the shared copy. File names repeat
     * (`IMG_0001.jpg` from two phones), so the name alone is not enough: the byte size must match, or both must
     * carry the same EXIF capture time (a re-encoded or stripped copy changes the size but usually keeps the time).
     */
    fun sameByNameMatch(
        copySize: Long?,
        originalSize: Long?,
        copyTakenAt: String?,
        originalTakenAt: String?
    ): Boolean {
        if (copySize != null && copySize > 0 && copySize == originalSize) return true
        return !copyTakenAt.isNullOrBlank() && copyTakenAt == originalTakenAt
    }

    private fun decodeOnce(segment: String): String? =
        if ("%3A" in segment || "%3a" in segment) {
            runCatching { java.net.URLDecoder.decode(segment.replace("+", "%2B"), Charsets.UTF_8.name()) }.getOrNull()
        } else {
            null
        }

    private const val MEDIA_AUTHORITY = "media"
    private const val MEDIA_PREFIX = "content://media/"
    private val IMAGE_ID = Regex("/images/media/[0-9]+$")
}
