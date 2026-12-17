package io.github.tebben.kist.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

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
