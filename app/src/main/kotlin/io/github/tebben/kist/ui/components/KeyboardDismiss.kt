package io.github.tebben.kist.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

/**
 * Holds the root-coordinate bounds and active focus state of the currently visible bottom composer row
 * (Stream, Vault, or Ask) so tapping anywhere outside it while focused clears focus and hides the
 * blinking cursor once without stealing clicks or spamming `hide()` when already unfocused.
 */
class ComposerTouchZone {
    var bounds: Rect? = null
    var isFocused: Boolean = false
}

val LocalComposerTouchZone = compositionLocalOf<ComposerTouchZone?> { null }

/** Registers a composer row's root bounds so taps inside it (typing, Save, Send, Clear) keep focus. */
@Composable
fun Modifier.registerComposerTouchZone(): Modifier {
    val zone = LocalComposerTouchZone.current ?: return this
    return this.onGloballyPositioned { coords ->
        zone.bounds = coords.boundsInRoot()
    }
}

/**
 * Non-consuming `PointerEventPass.Initial` observer placed on the root shell: any press outside the
 * active [zone] while a composer is focused immediately clears Compose focus and folds the soft
 * keyboard while still letting the tap reach whatever card, header, or control the user tapped.
 */
fun Modifier.dismissFocusOnTapOutside(
    zone: ComposerTouchZone,
    onDismiss: () -> Unit
): Modifier = this.pointerInput(zone, onDismiss) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type == PointerEventType.Press && zone.isFocused) {
                val pos = event.changes.firstOrNull()?.position ?: continue
                val rect = zone.bounds
                if (rect == null || !rect.contains(pos)) {
                    zone.isFocused = false
                    onDismiss()
                }
            }
        }
    }
}

/**
 * Returns a callback that clears Compose focus (removing the cursor and preventing recomposition
 * focus restore) and immediately folds the soft keyboard.
 */
@Composable
fun rememberKeyboardDismiss(): () -> Unit {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    return remember(focusManager, keyboardController) {
        {
            focusManager.clearFocus()
            keyboardController?.hide()
        }
    }
}

/**
 * [NestedScrollConnection] that dismisses the soft keyboard only on user-initiated vertical drags
 * while [isInputFocused] is true, ignoring programmatic scrolls, flings, and horizontal swipes.
 */
@Composable
fun rememberScrollToDismissConnection(
    isInputFocused: () -> Boolean,
    onDismiss: () -> Unit = rememberKeyboardDismiss()
): NestedScrollConnection {
    val currentIsFocused by rememberUpdatedState(isInputFocused)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    return remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f && currentIsFocused()) {
                    currentOnDismiss()
                }
                return Offset.Zero
            }
        }
    }
}
