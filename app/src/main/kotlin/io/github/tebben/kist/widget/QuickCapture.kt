package io.github.tebben.kist.widget

import android.content.Context
import android.content.Intent
import io.github.tebben.kist.MainActivity

/** Home-screen widget shortcuts into the Stream composer (roadmap 3.3). */
enum class QuickCaptureMode(val action: String) {
    /** Focus the Stream composer with the keyboard open. */
    NOTE("io.github.tebben.kist.action.QUICK_NOTE"),

    /** Open the camera; the shot is attached to the composer as a photo. */
    PHOTO("io.github.tebben.kist.action.QUICK_PHOTO"),

    /** Open the camera; the shot is attached to the composer as a receipt (OCR on save). */
    RECEIPT("io.github.tebben.kist.action.QUICK_RECEIPT");

    fun launchIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(action)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    companion object {
        fun fromAction(action: String?): QuickCaptureMode? = entries.firstOrNull { it.action == action }
    }
}

/** One-shot request forwarded from the widget into `KistApp`; [id] makes repeated taps distinct. */
data class QuickCaptureRequest(
    val mode: QuickCaptureMode,
    val id: Long = System.nanoTime()
)
