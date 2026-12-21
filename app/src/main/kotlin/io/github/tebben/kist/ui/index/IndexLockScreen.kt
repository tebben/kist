package io.github.tebben.kist.ui.index

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.model.KistClock
import java.util.Locale
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.lock.AppLockState

/**
 * The app lock, set as a poster in the upper half of the screen: an orange field that runs up under the status bar
 * with the day in small mono and the name in type so large it leaves the sheet, then the state in one heavy word
 * and one sentence. The key sits at the bottom.
 */
@Composable
fun IndexLockScreen(state: AppLockState, darkTheme: Boolean, onUnlock: () -> Unit, onLeave: () -> Unit) {
    BackHandler(onBack = onLeave)
    CompositionLocalProvider(LocalIndexColors provides if (darkTheme) IndexDark else IndexLight) {
        val c = LocalIndexColors.current
        val today = remember { KistClock.today() }
        // The system's fingerprint sheet covers the lower half while it is up, so the poster is set from the top
        // down: the orange field with the name, the rule and the state all sit in the upper half. Only the key,
        // which is needed once that sheet is gone, stays at the bottom where the thumb is.
        Column(Modifier.fillMaxSize().background(c.bg)) {
            Column(Modifier.fillMaxWidth().background(c.accent).clipToBounds()) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text("PERSONAL ARCHIVE", style = Ix.label.copy(fontWeight = FontWeight(600)), color = c.onAccent, modifier = Modifier.weight(1f))
                    Text(IxDates.long(today).uppercase(Locale.ENGLISH), style = Ix.label.copy(fontWeight = FontWeight(600)), color = c.onAccent)
                }
                // Larger than the sheet is wide: the last letter is cut by the edge, as on a printed poster.
                Text(
                    "Kist",
                    style = Ix.heavy(212f, -0.07f).copy(lineHeight = 180.sp),
                    color = c.onAccent,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Visible,
                    modifier = Modifier.wrapContentWidth(Alignment.Start, unbounded = true).padding(start = 6.dp, top = 8.dp)
                )
            }
            IxRule(thick = 6.dp, color = c.ink)
            Column(Modifier.fillMaxSize().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(if (state.authenticating) "Checking" else "Locked", style = Ix.heavy(60f, -0.055f).copy(lineHeight = 60.sp), color = c.ink)
                    Box(Modifier.padding(start = 5.dp, bottom = 11.dp).size(12.dp).background(c.accent))
                }
                Text(
                    state.message ?: "Unlock with your fingerprint, face or screen lock.",
                    style = Ix.reading,
                    color = c.ink2,
                    modifier = Modifier.padding(top = 8.dp)
                )
                IxLabel("Everything stays on this phone", modifier = Modifier.padding(top = 8.dp))
                Box(Modifier.weight(1f))
                IxKey(
                    if (state.authenticating) "Waiting…" else "Unlock",
                    onUnlock,
                    Modifier.fillMaxWidth(),
                    style = if (state.authenticating) IxKeyStyle.OFF else IxKeyStyle.FILLED,
                    height = 58.dp
                )
            }
        }
    }
}
