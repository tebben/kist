package io.github.tebben.kist.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.engine.EventResolver
import io.github.tebben.kist.core.model.DateSuggestion
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.MemoryEvent
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.ui.theme.LocalKistColors
import java.time.LocalDate
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale

// The memory inspector's EVENT picker and event readout (ADR 0023).

/** EVENT DATE picker (ADR 0023): the ADR 0022 day picker with future days allowed, plus a time. */
@Composable
internal fun EventPicker(
    record: MemoryRecord,
    event: MemoryEvent?,
    suggestions: List<DateSuggestion>,
    onSetEvent: (EventDate?) -> Unit
) {
    val colors = LocalKistColors.current
    val today = KistClock.today()
    val detected = remember(record) { EventResolver.detect(record, today) }
    var timeText by remember(record.raw.id, event) { mutableStateOf(event?.start?.time?.toString().orEmpty()) }
    val current = event?.start?.date ?: today
    MemoryDatePicker(
        current = current,
        saved = detected?.start?.date ?: current,
        suggestions = suggestions,
        today = today,
        allowFuture = true,
        savedLabel = if (detected != null) "DETECTED" else "TODAY",
        alwaysSettable = true,
        beforeSet = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "TIME",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Op1OledTextField(
                    value = timeText,
                    onValueChange = { typed -> timeText = typed.filter { it.isDigit() || it == ':' || it == '.' }.take(5) },
                    cursorColor = colors.signal,
                    textStyle = MaterialTheme.typography.titleMedium.copy(color = colors.displayInk),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(96.dp)
                )
                FieldTextAction(label = "ALL DAY", color = if (timeText.isBlank()) colors.signal else colors.muted, onClick = { timeText = "" })
            }
        },
        onPick = { day ->
            val time = EVENT_TIME.find(timeText.trim())?.let { m ->
                java.time.LocalTime.of(m.groupValues[1].toInt(), m.groupValues[2].toInt())
            }
            onSetEvent(EventDate(day, time))
        }
    )
}

/** `MON 21 DEC 20:00`, `FRI–SUN 15–17 JAN`, or `DUE 31 DEC`. */
internal fun eventValue(event: MemoryEvent): String {
    val start = event.start.date
    fun wd(d: LocalDate) = d.dayOfWeek.getDisplayName(DateTextStyle.SHORT, Locale.ENGLISH).uppercase()
    val month = start.month.getDisplayName(DateTextStyle.SHORT, Locale.ENGLISH).uppercase()
    val end = event.endDate
    val day = if (end != null) "${wd(start)}–${wd(end)} ${start.dayOfMonth}–${end.dayOfMonth}" else "${wd(start)} ${start.dayOfMonth}"
    val year = if (start.year != KistClock.today().year) " ${start.year}" else ""
    val lead = if (event.isDue) "DUE ${start.dayOfMonth}" else day
    return listOfNotNull("$lead $month$year", event.start.time?.toString()).joinToString(" ")
}

// `[\:` not `[:`: Android's ICU regex reads `[:` as a POSIX property (`[:alpha:]`) and throws on device.
private val EVENT_TIME = Regex("""^([01]?\d|2[0-3])[\:.]?([0-5]\d)$""")
