package io.github.tebben.kist.ui.vault

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.core.model.SpaceColorPalette
import io.github.tebben.kist.ui.components.ConfirmDialog
import io.github.tebben.kist.ui.components.FieldDialog
import io.github.tebben.kist.ui.components.FieldDialogActions
import io.github.tebben.kist.ui.components.FieldLabel
import io.github.tebben.kist.ui.components.FieldTextAction
import io.github.tebben.kist.ui.components.FieldTextInput
import io.github.tebben.kist.ui.theme.LocalKistColors

/**
 * Creates a new Space ([existing] = `null`) or edits an existing one. [onDelete] is `null` when the
 * Space cannot be deleted (creation, or the built-in Inbox); deletion asks for confirmation first.
 */
@Composable
fun SpaceEditorDialog(
    existing: Space?,
    onSave: (name: String, description: String, colorHex: Long) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val colors = LocalKistColors.current
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var description by remember { mutableStateOf(existing?.description.orEmpty()) }
    var selectedColorHex by remember {
        mutableLongStateOf(existing?.colorHex ?: SpaceColorPalette.options.first())
    }
    var confirmDelete by remember { mutableStateOf(false) }

    if (confirmDelete && existing != null && onDelete != null) {
        ConfirmDialog(
            title = "Delete ${existing.name}?",
            message = "Memories in this Space move back to Inbox. The memories themselves are kept.",
            confirmLabel = "DELETE",
            onConfirm = onDelete,
            onDismiss = { confirmDelete = false }
        )
        return
    }

    FieldDialog(onDismiss = onDismiss) {
        Text(
            text = if (existing == null) "New Space" else "Edit Space · ${existing.code}",
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink
        )

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FieldLabel("NAME")
            FieldTextInput(
                value = name,
                onValueChange = { name = it },
                placeholder = "e.g. Home & Gear",
                singleLine = true
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FieldLabel("ROUTING HINT (FOR LOCAL MODEL)")
            FieldTextInput(
                value = description,
                onValueChange = { description = it },
                placeholder = "e.g. Receipts, warranties, appliances, serial numbers",
                maxLines = 2
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel("MARKER COLOR")
            // Two rows of six swatches so twelve colours fit the dialog width.
            SpaceColorPalette.options.chunked(6).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { hex ->
                        val isSelected = selectedColorHex == hex
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(hex))
                                .border(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) colors.ink else colors.border,
                                    shape = RoundedCornerShape(6.dp)
                                )
                                .clickable { selectedColorHex = hex }
                        )
                    }
                }
            }
        }

        FieldDialogActions(
            confirmLabel = if (existing == null) "CREATE" else "SAVE",
            confirmEnabled = name.isNotBlank(),
            onConfirm = { onSave(name, description, selectedColorHex) },
            onDismiss = onDismiss,
            leading = onDelete?.let {
                { FieldTextAction(label = "DELETE", color = colors.signal, onClick = { confirmDelete = true }) }
            }
        )
    }
}
