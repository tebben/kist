package io.github.tebben.kist.ui.index

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.composed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.core.engine.EventResolver
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.ui.EventChange
import io.github.tebben.kist.ui.MemoryChanges
import io.github.tebben.kist.ui.TypeChange
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale

/** What the event line of the edit page will do on Save. */
private sealed interface EventDraft {
    /** Leave it as it is. */
    data object Keep : EventDraft
    data class On(val date: LocalDate) : EventDraft
    /** This memory has a date in it, but it is not something to attend or pay. */
    data object None : EventDraft
    /** Drop the user's choice and let Kist read the date from the text again. */
    data object Auto : EventDraft
}

// `[\:` not `[:`: Android's ICU regex reads `[:` as a POSIX property and throws on device.
private val TIME = Regex("""^([01]?\d|2[0-3])(?:[\:.]?([0-5]\d))?$""")

/** `9`, `930`, `9.30` and `09:30` as a time; `null` when [text] is not one. */
internal fun parseTimeField(text: String): LocalTime? =
    TIME.find(text.trim())?.let { LocalTime.of(it.groupValues[1].toInt(), it.groupValues[2].ifEmpty { "0" }.toInt()) }

/**
 * Everything about a memory that can be changed, on one page: its title and note, the Space and type it is filed
 * under, its photos and files, the day it was saved, and the day something happens. Nothing is written until Save; Cancel leaves the
 * memory as it was, and Back asks first when something was changed.
 *
 * The page works on the memory as it was when it opened. Kist may still be reading it, so [current] can move on
 * underneath; Save writes only what the user changed here and leaves the rest to what Kist found.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MemoryEditPage(current: MemoryRecord, spaces: List<Space>, edits: MemoryEdits, resolveMediaFile: (String?) -> File?, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalIndexColors.current
    val today = KistClock.today()
    val record = remember(current.raw.id) { current }
    val userNote = userNoteOf(record)
    val parts = remember(record.raw.id) { userNote?.let(::noteParts) }
    val event = remember(record) { EventResolver.resolve(record, today) }
    val savedDay = remember(record) { IxDates.parse(record.raw.capturedDate) ?: today }

    var title by remember(record.raw.id) { mutableStateOf(parts?.title.orEmpty()) }
    var note by remember(record.raw.id) { mutableStateOf(parts?.let { if (it.title != null) it.body else userNote.orEmpty() }.orEmpty()) }
    var spaceId by remember(record.raw.id) { mutableStateOf(record.space.id) }
    var type by remember(record.raw.id) { mutableStateOf(record.mediaType) }
    var day by remember(record.raw.id) { mutableStateOf(savedDay) }
    var pickDay by remember { mutableStateOf(false) }
    var eventDraft by remember(record.raw.id) { mutableStateOf<EventDraft>(EventDraft.Keep) }
    var pickEvent by remember { mutableStateOf(false) }
    var timeText by remember(record.raw.id) { mutableStateOf(event?.start?.time?.toString().orEmpty()) }
    // Suggestions only offer choices, so they may grow while the page is open (OCR still running).
    val eventSuggestions = remember(current) { EventResolver.suggestions(current, event?.start?.date, today) }
    var problem by remember(record.raw.id) { mutableStateOf<String?>(null) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val savedFiles = remember(record.raw.id) { record.files.map { EditFile.Saved(it, resolveMediaFile(it.relPath)) } }
    var files by remember(record.raw.id) { mutableStateOf<List<EditFile>>(savedFiles) }
    var confirmRemoval by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberAttachmentPicker { picked ->
        scope.launch {
            val added = withContext(Dispatchers.IO) { picked.map { EditFile.Picked(it, describePicked(context, it).isImage) } }
            val (kept, left) = withinLimit(files, added)
            files = kept
            problem = overLimitWords(left)
        }
    }
    val removed = savedFiles.count { it !in files }
    // Files decide what a memory is: a note that gets a photo is one, and a photo that loses its last is a note.
    val kind = when {
        files.isEmpty() -> MemoryKind.FACT
        files == savedFiles -> record.raw.kind
        else -> if (files.first().isImage) MemoryKind.IMAGE else MemoryKind.FILE
    }

    fun changes(): MemoryChanges {
        val text = (parts ?: NoteParts(null, "")).rejoin(title, note)
        val time = parseTimeField(timeText)
        val before = userNote?.trim()?.replace("\r\n", "\n").orEmpty()
        // A photo or file whose words are all removed goes back to having none; a note always has text (see save).
        val newText = text.ifEmpty { CapturePlaceholders.forKind(kind) }
        val eventChange = when (val draft = eventDraft) {
            EventDraft.Keep -> if (event != null && time != event.start.time) EventChange.Set(EventDate(event.start.date, time)) else null
            is EventDraft.On -> EventChange.Set(EventDate(draft.date, time))
            EventDraft.None -> EventChange.Set(null)
            EventDraft.Auto -> EventChange.Reset
        }
        return MemoryChanges(
            text = newText.takeIf { text != before },
            spaceId = spaceId.takeIf { it != record.space.id },
            type = if (type != record.mediaType) TypeChange(type, keepAsNote = type == null) else null,
            day = day.takeIf { it != savedDay },
            event = eventChange,
            files = files.map { it.slot }.takeIf { files != savedFiles }
        )
    }

    fun save() {
        val hasTime = eventDraft is EventDraft.On || (eventDraft == EventDraft.Keep && event != null)
        problem = when {
            hasTime && timeText.isNotBlank() && parseTimeField(timeText) == null -> "\"$timeText\" is not a time. Write it like 09:30, or pick All day."
            kind == MemoryKind.FACT && title.isBlank() && note.isBlank() -> "A note needs some text. To remove it, use Delete on its page."
            else -> null
        }
        if (problem != null) return
        if (removed > 0 && !confirmRemoval) {
            confirmRemoval = true
            return
        }
        edits.onSave(changes())
        onClose()
    }

    fun leave() {
        if (changes().isEmpty) onClose() else confirmDiscard = true
    }

    BackHandler(onBack = ::leave)

    Column(modifier.fillMaxSize().background(c.bg).clickable(interactionSource = null, indication = null) {}) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
            PageHeader("", "Edit", onBack = ::leave) { IxLabel(record.raw.code, modifier = Modifier.padding(bottom = 9.dp)) }

            EditLabel("Title", "The first line. It is what the list shows.")
            IxLineField(title, { title = it.replace("\n", " ") }, "Name it in a few words", Ix.heavy(24f, -0.03f).copy(lineHeight = 29.sp), singleLine = false)

            EditLabel("Note", when {
                kind == MemoryKind.FACT -> null
                files.size > 1 -> "Your own words about these ${if (files.all { it.isImage }) "photos" else "files"}."
                else -> "Your own words about this ${if (kind == MemoryKind.FILE) "file" else "photo"}."
            })
            IxLineField(note, { note = it }, "Anything worth remembering", Ix.reading, singleLine = false, minHeight = 96)

            EditLabel(
                "Photos and files",
                when (files.size) {
                    0 -> "Add photos or files to this note."
                    1 -> null
                    else -> "The first one shows in the list. Hold one and drag it to change the order."
                }
            )
            EditFiles(files, { files = it }, picker, Modifier.padding(horizontal = 16.dp))

            EditLabel("Space")
            FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                spaces.forEach { space -> EditChip(space.name, spaceId == space.id, Color(space.colorHex)) { spaceId = space.id } }
            }

            val types = MediaType.choicesFor(record.raw.kind)
            if (types.isNotEmpty()) {
                EditLabel("Type", "Kist guesses this. Correct it here and it stays.")
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (record.raw.kind == MemoryKind.FACT) EditChip("Note", type == null) { type = null }
                    types.forEach { choice -> EditChip(typeName(choice), type == choice) { type = choice } }
                }
            }

            EditLabel("Saved on", "Move it back to the day it happened.")
            ValueLine(IxDates.long(day), if (pickDay) "Done" else "Change") { pickDay = !pickDay }
            if (pickDay) {
                val found = edits.dateSuggestions.filter { it.date != day }.distinctBy { it.date }.take(4)
                if (found.isNotEmpty() || day != savedDay) {
                    FlowRow(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        found.forEach { suggestion -> EditChip("${IxDates.full(suggestion.date)} · ${suggestion.label.lowercase(Locale.ROOT)}", false) { day = suggestion.date } }
                        if (day != savedDay) EditChip("Back to ${IxDates.full(savedDay)}", false) { day = savedDay }
                    }
                }
                IxDayPicker(day, { day = it }, lastDay = today, today = today, modifier = Modifier.scrollIntoViewOnce().padding(horizontal = 16.dp, vertical = 10.dp))
            }

            EditLabel("Event", "A day this is for: an appointment, a concert, a payment. It shows in the calendar.")
            val shownEvent = when (val draft = eventDraft) {
                EventDraft.Keep -> event?.start?.date
                is EventDraft.On -> draft.date
                EventDraft.None -> null
                EventDraft.Auto -> remember(current) { EventResolver.detect(current, today) }?.start?.date
            }
            ValueLine(
                when {
                    shownEvent != null -> IxDates.long(shownEvent)
                    eventDraft == EventDraft.None -> "Not an event"
                    else -> "No date"
                },
                if (pickEvent) "Done" else if (shownEvent == null) "Set a day" else "Change"
            ) { pickEvent = !pickEvent }
            if (shownEvent != null) {
                Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    IxLabel("Time")
                    BasicTextField(
                        value = timeText,
                        onValueChange = { typed -> timeText = typed.filter { it.isDigit() || it == ':' || it == '.' }.take(5) },
                        textStyle = Ix.heavy(20f, -0.02f).copy(color = c.ink, textAlign = TextAlign.Center),
                        cursorBrush = SolidColor(c.accent),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(92.dp).border(1.5.dp, c.line).padding(vertical = 8.dp),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.Center) {
                                if (timeText.isEmpty()) Text("--:--", style = Ix.heavy(20f, -0.02f), color = c.ink3)
                                inner()
                            }
                        }
                    )
                    EditChip("All day", timeText.isBlank()) { timeText = "" }
                }
            }
            if (pickEvent) {
                FlowRow(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    eventSuggestions.filter { it.date != shownEvent }.distinctBy { it.date }.take(4).forEach { suggestion ->
                        EditChip("${IxDates.full(suggestion.date)} · ${suggestion.label.lowercase(Locale.ROOT)}", false) { eventDraft = EventDraft.On(suggestion.date) }
                    }
                    if (shownEvent != null) EditChip("Not an event", false) { eventDraft = EventDraft.None; pickEvent = false }
                    if (event?.isSetByUser == true || record.raw.userEvent != null) EditChip("Let Kist decide", eventDraft == EventDraft.Auto) { eventDraft = EventDraft.Auto }
                }
                IxDayPicker(shownEvent ?: today, { eventDraft = EventDraft.On(it) }, lastDay = null, today = today, modifier = Modifier.scrollIntoViewOnce().padding(horizontal = 16.dp, vertical = 10.dp))
            }
        }
        problem?.let { Text(it, style = Ix.body, color = c.accentInk, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) }
        PageFoot("Cancel", onClose) {
            IxKey("Save", ::save, Modifier.width(168.dp), icon = IxGlyph.CHECK, style = IxKeyStyle.PRIMARY)
        }
    }
    if (confirmRemoval) {
        IxDialog(onDismiss = { confirmRemoval = false }) {
            Text(if (removed == 1) "Remove this ${if (savedFiles.first { it !in files }.isImage) "photo" else "file"}?" else "Remove $removed files?", style = Ix.heavy(26f, -0.03f), color = c.ink)
            Text("Saving deletes ${if (removed == 1) "it" else "them"} from Kist. This cannot be undone.", style = Ix.body, color = c.ink2, modifier = Modifier.padding(top = 8.dp, bottom = 16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IxKey("Keep editing", { confirmRemoval = false }, Modifier.weight(1f))
                IxKey("Remove", ::save, Modifier.weight(1f), icon = IxGlyph.TRASH, style = IxKeyStyle.FILLED)
            }
        }
    }
    if (confirmDiscard) {
        IxDialog(onDismiss = { confirmDiscard = false }) {
            Text("Leave without saving?", style = Ix.heavy(26f, -0.03f), color = c.ink)
            Text("Your changes to this memory are not saved yet.", style = Ix.body, color = c.ink2, modifier = Modifier.padding(top = 8.dp, bottom = 16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IxKey("Discard", onClose, Modifier.weight(1f))
                IxKey("Keep editing", { confirmDiscard = false }, Modifier.weight(1f), style = IxKeyStyle.PRIMARY)
            }
        }
    }
}

private fun typeName(type: MediaType): String = type.label.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }

/** Section label of the edit page, with one plain line on what the field is for. */
@Composable
private fun EditLabel(label: String, help: String? = null) {
    val c = LocalIndexColors.current
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 8.dp)) {
        IxRule(thick = 1.5.dp, color = c.line)
        IxLabel(label, color = c.ink, modifier = Modifier.padding(top = 8.dp))
        if (help != null) Text(help, style = Ix.body.copy(fontSize = 13.5.sp, lineHeight = 18.sp), color = c.ink3)
    }
}

/** Text straight on the page with an orange cursor: the same writing line as the bar. */
@Composable
private fun IxLineField(value: String, onValueChange: (String) -> Unit, placeholder: String, style: TextStyle, singleLine: Boolean, minHeight: Int = 40) {
    val c = LocalIndexColors.current
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        textStyle = style.copy(color = c.ink),
        cursorBrush = SolidColor(c.accent),
        singleLine = singleLine,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = minHeight.dp),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) Text(placeholder, style = style, color = c.ink3)
                inner()
            }
        }
    )
}

/** A value with the word that changes it on the right. */
@Composable
private fun ValueLine(value: String, action: String, onAction: () -> Unit) {
    val c = LocalIndexColors.current
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onAction).padding(horizontal = 16.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(value, style = Ix.heavy(20f, -0.025f), color = c.ink, modifier = Modifier.weight(1f))
        IxKey(action, onAction, height = 38.dp)
    }
}

/** A choice: outlined, or filled when it is the one picked; a Space carries its colour square. */
@Composable
private fun EditChip(label: String, selected: Boolean, swatch: Color? = null, onClick: () -> Unit) {
    val c = LocalIndexColors.current
    val fg = if (selected) c.onActive else c.ink
    Row(
        Modifier
            .height(40.dp)
            .background(if (selected) c.active else Color.Transparent)
            .border(1.5.dp, if (selected) c.active else c.line)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (swatch != null) Box(Modifier.size(10.dp).background(swatch).border(1.dp, fg.copy(alpha = 0.35f)))
        Text(label, style = Ix.key, color = fg, maxLines = 1)
    }
}

/**
 * A month as a ruled grid, Monday first. The picked day is a filled square, today is underlined, and days after
 * [lastDay] cannot be picked.
 */
@Composable
internal fun IxDayPicker(selected: LocalDate, onSelect: (LocalDate) -> Unit, lastDay: LocalDate?, today: LocalDate, modifier: Modifier = Modifier) {
    val c = LocalIndexColors.current
    var shown by remember(selected) { mutableStateOf(YearMonth.from(selected)) }
    val latest = lastDay?.let(YearMonth::from)
    Column(modifier.fillMaxWidth().border(1.5.dp, c.line)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${shown.month.getDisplayName(DateTextStyle.FULL, Locale.ENGLISH)} ${shown.year}",
                style = Ix.heavy(18f, -0.02f),
                color = c.ink,
                modifier = Modifier.weight(1f)
            )
            IxKey(null, { shown = shown.minusYears(1) }, Modifier.width(46.dp), icon = IxGlyph.DOWN, style = IxKeyStyle.PLAIN, height = 46.dp, description = "A year back")
            IxKey(null, { shown = shown.minusMonths(1) }, Modifier.width(46.dp), icon = IxGlyph.BACK, style = IxKeyStyle.PLAIN, height = 46.dp, description = "Previous month")
            val canAdvance = latest == null || shown < latest
            IxKey(null, { if (canAdvance) shown = shown.plusMonths(1) }, Modifier.width(46.dp), icon = IxGlyph.FORWARD, style = IxKeyStyle.PLAIN, height = 46.dp, description = "Next month")
        }
        IxRule(thick = 1.dp, color = c.line)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su").forEach { day ->
                Text(day.uppercase(), style = Ix.label.copy(fontSize = 11.sp), color = c.ink3, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
        val first = shown.atDay(1)
        val lead = first.dayOfWeek.value - 1
        val cells = lead + shown.lengthOfMonth()
        for (week in 0 until (cells + 6) / 7) {
            Row(Modifier.fillMaxWidth()) {
                for (slot in 0 until 7) {
                    val number = week * 7 + slot - lead + 1
                    if (number < 1 || number > shown.lengthOfMonth()) {
                        Box(Modifier.weight(1f).height(42.dp))
                    } else {
                        val date = shown.atDay(number)
                        val off = lastDay != null && date > lastDay
                        val picked = date == selected
                        Box(
                            Modifier.weight(1f).height(42.dp).background(if (picked) c.active else Color.Transparent)
                                .clickable(enabled = !off, role = Role.RadioButton) { onSelect(date) },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    number.toString(),
                                    style = Ix.title.copy(fontSize = 15.sp, fontWeight = FontWeight(if (picked || date == today) 750 else 500)),
                                    color = when {
                                        picked -> c.onActive
                                        off -> c.ink3.copy(alpha = 0.45f)
                                        else -> c.ink
                                    }
                                )
                                if (date == today) Box(Modifier.width(14.dp).height(2.dp).background(if (picked) c.onActive else c.accent))
                            }
                        }
                    }
                }
            }
        }
        Box(Modifier.height(6.dp))
    }
}

/** Scrolls the page so this part is fully in view when it first appears (a picker that opens below the fold). */
private fun Modifier.scrollIntoViewOnce(): Modifier = composed {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) { requester.bringIntoView() }
    bringIntoViewRequester(requester)
}
