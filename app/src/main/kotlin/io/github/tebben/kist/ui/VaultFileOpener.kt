package io.github.tebben.kist.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/**
 * Hands a vault file (PDF, text, Markdown) to an on-device viewer app via a read-only, per-intent
 * `FileProvider` grant. The file stays in `filesDir/media/`; nothing leaves the device.
 */
object VaultFileOpener {

    fun open(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mimeFor(file))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No app installed that can open .${file.extension} files", Toast.LENGTH_SHORT).show()
        }
    }

    private fun mimeFor(file: File): String = when (file.extension.lowercase()) {
        "pdf" -> "application/pdf"
        "md" -> "text/markdown"
        else -> "text/plain"
    }
}
