package io.github.tebben.kist.ui.engine

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.ui.theme.LocalKistColors

/** Collapsible hairline card for storing an optional Hugging Face token for gated Gemma 4 downloads. */
@Composable
fun HuggingFaceTokenCard(
    expanded: Boolean,
    hasToken: Boolean,
    onToggle: () -> Unit,
    onSave: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    var draftToken by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "HUGGING FACE TOKEN (GATED REPOS)",
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = (if (hasToken) "SAVED · " else "") + if (expanded) "HIDE" else "EDIT",
                style = MaterialTheme.typography.labelSmall,
                color = colors.ink,
                fontWeight = FontWeight.Bold
            )
        }
        if (expanded) {
            Text(
                text = "Needed only when downloading gated Gemma 4 weights directly. Offline IMPORT FILE never requires a token.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.recessed)
                    .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                if (draftToken.isEmpty()) {
                    Text(
                        text = if (hasToken) "•••••••• (token saved)" else "hf_...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted
                    )
                }
                BasicTextField(
                    value = draftToken,
                    onValueChange = { draftToken = it },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.ink),
                    cursorBrush = SolidColor(colors.signal),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    modifier = Modifier.clickable(enabled = draftToken.isNotBlank()) {
                        onSave(draftToken)
                        draftToken = ""
                    },
                    shape = RoundedCornerShape(7.dp),
                    color = colors.recessed,
                    border = BorderStroke(1.dp, if (draftToken.isNotBlank()) colors.signal else colors.border)
                ) {
                    Text(
                        text = "SAVE",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (draftToken.isNotBlank()) colors.signal else colors.muted,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                if (hasToken) {
                    Surface(
                        modifier = Modifier.clickable {
                            draftToken = ""
                            onClear()
                        },
                        shape = RoundedCornerShape(7.dp),
                        color = colors.recessed,
                        border = BorderStroke(1.dp, colors.border)
                    ) {
                        Text(
                            text = "CLEAR",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.ink,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}
