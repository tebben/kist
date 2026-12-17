package io.github.tebben.kist.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.tebben.kist.ui.theme.LocalKistColors

/** Recessed hairline text input shared by Space and memory editors. */
@Composable
fun FieldTextInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE
) {
    val colors = LocalKistColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.recessed)
            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        if (value.isEmpty()) {
            Text(text = placeholder, style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.ink),
            cursorBrush = SolidColor(colors.signal),
            singleLine = singleLine,
            minLines = minLines,
            maxLines = maxLines,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** Uppercase monospace label above a form field. */
@Composable
fun FieldLabel(text: String) {
    Text(text = text, style = MaterialTheme.typography.labelSmall, color = LocalKistColors.current.muted)
}

/** Helper note under a control. Whole sentences read badly in caps mono, so these are sans and sentence case. */
@Composable
fun FieldNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = LocalKistColors.current.muted,
        modifier = modifier
    )
}

/** Plain uppercase text action (`EDIT`, `CANCEL`, `DELETE`). */
@Composable
fun FieldTextAction(
    label: String,
    onClick: () -> Unit,
    color: Color = LocalKistColors.current.muted,
    enabled: Boolean = true
) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = if (enabled) color else LocalKistColors.current.border,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    )
}

/** Filled Signal Orange primary action (`SAVE`, `CREATE`, `DELETE`). */
@Composable
fun FieldPrimaryAction(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = LocalKistColors.current
    Surface(
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(7.dp),
        color = if (enabled) colors.signal else colors.border
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSignal,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}

/** Right-aligned `CANCEL` + primary action row closing every Field Index dialog. */
@Composable
fun FieldDialogActions(
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmEnabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        leading?.invoke()
        Spacer(Modifier.weight(1f))
        FieldTextAction(label = "CANCEL", onClick = onDismiss)
        Spacer(Modifier.width(8.dp))
        FieldPrimaryAction(label = confirmLabel, enabled = confirmEnabled, onClick = onConfirm)
    }
}

/** Hairline-bordered dialog card used for Space editing and destructive confirmations. */
@Composable
fun FieldDialog(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        FieldDialogCard(content)
    }
}

/** The card [FieldDialog] shows, without the window, so screenshot tests can render it in place. */
@Composable
fun FieldDialogCard(content: @Composable () -> Unit) {
    val colors = LocalKistColors.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            content()
        }
    }
}

/** Explicit confirmation for irreversible actions (deleting a memory or a Space). */
@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalKistColors.current
    FieldDialog(onDismiss = onDismiss) {
        Text(text = title, style = MaterialTheme.typography.titleMedium, color = colors.ink)
        Text(text = message, style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        FieldDialogActions(confirmLabel = confirmLabel, onConfirm = onConfirm, onDismiss = onDismiss)
    }
}
