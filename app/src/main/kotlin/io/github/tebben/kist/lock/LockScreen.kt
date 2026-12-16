package io.github.tebben.kist.lock

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.ui.components.ActivityMeter
import io.github.tebben.kist.ui.components.DotMatrixText
import io.github.tebben.kist.ui.components.Led
import io.github.tebben.kist.ui.theme.LocalKistColors

/**
 * Full-screen K.01 lock: the near-black display reads `LOCKED` in dot matrix, with one neutral **unlock** key
 * on the keybed. The LED blinks orange (working) while the system prompt is open. Back leaves Kist.
 */
@Composable
fun LockScreen(
    state: AppLockState,
    onUnlock: () -> Unit,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    BackHandler(onBack = onLeave)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(colors.display)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("KIST · APP LOCK", style = MaterialTheme.typography.labelSmall, color = colors.displayMuted)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (state.authenticating) "CHECKING" else "SEALED",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.displayMuted
                    )
                    Led(
                        color = if (state.authenticating) colors.signal else colors.displayMuted,
                        blinking = state.authenticating
                    )
                }
            }
            DotMatrixText(
                text = "LOCKED",
                lit = colors.displayInk,
                unlit = colors.displayDim,
                pitch = 6.dp,
                accentLastDot = colors.signal
            )
            Text(
                text = "VAULT ON THIS PHONE ONLY · NOTHING LEAVES IT",
                style = MaterialTheme.typography.labelSmall,
                color = colors.displayMuted
            )
            ActivityMeter(busy = state.authenticating, color = colors.signal, modifier = Modifier.fillMaxWidth())
        }

        Spacer(Modifier.weight(1f))

        Text(
            text = state.message?.uppercase() ?: "FINGERPRINT, FACE OR SCREEN LOCK",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
            modifier = Modifier.padding(bottom = 10.dp, start = 2.dp)
        )
        val shape = RoundedCornerShape(8.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(shape)
                .background(colors.chipActiveBg)
                .border(1.dp, colors.chipActiveBg, shape)
                .clickable(enabled = !state.authenticating, role = Role.Button, onClick = onUnlock)
                .semantics { contentDescription = "Unlock Kist" },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (state.authenticating) "waiting…" else "unlock",
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 15.sp),
                color = colors.chipActiveInk,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
