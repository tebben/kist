package io.github.tebben.kist

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.tebben.kist.ui.KistApp
import io.github.tebben.kist.ui.theme.KistTheme
import io.github.tebben.kist.widget.QuickCaptureMode
import io.github.tebben.kist.widget.QuickCaptureRequest

/** Pending intake payload forwarded from Android's `ACTION_SEND` Share Sheet. */
data class SharedIntakePayload(
    val text: String? = null,
    val imageUri: Uri? = null,
    val id: Long = System.nanoTime()
)

class MainActivity : ComponentActivity() {

    private var pendingShare by mutableStateOf<SharedIntakePayload?>(null)
    private var pendingQuickCapture by mutableStateOf<QuickCaptureRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingShare = parseShareIntent(intent)
        // A recreated activity (rotation, process restore) must not re-open the camera.
        if (savedInstanceState == null) pendingQuickCapture = parseQuickCaptureIntent(intent)

        val container = (application as KistApplication).container
        setContent {
            KistTheme {
                KistApp(
                    container = container,
                    sharedIntake = pendingShare,
                    onConsumeSharedIntake = { pendingShare = null },
                    quickCapture = pendingQuickCapture,
                    onConsumeQuickCapture = { pendingQuickCapture = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parseShareIntent(intent)?.let { pendingShare = it }
        parseQuickCaptureIntent(intent)?.let { pendingQuickCapture = it }
    }

    /** Home-screen widget shortcut; ignored when the task is relaunched from Recents with the old intent. */
    private fun parseQuickCaptureIntent(intent: Intent?): QuickCaptureRequest? {
        if (intent == null) return null
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
        return QuickCaptureMode.fromAction(intent.action)?.let { QuickCaptureRequest(it) }
    }

    @Suppress("DEPRECATION")
    private fun parseShareIntent(intent: Intent?): SharedIntakePayload? {
        if (intent?.action != Intent.ACTION_SEND) return null
        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.takeIf { it.isNotEmpty() }
        val sharedUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        return if (sharedText != null || sharedUri != null) {
            SharedIntakePayload(text = sharedText, imageUri = sharedUri)
        } else {
            null
        }
    }
}
