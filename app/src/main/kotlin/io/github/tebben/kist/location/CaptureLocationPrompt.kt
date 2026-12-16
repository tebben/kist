package io.github.tebben.kist.location

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import io.github.tebben.kist.ui.components.FieldDialog
import io.github.tebben.kist.ui.components.FieldDialogActions
import io.github.tebben.kist.ui.theme.LocalKistColors

/**
 * Asked once, right after the first in-app note or camera photo is saved (never before: capture must not
 * wait). Allow leads to Android's own permission prompt, where "approximate" is fine too.
 */
@Composable
fun CaptureLocationPrompt(onAllow: () -> Unit, onNotNow: () -> Unit) {
    val colors = LocalKistColors.current
    FieldDialog(onDismiss = onNotNow) {
        Text("Save where you are?", style = MaterialTheme.typography.titleMedium, color = colors.ink)
        Text(
            "Kist can remember where you were when you save a note or take a photo, so you can ask \"where did I " +
                "park\" later. The location stays on this phone. Turn it off any time in Local Engine, Places.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )
        FieldDialogActions(confirmLabel = "ALLOW", onConfirm = onAllow, onDismiss = onNotNow)
    }
}
