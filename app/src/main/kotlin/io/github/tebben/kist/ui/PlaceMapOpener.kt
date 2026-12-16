package io.github.tebben.kist.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import java.util.Locale

/**
 * Opens a memory's coordinates in whatever maps app the user has, only when they tap **MAP**. The `geo:` link
 * carries the two numbers and nothing else from the memory.
 */
object PlaceMapOpener {
    fun open(context: Context, latitude: Double, longitude: Double) {
        val point = String.format(Locale.ROOT, "%.6f,%.6f", latitude, longitude)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:$point?q=$point"))
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No maps app installed", Toast.LENGTH_SHORT).show()
        }
    }
}
