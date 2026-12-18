package io.github.tebben.kist.ui.components

import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Tactile hardware haptic profiles tuned for Pixel's linear actuator (LRA) with safe fallbacks back to API 29.
 * Every physical key press, tab detent, switch flip, capture save, and destructive action has a distinct click.
 */
@Immutable
class KistHaptics(private val view: View) {
    /** Crisp mechanical keycap press (OP-1 circular keys, action pills, media triggers). */
    fun keyPress() {
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    }

    /** Mode switch detent (Stream / Vault / Ask tabs, search mode cycle, filter toggles). */
    fun navSwitch() {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.SEGMENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        view.performHapticFeedback(code)
    }

    /** Affirmative tactile thump for saving a memory, sending a question, or copying text. */
    fun confirm() {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(code)
    }

    /** Mechanical slide-switch click on/off. */
    fun toggle(on: Boolean) {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (on) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        view.performHapticFeedback(code)
    }

    /** Subtle light tick for opening a memory card, expanding a spec section, or tapping a chip. */
    fun tick() {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    /** Distinct feedback for removing an attachment or triggering delete. */
    fun reject() {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(code)
    }

    /** Whisper-light micro-detent tuned for scrolling across memory plates (Pixel LRA rotary feel). */
    fun scrollTick() {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        view.performHapticFeedback(code)
    }

    /** Slightly firmer notch when a sticky day/section divider locks into place while scrolling. */
    fun sectionDetent() {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.SEGMENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        view.performHapticFeedback(code)
    }
}

@Composable
fun rememberKistHaptics(): KistHaptics {
    val view = LocalView.current
    return remember(view) { KistHaptics(view) }
}

/**
 * Emits rate-limited mechanical rotary detents as the user scrolls past items in [listState].
 * Only fires during active user scrolling (`isScrollInProgress`) so programmatic jumps stay silent,
 * and uses a firmer [KistHaptics.sectionDetent] when crossing sticky day headers.
 */
@Composable
fun ScrollDetentEffect(
    listState: LazyListState,
    haptics: KistHaptics = rememberKistHaptics()
) {
    LaunchedEffect(listState, haptics) {
        var lastIndex = listState.firstVisibleItemIndex
        var lastTickAtMs = 0L
        snapshotFlow {
            val idx = listState.firstVisibleItemIndex
            val scrolling = listState.isScrollInProgress
            val topIsHeader = listState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.index == idx }?.contentType == "header"
            Triple(idx, scrolling, topIsHeader)
        }
            .distinctUntilChanged()
            .collect { (idx, scrolling, topIsHeader) ->
                if (scrolling && idx != lastIndex) {
                    val now = SystemClock.uptimeMillis()
                    if (now - lastTickAtMs >= 26L) {
                        if (topIsHeader) haptics.sectionDetent() else haptics.scrollTick()
                        lastTickAtMs = now
                    }
                }
                lastIndex = idx
            }
    }
}
