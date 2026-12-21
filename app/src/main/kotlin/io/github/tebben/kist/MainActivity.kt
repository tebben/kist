package io.github.tebben.kist

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.tebben.kist.lock.AppLock
import io.github.tebben.kist.reminders.ReminderScheduler
import io.github.tebben.kist.lock.DeviceAuth
import io.github.tebben.kist.ui.index.IndexApp
import io.github.tebben.kist.ui.index.IndexLockScreen
import io.github.tebben.kist.ui.theme.KistTheme
import io.github.tebben.kist.ui.theme.isDark
import io.github.tebben.kist.widget.QuickCaptureMode
import io.github.tebben.kist.widget.QuickCaptureRequest

class MainActivity : ComponentActivity() {

    private var pendingQuickCapture by mutableStateOf<QuickCaptureRequest?>(null)
    private var pendingOpenMemory by mutableStateOf<Long?>(null)
    private lateinit var appLock: AppLock
    private var authCancel: CancellationSignal? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // A recreated activity (rotation, process restore) must not re-open the camera.
        if (savedInstanceState == null) {
            pendingQuickCapture = parseQuickCaptureIntent(intent)
            pendingOpenMemory = parseOpenMemoryIntent(intent)
        }

        val container = (application as KistApplication).container
        container.syncApplicationNightMode()
        appLock = container.appLock
        val initialDark = when (container.themeMode.value) {
            io.github.tebben.kist.ui.theme.ThemeMode.DARK -> true
            io.github.tebben.kist.ui.theme.ThemeMode.LIGHT -> false
            io.github.tebben.kist.ui.theme.ThemeMode.SYSTEM ->
                (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
        window.decorView.setBackgroundColor(windowBackground(initialDark))
        setContent {
            val themeMode by container.themeMode.collectAsState()
            val darkTheme = themeMode.isDark()
            LaunchedEffect(darkTheme) {
                window.decorView.setBackgroundColor(windowBackground(darkTheme))
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }
            KistTheme(darkTheme = darkTheme) {
                val lock by appLock.state.collectAsState()
                val focusManager = LocalFocusManager.current
                LaunchedEffect(lock.locked) {
                    if (lock.locked) focusManager.clearFocus(force = true)
                }
                LaunchedEffect(lock.active) {
                    // Keep the vault out of the Recents thumbnail while the lock is on (Android 13+).
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(!lock.active)
                }
                // The app stays composed under the lock so drafts, scroll and open sheets survive; it just isn't drawn.
                Box(
                    modifier = if (lock.locked) {
                        Modifier.graphicsLayer { alpha = 0f }.clearAndSetSemantics { }
                    } else {
                        Modifier
                    }
                ) {
                    // A widget shortcut and a tapped reminder both wait until Kist is unlocked.
                    val quickCapture = if (lock.locked) null else pendingQuickCapture
                    val openMemoryId = if (lock.locked) null else pendingOpenMemory
                    IndexApp(
                        container = container,
                        darkTheme = darkTheme,
                        quickCapture = quickCapture,
                        onConsumeQuickCapture = { pendingQuickCapture = null },
                        openMemoryId = openMemoryId,
                        onConsumeOpenMemory = { pendingOpenMemory = null }
                    )
                }
                if (lock.locked) {
                    // A dialog window, so it also covers Settings, the memory page and other open sheets.
                    Dialog(
                        onDismissRequest = {},
                        properties = DialogProperties(
                            dismissOnBackPress = false,
                            dismissOnClickOutside = false,
                            usePlatformDefaultWidth = false,
                            decorFitsSystemWindows = false
                        )
                    ) {
                        IndexLockScreen(state = lock, darkTheme = darkTheme, onUnlock = ::promptUnlock, onLeave = { moveTaskToBack(true) })
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        appLock.onForegrounded()
    }

    override fun onResume() {
        super.onResume()
        if (appLock.consumeAutoPrompt()) promptUnlock()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) appLock.onBackgrounded()
    }

    override fun onDestroy() {
        authCancel?.cancel()
        authCancel = null
        super.onDestroy()
    }

    /**
     * Every in-app hand-off (camera, gallery, file picker, PDF viewer, calendar) goes through here, including
     * Activity Result launchers and plain `startActivity`, so the lock gives those a grace period.
     */
    @Deprecated("Overridden only to notice hand-offs; callers use the Activity Result API.")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        appLock.markHandoff()
        @Suppress("DEPRECATION")
        super.startActivityForResult(intent, requestCode, options)
    }

    private fun promptUnlock() {
        if (!appLock.isLocked || appLock.state.value.authenticating) return
        appLock.onAuthStarted()
        authCancel = DeviceAuth.authenticate(this) { result ->
            authCancel = null
            appLock.onAuthResult(result)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parseQuickCaptureIntent(intent)?.let { pendingQuickCapture = it }
        parseOpenMemoryIntent(intent)?.let { pendingOpenMemory = it }
    }

    /** A tapped reminder notification (see `ReminderScheduler`). */
    private fun parseOpenMemoryIntent(intent: Intent?): Long? {
        if (intent?.action != ReminderScheduler.ACTION_OPEN_MEMORY) return null
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
        return intent.getLongExtra(ReminderScheduler.EXTRA_MEMORY_ID, -1L).takeIf { it >= 0 }
    }

    /** Home-screen widget shortcut; ignored when the task is relaunched from Recents with the old intent. */
    private fun parseQuickCaptureIntent(intent: Intent?): QuickCaptureRequest? {
        if (intent == null) return null
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
        return QuickCaptureMode.fromAction(intent.action)?.let { QuickCaptureRequest(it) }
    }
}

/** The window colour behind the first frame, so a cold start does not flash another background. */
private fun windowBackground(dark: Boolean): Int = if (dark) 0xFF161614.toInt() else 0xFFF7F7F4.toInt()
