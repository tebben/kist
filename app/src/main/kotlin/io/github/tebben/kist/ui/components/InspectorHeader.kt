package io.github.tebben.kist.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.ui.theme.LocalKistColors
import java.time.LocalDate

// The memory inspector's pinned LCD heading.

/**
 * Inlaid pitch-black OLED readout matching the main K·01 header glass window: 7-segment slot number with
 * ghost digits on the left, capture time & date on the right, and type / weekday / Space telemetry below.
 */
@Composable
internal fun InspectorHeader(record: MemoryRecord, palette: Op1Palette, onDateClick: () -> Unit = {}) {
    val colors = LocalKistColors.current
    val number = record.raw.code.substringAfterLast('·')
    val type = listOfNotNull(
        record.mediaType?.label ?: if (record.raw.kind == MemoryKind.FILE) "DOCUMENT" else "NOTE",
        record.raw.mediaExtension?.uppercase()
    ).joinToString(" · ")
    val weekday = inspectorWeekday(record.raw.capturedDate)
    val oledShape = RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp, bottomStart = Op1TileCorner, bottomEnd = Op1TileCorner)
    val colonTransition = rememberInfiniteTransition(label = "inspector-clock-colon")
    val colonAlpha by colonTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.26f,
        animationSpec = infiniteRepeatable(tween(1_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "inspector-colon-alpha"
    )
    val timeParts = record.raw.capturedTime.split(":", limit = 2)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(oledShape)
            .background(colors.display)
            .op1OledGlass()
            .border(1.dp, palette.oledRim, oledShape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "MEM",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 1.sp),
                    color = colors.displayMuted
                )
                DotMatrixText(
                    text = number.padStart(4, '0'),
                    lit = colors.displayInk,
                    unlit = LcdGhost,
                    pitch = 3.0.dp,
                    dimLeadingZeros = true
                )
            }
            Spacer(Modifier.weight(1f))
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.clickable(onClick = onDateClick)
            ) {
                val timeStyle = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp, letterSpacing = 0.8.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (timeParts.size == 2) {
                        Text(text = timeParts[0], style = timeStyle, color = colors.displayInk, fontWeight = FontWeight.Bold)
                        Text(text = ":", style = timeStyle, color = colors.displayInk.copy(alpha = colonAlpha), fontWeight = FontWeight.Bold)
                        Text(text = timeParts[1], style = timeStyle, color = colors.displayInk, fontWeight = FontWeight.Bold)
                    } else {
                        Text(text = record.raw.capturedTime, style = timeStyle, color = colors.displayInk, fontWeight = FontWeight.Bold)
                    }
                }
                Text(
                    text = record.raw.capturedDate,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, letterSpacing = 0.6.sp),
                    color = colors.displayMuted
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = colors.displayDim)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = type,
                style = MaterialTheme.typography.labelSmall,
                color = colors.displayInk,
                fontWeight = FontWeight.Bold
            )
            if (weekday != null) {
                Text(text = weekday, style = MaterialTheme.typography.labelSmall, color = colors.displayMuted)
            }
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(Color(record.space.colorHex))
            )
            Text(
                text = record.space.code,
                style = MaterialTheme.typography.labelSmall,
                color = colors.displayInk,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Op1OledModeGlyph(
                modeIndex = 0,
                accentColor = colors.signal,
                pinnedCell = (record.raw.id % 9L).toInt(),
                size = 13.dp
            )
        }
    }
}

/** `2026-11-27` -> `FRI`; `null` when the stored date does not parse. */
internal fun inspectorWeekday(isoDate: String): String? =
    runCatching { LocalDate.parse(isoDate).dayOfWeek.name.take(3) }.getOrNull()
