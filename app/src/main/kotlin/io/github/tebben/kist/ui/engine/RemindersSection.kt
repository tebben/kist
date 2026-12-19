package io.github.tebben.kist.ui.engine

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.tebben.kist.KistContainer
import io.github.tebben.kist.core.engine.PlannedReminder
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.ui.theme.LocalKistColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Local Engine **11 Reminders**: wires [RemindersCard] to settings, the notification permission and the scheduler. */
@Composable
fun RemindersSection(container: KistContainer, number: String) {
    val context = LocalContext.current
    val colors = LocalKistColors.current
    val scheduler = container.reminderScheduler
    val settings by scheduler.settings.state.collectAsStateWithLifecycle()
    val vaultVersion by container.repository.changes.collectAsStateWithLifecycle()
    var canNotify by remember { mutableStateOf(scheduler.canPostNotifications()) }
    var exact by remember { mutableStateOf(scheduler.canScheduleExact()) }
    var upcoming by remember { mutableStateOf<List<PlannedReminder>>(emptyList()) }
    var resumeKey by remember { mutableIntStateOf(0) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        canNotify = scheduler.canPostNotifications()
        exact = scheduler.canScheduleExact()
        resumeKey++
    }
    LaunchedEffect(settings, vaultVersion, resumeKey) {
        upcoming = if (settings.enabled) withContext(Dispatchers.IO) { scheduler.upcoming() } else emptyList()
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        canNotify = granted && scheduler.canPostNotifications()
        // On even when refused: the card then says Android blocks it, with a way to settings.
        scheduler.settings.setEnabled(true, KistClock.now())
    }

    val state = RemindersUiState(
        enabled = settings.enabled,
        timing = settings.timing,
        upcoming = upcoming,
        mutedCount = settings.muted.size,
        canNotify = canNotify,
        exactTiming = exact
    )
    EngineSection(
        number = number,
        title = "REMINDERS",
        led = if (state.enabled && canNotify) colors.ledGreen else colors.muted,
        value = when {
            !state.enabled -> "OFF"
            !canNotify -> "BLOCKED"
            else -> upcoming.firstOrNull()?.let { "NEXT ${it.at.toLocalDate()}" } ?: "ON"
        },
        valueColor = if (state.enabled && !canNotify) colors.signal else null
    ) {
        RemindersCard(
            state = state,
            onSetEnabled = { on ->
                if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !scheduler.canPostNotifications()) {
                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    scheduler.settings.setEnabled(on, KistClock.now())
                }
            },
            onSetTiming = scheduler.settings::setTiming,
            onOpenNotificationSettings = {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    )
                }
            },
            onAllowExactTiming = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
                        )
                    }
                }
            },
            onUnmuteAll = { settings.muted.forEach { scheduler.settings.setMuted(it, false) } }
        )
    }
}
