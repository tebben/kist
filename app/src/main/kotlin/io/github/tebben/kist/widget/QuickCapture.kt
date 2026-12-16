package io.github.tebben.kist.widget

import android.content.Context
import android.content.Intent
import io.github.tebben.kist.MainActivity

/**
 * Home-screen widget shortcuts into the Stream composer (roadmap 3.3). Images are never typed by the user:
 * whether a shot is a photo, screenshot, receipt, or document is detected after saving.
 */
enum class QuickCaptureMode(val action: String, private val legacyActions: Set<String> = emptySet()) {
    /** Focus the Stream composer with the keyboard open. */
    NOTE("io.github.tebben.kist.action.QUICK_NOTE"),

    /** Open the camera and attach the shot to the composer. */
    CAMERA(
        "io.github.tebben.kist.action.QUICK_CAMERA",
        // Widgets placed before automatic image-type detection still carry the old PHOTO / RECEIPT actions.
        legacyActions = setOf("io.github.tebben.kist.action.QUICK_PHOTO", "io.github.tebben.kist.action.QUICK_RECEIPT")
    ),

    /** Open the system photo picker and attach the chosen image to the composer. */
    GALLERY("io.github.tebben.kist.action.QUICK_GALLERY");

    fun launchIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(action)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    companion object {
        fun fromAction(action: String?): QuickCaptureMode? =
            entries.firstOrNull { it.action == action || action in it.legacyActions }
    }
}

/** One-shot request forwarded from the widget into `KistApp`; [id] makes repeated taps distinct. */
data class QuickCaptureRequest(
    val mode: QuickCaptureMode,
    val id: Long = System.nanoTime()
)
