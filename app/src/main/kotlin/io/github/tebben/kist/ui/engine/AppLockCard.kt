package io.github.tebben.kist.ui.engine

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.lock.AppLockState
import io.github.tebben.kist.lock.LockTimeout
import io.github.tebben.kist.ui.components.KeyCap
import io.github.tebben.kist.ui.components.Led
import io.github.tebben.kist.ui.theme.LocalKistColors

/** Local Engine **Security** card: App lock on/off and how long Kist may stay in the background before it locks. */
@Composable
fun AppLockCard(
    state: AppLockState,
    isDevBuild: Boolean,
    onSetEnabled: (Boolean) -> Unit,
    onSetTimeout: (LockTimeout) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("APP LOCK", style = MaterialTheme.typography.labelSmall, color = colors.ink, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = statusLabel(state),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    fontWeight = FontWeight.Bold
                )
                Led(color = if (state.active) colors.ledGreen else colors.border)
            }
        }
        Text(
            text = if (state.deviceSecure) {
                "Asks for your fingerprint, face or screen lock when you open Kist or come back to it."
            } else {
                "Set a PIN, pattern or password in Android settings first. Kist unlocks with the phone's own lock."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(true to "on", false to "off").forEach { (value, label) ->
                KeyCap(
                    color = colors.signal,
                    armed = state.enabled == value,
                    onClick = { onSetEnabled(value) },
                    enabled = state.deviceSecure || !value,
                    modifier = Modifier.weight(1f).height(42.dp),
                    showLed = false
                ) { ink ->
                    Text(label, style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
                }
            }
        }

        HorizontalDivider(thickness = 1.dp, color = colors.border)
        Text("LOCK AFTER LEAVING", style = MaterialTheme.typography.labelSmall, color = colors.muted)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LockTimeout.entries.forEach { timeout ->
                KeyCap(
                    color = colors.signal,
                    armed = state.enabled && state.timeout == timeout,
                    onClick = { onSetTimeout(timeout) },
                    enabled = state.enabled,
                    modifier = Modifier.weight(1f).height(38.dp),
                    showLed = false
                ) { ink ->
                    Text(timeout.label, style = MaterialTheme.typography.labelSmall, color = ink, fontWeight = FontWeight.Bold)
                }
            }
        }
        Text(
            text = buildString {
                append("CAMERA, PICKERS AND VIEWERS GET 5 MIN")
                if (isDevBuild) append(" · DEV BUILD: OFF BY DEFAULT")
            },
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted
        )
    }
}

private fun statusLabel(state: AppLockState): String = when {
    !state.deviceSecure -> "NO SCREEN LOCK"
    !state.enabled -> "OFF"
    else -> "ON · BIOMETRIC + PIN"
}
