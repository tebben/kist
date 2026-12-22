package io.github.tebben.kist.ui.index

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import io.github.tebben.kist.core.model.MemoryFile
import io.github.tebben.kist.location.PickPhotosWithLocation
import java.io.File

/** Where photos and files come from: the camera (one shot each time), the photo picker and the file picker. */
internal class AttachmentPicker(val camera: () -> Unit, val photos: () -> Unit, val files: () -> Unit)

/** [onPicked] gets what the user took or picked, in the order they picked it; it is not called when they went back. */
@Composable
internal fun rememberAttachmentPicker(onPicked: (List<Uri>) -> Unit): AttachmentPicker {
    val context = LocalContext.current
    val deliver by rememberUpdatedState(onPicked)
    var shot by rememberSaveable { mutableStateOf<Uri?>(null) }
    val photos = rememberLauncherForActivityResult(PickPhotosWithLocation()) { if (it.isNotEmpty()) deliver(it) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) deliver(it) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val uri = shot
        if (taken && uri != null) deliver(listOf(uri))
    }
    return remember(photos, files, camera) {
        AttachmentPicker(
            camera = { newCameraFile(context).let { shot = it; camera.launch(it) } },
            photos = {
                photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly, isOrderedSelection = true))
            },
            files = { files.launch(arrayOf("application/pdf", "text/plain", "text/markdown", "image/*")) }
        )
    }
}

private const val CAMERA_FILE_PREFIX = "capture_"

private fun newCameraFile(context: Context): Uri {
    val dir = File(context.cacheDir, "camera").apply { mkdirs() }
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(dir, "$CAMERA_FILE_PREFIX${System.currentTimeMillis()}.jpg"))
}

/** A photo just taken in Kist, so the phone is still where it was taken. */
internal fun isInAppCameraUri(uri: Uri): Boolean = uri.lastPathSegment?.startsWith(CAMERA_FILE_PREFIX) == true

/** [added] after [current], each once and no more than a memory holds; the second value counts what did not fit. */
internal fun <T> withinLimit(current: List<T>, added: List<T>): Pair<List<T>, Int> {
    val all = (current + added).distinct()
    return all.take(MemoryFile.MAX_PER_MEMORY) to (all.size - MemoryFile.MAX_PER_MEMORY).coerceAtLeast(0)
}

/** Says what was left out, or `null` when everything was kept. */
internal fun overLimitWords(left: Int): String? =
    if (left == 0) null else "A memory holds ${MemoryFile.MAX_PER_MEMORY} photos and files. The other $left ${if (left == 1) "was" else "were"} left out."

/** Says how many files could not be copied, or `null`. */
internal fun missedWords(missed: Int): String? = when (missed) {
    0 -> null
    1 -> "One file could not be read and was left out."
    else -> "$missed files could not be read and were left out."
}

/** Keeps picked files over a restart of the screen; a list of [Uri] cannot be saved as it is. */
internal val UriListSaver = listSaver<List<Uri>, String>(save = { list -> list.map(Uri::toString) }, restore = { list -> list.map(Uri::parse) })
