package io.github.tebben.kist.ui.engine

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.ui.components.ActivityMeter
import io.github.tebben.kist.ui.components.KeyCap
import io.github.tebben.kist.ui.theme.LocalKistColors
import kotlin.math.roundToInt

/**
 * Kist Dev only (ADR 0015): type a query, see what each embedding model's own vectors find. Text hits and photo
 * hits are listed apart with raw cosine scores; a struck-through photo is one Vault search would leave out.
 */
@Composable
fun SearchCompareCard(
    columns: List<CompareColumn>,
    isRunning: Boolean,
    onCompare: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    var query by remember { mutableStateOf("") }
    val canRun = query.isNotBlank() && !isRunning

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Same query against each search model's stored vectors. Word search is left out; it is the same for both.",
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
            if (query.isEmpty()) {
                Text("rode fiets · red bike · bonnetje", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
            }
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.ink),
                cursorBrush = SolidColor(colors.find),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (canRun) onCompare(query) }),
                modifier = Modifier.fillMaxWidth()
            )
        }
        KeyCap(
            color = colors.find,
            armed = false,
            enabled = canRun,
            onClick = { onCompare(query) },
            modifier = Modifier.fillMaxWidth().height(38.dp),
            showLed = false
        ) { _ ->
            Text(
                text = if (isRunning) "comparing…" else "⇄ compare",
                style = MaterialTheme.typography.labelMedium,
                color = if (canRun) colors.find else colors.muted,
                fontWeight = FontWeight.Bold
            )
        }
        if (isRunning) ActivityMeter(busy = true, color = colors.find)
        columns.forEach { CompareColumnBlock(it) }
    }
}

@Composable
private fun CompareColumnBlock(column: CompareColumn) {
    val colors = LocalKistColors.current
    Column(verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(top = 4.dp)) {
        Text(
            text = column.displayName.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = colors.ink,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = buildString {
                append("${column.coverage.textVectors} TEXT")
                if (column.coverage.imageVectors > 0) append(" · ${column.coverage.imageVectors} PHOTO")
                append(" VECTORS · QUERY ${column.queryMs} MS")
            },
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted
        )
        column.note?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = colors.signal) }
        column.textHits.forEachIndexed { i, hit -> HitRow(i + 1, "TXT", hit) }
        column.photoHits.forEachIndexed { i, hit -> HitRow(i + 1, "PIX", hit) }
    }
}

@Composable
private fun HitRow(position: Int, source: String, hit: CompareHit) {
    val colors = LocalKistColors.current
    val ink = if (hit.kept) colors.ink else colors.muted
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "$source ${position.toString().padStart(2, '0')}",
            style = MaterialTheme.typography.labelSmall,
            color = if (position == 1 && hit.kept) colors.find else colors.muted,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = hit.title,
            style = MaterialTheme.typography.labelSmall,
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = formatScore(hit.score) + if (hit.kept) "" else " ✕",
            style = MaterialTheme.typography.labelSmall,
            color = ink
        )
    }
}

/** `0.4321` -> `0,432` (European decimal comma). */
internal fun formatScore(score: Double): String {
    val thousandths = (score.coerceIn(-1.0, 1.0) * 1000).roundToInt()
    val sign = if (thousandths < 0) "-" else ""
    val abs = kotlin.math.abs(thousandths)
    return "$sign${abs / 1000},${(abs % 1000).toString().padStart(3, '0')}"
}
