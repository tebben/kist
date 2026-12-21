package io.github.tebben.kist.ui.components

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

/**
 * The few kinds of touch feedback Kist uses, each mapped to a system effect that a Pixel's actuator plays clearly.
 * The system's own Touch feedback setting still decides whether any of them is felt.
 *
 * `CLOCK_TICK` is avoided on purpose: on a Pixel it plays the texture tick meant for a dial being turned, which is
 * too faint to notice on a tap.
 */
@Immutable
class KistHaptics(private val view: View) {
    /** A key going down: every square key and chip. */
    fun keyPress() {
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    /** A switch going on or off. */
    fun toggle(on: Boolean) {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (on) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
        view.performHapticFeedback(code)
    }

    /** Firm click for an action that wrote something (a memory saved). */
    fun confirm() {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS
        view.performHapticFeedback(code)
    }

    /** A light tick: a row or word tapped, a mode switched, a notch passed while dragging. */
    fun tick() = tick(view)

    companion object {
        /** [tick] for code that has a view but no [KistHaptics], such as an indication node. */
        fun tick(view: View) {
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                HapticFeedbackConstants.SEGMENT_TICK
            } else {
                HapticFeedbackConstants.CONTEXT_CLICK
            }
            view.performHapticFeedback(code)
        }
    }
}

@Composable
fun rememberKistHaptics(): KistHaptics {
    val view = LocalView.current
    return remember(view) { KistHaptics(view) }
}
