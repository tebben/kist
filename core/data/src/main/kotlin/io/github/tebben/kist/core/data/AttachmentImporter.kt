package io.github.tebben.kist.core.data

import android.net.Uri
import io.github.tebben.kist.core.model.GeoMath
import io.github.tebben.kist.core.model.MemoryFile
import io.github.tebben.kist.core.model.MemoryKind

/** Copies picked or shared photos and files into the vault and reads their own date and place. */
internal class AttachmentImporter(private val mediaManager: MediaStoreManager) {

    /** The files of [uris] that could be copied, in order; an unsupported or unreadable one is left out. */
    fun import(uris: List<Uri>): List<MemoryFile> = uris.mapNotNull(::copy).mapIndexed { index, file -> file.copy(position = index) }

    private fun copy(uri: Uri): MemoryFile? {
        val attachment = mediaManager.describeAttachment(uri) ?: return null
        val relPath = mediaManager.copyUriToVault(uri, attachment.extension) ?: return null
        val exif = relPath.takeIf { attachment.kind == MemoryKind.IMAGE }?.let { readExif(uri, it) }
        return MemoryFile(
            id = 0,
            position = 0,
            kind = attachment.kind,
            relPath = relPath,
            name = attachment.displayName,
            modifiedIso = attachment.modifiedIso,
            takenAtIso = exif?.capturedDate?.let { date -> "${date}T${exif.capturedTime ?: "00:00"}:00" },
            latitude = exif?.latitude,
            longitude = exif?.longitude
        )
    }

    private fun readExif(uri: Uri, relPath: String): ExifContext? {
        val file = mediaManager.resolveMediaFile(relPath) ?: return null
        val own = ExifContextReader.read(file)
        // A shared copy without GPS (Google Photos, chat apps): the original's own tags, when the user allowed
        // Kist to look it up. The vault copy stays as shared; only the coordinates are kept.
        if (own.latitude != null) return own
        val (lat, lon) = mediaManager.sharedPhotoOriginalLocation(uri, file) ?: return own
        return own.copy(locationLabel = GeoMath.formatCoordinates(lat, lon), latitude = lat, longitude = lon)
    }

    /** Takes back copies whose memory could not be saved. */
    fun discard(files: List<MemoryFile>) = files.forEach { mediaManager.deleteMediaFile(it.relPath) }
}
