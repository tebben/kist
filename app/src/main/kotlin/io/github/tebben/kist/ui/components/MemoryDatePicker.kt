package io.github.tebben.kist.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.model.DateSuggestion
import io.github.tebben.kist.ui.theme.LocalKistColors
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

private val MONTHS = listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")
private val WEEKDAYS = listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")

/** `14 MAR 2025`: the month spelled out, so a day/month mix-up is visible before it is tapped. */
internal fun spelledDate(date: LocalDate): String =
    "%02d %s %d".format(date.dayOfMonth, MONTHS[date.monthValue - 1], date.year)

/**
 * The Inspector's DATE picker (ADR 0022): found dates as keys on top (one tap moves the memory), then a year
 * stepper, twelve month keys and a Monday-first day grid with a SET key. Days after [today] are off: a memory moves
 * back to when it happened.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MemoryDatePicker(
    current: LocalDate,
    saved: LocalDate,
    suggestions: List<DateSuggestion>,
    today: LocalDate,
    onPick: (LocalDate) -> Unit,
    /** Lets days after [today] be picked, e.g. for a date something will happen. */
    allowFuture: Boolean = false,
    /** Caption of [saved] beside the SET key. */
    savedLabel: String = "SAVED",
    /** Drawn just above the SET row, e.g. a time field. */
    beforeSet: (@Composable () -> Unit)? = null,
    /** SET is lit from the start (the event picker also sets the time, which [current] alone does not show). */
    alwaysSettable: Boolean = false
) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    val haptics = rememberKistHaptics()
    var selected by remember(current) { mutableStateOf(current) }
    var shown by remember(current) { mutableStateOf(YearMonth.from(current)) }
    val latest = if (allowFuture) YearMonth.of(9999, 12) else YearMonth.from(today)
    val lastDay = if (allowFuture) LocalDate.MAX else today

    fun show(month: YearMonth) {
        shown = if (month.isAfter(latest)) latest else month
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (suggestions.isNotEmpty()) {
            PickerCaption("FOUND IN THIS MEMORY")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                suggestions.forEach { suggestion ->
                    SuggestionKey(
                        date = suggestion.date,
                        caption = suggestion.label,
                        onClick = { onPick(suggestion.date) }
                    )
                    suggestion.alternate?.let { other ->
                        SuggestionKey(
                            date = other,
                            caption = "OR DAY AND MONTH SWAPPED",
                            dim = true,
                            onClick = { onPick(other) }
                        )
                    }
                }
            }
        }

        PickerCaption("PICK A DAY")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StepKey("◀ ${shown.year - 1}", Modifier.weight(1f)) { show(shown.minusYears(1)) }
            Text(
                text = shown.year.toString(),
                style = MaterialTheme.typography.titleMedium,
                color = palette.ink,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center
            )
            StepKey("${shown.year + 1} ▶", Modifier.weight(1f), enabled = shown.year < latest.year) { show(shown.plusYears(1)) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            MONTHS.chunked(6).forEachIndexed { row, names ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    names.forEachIndexed { col, name ->
                        val month = YearMonth.of(shown.year, row * 6 + col + 1)
                        GridKey(
                            label = name,
                            selected = month == shown,
                            enabled = !month.isAfter(latest),
                            modifier = Modifier.weight(1f)
                        ) {
                            haptics.tick()
                            shown = month
                        }
                    }
                }
            }
        }
        DayGrid(
            month = shown,
            selected = selected,
            saved = saved,
            today = today,
            lastDay = lastDay,
            onDay = { day ->
                haptics.tick()
                selected = day
            }
        )
        beforeSet?.invoke()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "$savedLabel $saved",
                style = MaterialTheme.typography.labelSmall,
                color = palette.inkMuted,
                modifier = Modifier.weight(1f)
            )
            val canSet = alwaysSettable || selected != current
            Surface(
                modifier = Modifier
                    .alpha(if (canSet) 1f else 0.45f)
                    .clickable(enabled = canSet) {
                        haptics.tick()
                        onPick(selected)
                    },
                shape = RoundedCornerShape(4.dp),
                color = if (canSet) colors.signal else palette.tileFlat,
                border = BorderStroke(1.dp, if (canSet) colors.signal else palette.seam)
            ) {
                Text(
                    text = "SET $selected",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (canSet) colors.onKey else palette.ink,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun PickerCaption(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 1.sp),
        color = op1Palette().inkMuted
    )
}

@Composable
private fun SuggestionKey(date: LocalDate, caption: String, dim: Boolean = false, onClick: () -> Unit) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    val haptics = rememberKistHaptics()
    Surface(
        modifier = Modifier.clickable {
            haptics.tick()
            onClick()
        },
        shape = RoundedCornerShape(4.dp),
        color = palette.tileFlat,
        border = BorderStroke(1.dp, if (dim) palette.seam else colors.signal.copy(alpha = 0.7f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = spelledDate(date) + " · " + DayOfWeek.from(date).name.take(3),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (dim) palette.ink.copy(alpha = 0.75f) else palette.ink
            )
            Text(
                text = caption,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.6.sp),
                color = palette.inkMuted,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun StepKey(label: String, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val haptics = rememberKistHaptics()
    GridKey(label = label, selected = false, enabled = enabled, modifier = modifier) {
        haptics.tick()
        onClick()
    }
}

@Composable
private fun GridKey(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    marked: Boolean = false,
    outlined: Boolean = false,
    onClick: () -> Unit
) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    val shape = RoundedCornerShape(3.dp)
    Box(
        modifier = modifier
            .height(32.dp)
            .alpha(if (enabled) 1f else 0.3f)
            .clip(shape)
            .background(if (selected) colors.signal else palette.tileFlat)
            .border(1.dp, if (selected) colors.signal else if (outlined) palette.ink.copy(alpha = 0.6f) else palette.seam, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = if (selected) colors.onKey else palette.ink,
            maxLines = 1,
            softWrap = false
        )
        if (marked) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 3.dp)
                    .size(width = 10.dp, height = 2.dp)
                    .background(if (selected) colors.onKey else palette.inkMuted)
            )
        }
    }
}

/** Monday-first month grid; the saved day carries a small mark, today an outline. */
@Composable
private fun DayGrid(
    month: YearMonth,
    selected: LocalDate,
    saved: LocalDate,
    today: LocalDate,
    lastDay: LocalDate,
    onDay: (LocalDate) -> Unit
) {
    val palette = op1Palette()
    val lead = month.atDay(1).dayOfWeek.value - 1
    val days = month.lengthOfMonth()
    val cells = ((lead + days + 6) / 7) * 7
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            WEEKDAYS.forEach { name ->
                Text(
                    text = name,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = palette.inkMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        (0 until cells).chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                week.forEach { cell ->
                    val dayNumber = cell - lead + 1
                    if (dayNumber !in 1..days) {
                        Spacer(Modifier.weight(1f).height(32.dp))
                    } else {
                        val day = month.atDay(dayNumber)
                        GridKey(
                            label = dayNumber.toString(),
                            selected = day == selected,
                            enabled = !day.isAfter(lastDay),
                            marked = day == saved,
                            outlined = day == today,
                            modifier = Modifier.weight(1f)
                        ) { onDay(day) }
                    }
                }
            }
        }
    }
}
