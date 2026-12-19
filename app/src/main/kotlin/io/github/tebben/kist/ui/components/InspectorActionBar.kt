package io.github.tebben.kist.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.ui.theme.LocalKistColors

// The memory inspector's pinned action keys.

@Composable
internal fun InspectorActionBar(
    hasMedia: Boolean,
    hasUpcoming: Boolean,
    copied: Boolean,
    onEdit: () -> Unit,
    onOpenMedia: () -> Unit,
    onAddToCalendar: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Op1SeamWidth)
    ) {
        Op1PillKey(
            onClick = onEdit,
            dotColor = colors.signal,
            dotBright = true,
            height = 48.dp,
            pillHeight = 34.dp,
            modifier = Modifier.weight(1f)
        ) { ink ->
            Text("edit", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }
        if (hasMedia) {
            Op1PillKey(
                onClick = onOpenMedia,
                height = 48.dp,
                pillHeight = 34.dp,
                modifier = Modifier.weight(1f)
            ) { ink ->
                Text("open ↗", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }
        }
        if (hasUpcoming) {
            Op1PillKey(
                onClick = onAddToCalendar,
                dotColor = colors.ledGreen,
                dotBright = true,
                height = 48.dp,
                pillHeight = 34.dp,
                modifier = Modifier.weight(1f)
            ) { ink ->
                Text("+ cal", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }
        }
        Op1PillKey(
            onClick = onCopy,
            dotColor = if (copied) colors.ledGreen else null,
            dotBright = copied,
            height = 48.dp,
            pillHeight = 34.dp,
            onHaptic = { it.confirm() },
            modifier = Modifier.weight(1f)
        ) { ink ->
            Text(
                text = if (copied) "copied" else "copy",
                style = MaterialTheme.typography.labelMedium,
                color = if (copied) colors.ledGreen else ink,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
        Op1PillKey(
            onClick = onDelete,
            dotColor = colors.danger,
            dotBright = true,
            height = 48.dp,
            pillHeight = 34.dp,
            onHaptic = { it.reject() },
            modifier = Modifier.weight(0.76f)
        ) {
            Text("del", style = MaterialTheme.typography.labelMedium, color = colors.danger, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }
    }
}
