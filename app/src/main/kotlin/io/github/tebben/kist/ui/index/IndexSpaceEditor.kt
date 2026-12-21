package io.github.tebben.kist.ui.index

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.core.model.SpaceColorPalette

/**
 * Creates a Space ([existing] = `null`) or edits one, in the Index look. [onDelete] is `null` when the Space
 * cannot be deleted (a new one, or Inbox); deleting asks first.
 */
@Composable
internal fun IndexSpaceEditor(
    existing: Space?,
    onSave: (name: String, description: String, colorHex: Long) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val c = LocalIndexColors.current
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var description by remember { mutableStateOf(existing?.description.orEmpty()) }
    var colorHex by remember { mutableLongStateOf(existing?.colorHex ?: SpaceColorPalette.options.first()) }
    var confirmDelete by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().background(c.bg).border(c.ruleThick, c.line).padding(18.dp)) {
            if (confirmDelete && existing != null && onDelete != null) {
                Text("Delete ${existing.name}?", style = Ix.heavy(26f, -0.03f), color = c.ink)
                Text(
                    "Everything in this Space moves back to Inbox. Nothing you saved is deleted.",
                    style = Ix.body,
                    color = c.ink2,
                    modifier = Modifier.padding(top = 8.dp, bottom = 16.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IxKey("Keep", { confirmDelete = false }, Modifier.weight(1f))
                    IxKey("Delete", onDelete, Modifier.weight(1f), icon = IxGlyph.TRASH, style = IxKeyStyle.FILLED)
                }
                return@Column
            }
            Text(if (existing == null) "New Space" else "Edit Space", style = Ix.heavy(26f, -0.03f), color = c.ink)

            IxLabel("Name", modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
            EditorField(name, { name = it }, "For example: Home and gear", singleLine = true)

            IxLabel("What belongs here (helps Kist file things)", modifier = Modifier.padding(top = 14.dp, bottom = 6.dp), maxLines = 2)
            EditorField(description, { description = it }, "For example: receipts, warranties, appliances", singleLine = false)

            IxLabel("Colour", modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SpaceColorPalette.options.chunked(6).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { hex ->
                            val selected = colorHex == hex
                            Box(
                                Modifier
                                    .size(36.dp)
                                    .border(2.dp, if (selected) c.ink else Color.Transparent)
                                    .padding(5.dp)
                                    .background(Color(hex))
                                    .semantics { contentDescription = if (selected) "Colour, selected" else "Colour" }
                                    .clickable(role = Role.RadioButton) { colorHex = hex }
                            )
                        }
                    }
                }
            }

            if (onDelete != null) {
                IxRule(Modifier.padding(top = 16.dp), thick = 1.dp, color = c.hair)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { confirmDelete = true },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    IxIcon(IxGlyph.TRASH, c.ink2, 16.dp)
                    Text("Delete this Space", style = Ix.body, color = c.ink2)
                }
            }
            Row(Modifier.padding(top = if (onDelete != null) 4.dp else 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IxKey("Cancel", onDismiss, Modifier.weight(1f))
                IxKey(
                    if (existing == null) "Create" else "Save",
                    { onSave(name.trim(), description.trim(), colorHex) },
                    Modifier.weight(1.4f),
                    style = if (name.isNotBlank()) IxKeyStyle.PRIMARY else IxKeyStyle.OFF
                )
            }
        }
    }
}

@Composable
private fun EditorField(value: String, onValueChange: (String) -> Unit, placeholder: String, singleLine: Boolean) {
    val c = LocalIndexColors.current
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        textStyle = Ix.field.copy(color = c.ink),
        cursorBrush = SolidColor(c.accent),
        singleLine = singleLine,
        maxLines = if (singleLine) 1 else 3,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth().border(1.5.dp, c.line).padding(horizontal = 12.dp, vertical = 12.dp),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) Text(placeholder, style = Ix.field, color = c.ink3, maxLines = 1)
                inner()
            }
        }
    )
}
