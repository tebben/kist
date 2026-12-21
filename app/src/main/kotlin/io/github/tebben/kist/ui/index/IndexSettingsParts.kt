package io.github.tebben.kist.ui.index

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale

/** `17 Dec 2026`: day, month, year, as settings show every date. */
internal fun dayMonthYear(date: LocalDate): String =
    "${date.dayOfMonth} ${date.month.getDisplayName(DateTextStyle.SHORT, Locale.ENGLISH)} ${date.year}"

/** `17 Dec 2026, 20:00`. */
internal fun dayMonthYearTime(at: LocalDateTime): String =
    "${dayMonthYear(at.toLocalDate())}, %02d:%02d".format(at.hour, at.minute)

/** A stored ISO stamp (`2026-12-17T20:00:13`) as `17 Dec 2026, 20:00`; the raw text when it does not parse. */
internal fun isoStampWords(iso: String): String =
    runCatching { dayMonthYearTime(LocalDateTime.parse(iso.take(19))) }.getOrElse {
        runCatching { dayMonthYear(LocalDate.parse(iso.take(10))) }.getOrDefault(iso)
    }

/** `2 memories`, `1 memory`. */
internal fun countWords(count: Int, one: String, many: String = one + "s"): String = "$count ${if (count == 1) one else many}"

/**
 * One line of a settings list: a name, what it is set to now, and a chevron. On the first page it opens a group;
 * inside a group it folds a section open ([open] turns the chevron down).
 */
@Composable
internal fun SetRow(
    title: String,
    status: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    open: Boolean? = null,
    alert: Boolean = false
) {
    val c = LocalIndexColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = if (large) 16.dp else 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = if (large) Ix.heavy(22f, -0.03f) else Ix.title, color = c.ink)
            Text(
                status,
                style = Ix.body,
                color = if (alert) c.accentInk else c.ink2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        IxIcon(
            when (open) {
                true -> IxGlyph.UP
                false -> IxGlyph.DOWN
                null -> IxGlyph.FORWARD
            },
            c.ink3,
            18.dp
        )
    }
}

/** Hairline between rows of a settings list. */
@Composable
internal fun SetHair() {
    IxRule(Modifier.padding(horizontal = 16.dp), thick = 1.dp, color = LocalIndexColors.current.hair)
}

/** Body of an opened section: everything in it, spaced evenly, indented to the row text. */
@Composable
internal fun SetBody(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier = modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) { content() }
}

/** Small mono label over a control (`THEME`, `LOCK AFTER LEAVING`). */
@Composable
internal fun SetLabel(text: String, modifier: Modifier = Modifier) {
    IxLabel(text, modifier)
}

/** Explaining sentence under a control. */
@Composable
internal fun SetNote(text: String, modifier: Modifier = Modifier, alert: Boolean = false) {
    val c = LocalIndexColors.current
    Text(text, style = Ix.body, color = if (alert) c.accentInk else c.ink2, modifier = modifier)
}

/** One choice out of a few, as square keys side by side; the chosen one is filled. */
@Composable
internal fun <T> SetChoice(
    options: List<Pair<T, String>>,
    selected: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val c = LocalIndexColors.current
    Row(modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy((-1.5).dp)) {
        options.forEach { (value, label) ->
            val on = enabled && value == selected
            val fg = when {
                on -> c.onActive
                enabled -> c.ink
                else -> c.ink3
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(if (on) c.active else Color.Transparent)
                    .border(1.5.dp, if (on) c.active else if (enabled) c.line else c.hair)
                    .clickable(enabled = enabled, role = Role.RadioButton) { onSelect(value) }
                    .semantics { this.selected = on }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, style = Ix.key, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
        }
    }
}

/** A named switch: the name and what it does on the left, Off and On keys on the right. */
@Composable
internal fun SetSwitch(
    title: String,
    on: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    canTurnOn: Boolean = true
) {
    val c = LocalIndexColors.current
    Row(
        modifier = modifier.fillMaxWidth().semantics { stateDescription = if (on) "On" else "Off" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(title, style = Ix.title, color = c.ink, modifier = Modifier.weight(1f))
        Row(Modifier.height(40.dp), horizontalArrangement = Arrangement.spacedBy((-1.5).dp)) {
            listOf(false to "Off", true to "On").forEach { (value, label) ->
                val chosen = on == value
                val usable = value == on || !value || canTurnOn
                // "Off" chosen is a quiet filled key; only "On" takes the selection colour.
                val bg = when {
                    chosen && value -> c.active
                    chosen -> c.sunk
                    else -> Color.Transparent
                }
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .background(bg)
                        .border(1.5.dp, if (chosen && value) c.active else if (usable) c.line else c.hair)
                        .clickable(enabled = usable && !chosen, role = Role.Switch) { onChange(value) }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        style = Ix.key,
                        color = when {
                            chosen && value -> c.onActive
                            usable -> c.ink
                            else -> c.ink3
                        }
                    )
                }
            }
        }
    }
}

/** A fact as a table line: mono label left, value right, hairline under it. */
@Composable
internal fun SetFact(label: String, value: String, modifier: Modifier = Modifier, alert: Boolean = false) {
    val c = LocalIndexColors.current
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            IxLabel(label, Modifier.padding(top = 2.dp))
            Text(
                value,
                style = Ix.body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(600)),
                color = if (alert) c.accentInk else c.ink,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f)
            )
        }
        IxRule(thick = 1.dp, color = c.hair)
    }
}

/** Square progress bar; [fraction] `null` shows a full quiet bar for work without a known end. */
@Composable
internal fun SetProgress(fraction: Float?, modifier: Modifier = Modifier) {
    val c = LocalIndexColors.current
    Box(modifier.fillMaxWidth().height(6.dp).background(c.sunk)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth((fraction ?: 1f).coerceIn(0f, 1f)).background(if (fraction == null) c.ink3 else c.accent))
    }
}

/** Single-line outlined field; [secret] hides what is typed. */
@Composable
internal fun SetField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    secret: Boolean = false
) {
    val c = LocalIndexColors.current
    Box(
        modifier = modifier.fillMaxWidth().height(48.dp).border(1.5.dp, c.line).padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (value.isEmpty()) Text(placeholder, style = Ix.field, color = c.ink3, maxLines = 1)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = Ix.field.copy(color = c.ink),
            cursorBrush = SolidColor(c.accent),
            singleLine = true,
            visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** Heading of a block inside an opened section, with a hairline over it. */
@Composable
internal fun SetSubhead(title: String, status: String? = null) {
    val c = LocalIndexColors.current
    Column(Modifier.fillMaxWidth().padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        IxRule(thick = 1.dp, color = c.hair)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = Ix.title, color = c.ink, modifier = Modifier.weight(1f))
            if (status != null) IxLabel(status)
        }
    }
}
