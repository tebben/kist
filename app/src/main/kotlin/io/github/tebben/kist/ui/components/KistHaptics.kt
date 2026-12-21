package io.github.tebben.kist.ui.components

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

/**
 * Tactile hardware haptic profiles tuned for Pixel's linear actuator (LRA) with safe fallbacks back to API 29.
 * Every physical key press, tab detent, switch flip, capture save, and destructive action has a distinct click.
 */
@Immutable
class KistHaptics(private val view: View) {
    /** Crisp press of a key. */
    fun keyPress() {
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    }

    /** A switch going on or off. */
    fun toggle(on: Boolean) {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (on) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        view.performHapticFeedback(code)
    }

    /** Firm click for an action that wrote something (a memory saved). */
    fun confirm() {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CONTEXT_CLICK
        view.performHapticFeedback(code)
    }

    /** Subtle light tick for a small tap. */
    fun tick() {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }
}

@Composable
fun rememberKistHaptics(): KistHaptics {
    val view = LocalView.current
    return remember(view) { KistHaptics(view) }
}
