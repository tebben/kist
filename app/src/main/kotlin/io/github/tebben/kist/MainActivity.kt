package io.github.tebben.kist

import android.content.Intent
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

class MainActivity : ComponentActivity() {

    private var pendingQuickCapture by mutableStateOf<QuickCaptureRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // A recreated activity (rotation, process restore) must not re-open the camera.
        if (savedInstanceState == null) pendingQuickCapture = parseQuickCaptureIntent(intent)

        val container = (application as KistApplication).container
        setContent {
            KistTheme {
                KistApp(
                    container = container,
                    quickCapture = pendingQuickCapture,
                    onConsumeQuickCapture = { pendingQuickCapture = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parseQuickCaptureIntent(intent)?.let { pendingQuickCapture = it }
    }

    /** Home-screen widget shortcut; ignored when the task is relaunched from Recents with the old intent. */
    private fun parseQuickCaptureIntent(intent: Intent?): QuickCaptureRequest? {
        if (intent == null) return null
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
        return QuickCaptureMode.fromAction(intent.action)?.let { QuickCaptureRequest(it) }
    }
}
