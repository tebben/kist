package io.github.tebben.kist.lock

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.ui.components.ActivityMeter
import io.github.tebben.kist.ui.components.DotMatrixText
import io.github.tebben.kist.ui.components.Led
import io.github.tebben.kist.ui.components.Op1OledModeGlyph
import io.github.tebben.kist.ui.components.Op1PillKey
import io.github.tebben.kist.ui.components.Op1RecessedText
import io.github.tebben.kist.ui.components.Op1SeamWidth
import io.github.tebben.kist.ui.components.Op1TileCorner
import io.github.tebben.kist.ui.components.Op1UnibodySideRail
import io.github.tebben.kist.ui.components.op1MicroGrain
import io.github.tebben.kist.ui.components.op1OledGlass
import io.github.tebben.kist.ui.components.op1Palette
import io.github.tebben.kist.ui.components.op1RecessedBezel
import io.github.tebben.kist.ui.components.op1ReelBackground
import io.github.tebben.kist.ui.theme.LocalKistColors

/**
 * Unibody OP-1 K·01 lock screen: anodized shell + side rail, inlaid glass OLED reading `LOCKED` in
 * dot matrix with the live `ActivityMeter` scanner and bottom-right 3×3 matrix, and a tactile OP-1
 * hardware **unlock** key at the bottom. Back leaves Kist.
 */
@Composable
fun LockScreen(
    state: AppLockState,
    onUnlock: () -> Unit,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    BackHandler(onBack = onLeave)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.chassis)
            .op1MicroGrain(0.048f, coarse = true)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 7.dp, end = 5.dp, top = 4.dp, bottom = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .op1RecessedBezel(palette, cornerRadius = 6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.seam)
                    .padding(Op1SeamWidth),
                verticalArrangement = Arrangement.spacedBy(Op1SeamWidth)
            ) {
                val oledShape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = Op1TileCorner, bottomEnd = Op1TileCorner)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(oledShape)
                        .background(colors.display)
                        .op1OledGlass()
                        .border(1.dp, palette.oledRim, oledShape)
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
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
                        pitch = 5.2.dp,
                        accentLastDot = colors.signal
                    )
                    ActivityMeter(busy = state.authenticating, color = colors.signal, modifier = Modifier.fillMaxWidth())
                    Box(Modifier.fillMaxWidth().height(1.dp).background(colors.displayDim))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "VAULT ON THIS PHONE ONLY · NOTHING LEAVES IT",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                            color = colors.displayMuted,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                        Op1OledModeGlyph(
                            modeIndex = 2,
                            accentColor = colors.signal,
                            busy = state.authenticating,
                            size = 13.dp
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Op1TileCorner))
                        .op1ReelBackground(palette)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    contentAlignment = Alignment.BottomStart
                ) {
                    Op1RecessedText(
                        text = state.message?.uppercase() ?: "FINGERPRINT, FACE OR SCREEN LOCK",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.6.sp),
                        color = palette.inkMuted,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Op1PillKey(
                    onClick = onUnlock,
                    dotColor = colors.signal,
                    dotBright = true,
                    enabled = !state.authenticating,
                    height = 64.dp,
                    pillHeight = 44.dp,
                    contentDescriptionText = "Unlock Kist",
                    onHaptic = { it.confirm() },
                    modifier = Modifier.fillMaxWidth()
                ) { ink ->
                    Text(
                        text = if (state.authenticating) "waiting…" else "unlock",
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 15.sp),
                        color = ink,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Op1UnibodySideRail(
                accentColor = colors.signal,
                busy = state.authenticating
            )
        }
    }
}
