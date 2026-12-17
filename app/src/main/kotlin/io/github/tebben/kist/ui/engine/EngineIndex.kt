package io.github.tebben.kist.ui.engine

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.ui.components.Led
import io.github.tebben.kist.ui.theme.LocalKistColors

/** Which Local Engine section is open (by its number); `null` when the sheet shows only the index. */
@Stable
class EngineIndexState(initial: String? = null) {
    var open by mutableStateOf(initial)
}

/** Set by the Local Engine sheet. Without it (previews, a section drawn alone) every section stays open. */
val LocalEngineIndex = staticCompositionLocalOf<EngineIndexState?> { null }

/**
 * One line of the Local Engine index: `02 ■ SEMANTIC SEARCH   EMBEDDINGGEMMA 2 ▾`. The closed row reads off
 * the section's live [value]; tapping it opens the section and closes the one that was open.
 */
@Composable
fun EngineSection(
    number: String,
    title: String,
    led: Color,
    value: String?,
    modifier: Modifier = Modifier,
    valueColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LocalKistColors.current
    val index = LocalEngineIndex.current
    val open = index == null || index.open == number
    Column(modifier = modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (index != null) {
                        Modifier.clickable { index.open = if (index.open == number) null else number }
                    } else {
                        Modifier
                    }
                )
                .heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = number,
                style = MaterialTheme.typography.labelSmall,
                color = if (open && index != null) colors.signal else colors.muted
            )
            Led(color = led, size = 5.dp)
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = colors.ink,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Text(
                text = value.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = valueColor ?: colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                modifier = Modifier.weight(1f)
            )
            if (index != null) {
                Text(
                    text = if (open) "▴" else "▾",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.muted
                )
            }
        }
        if (open) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content
            )
        }
    }
}
