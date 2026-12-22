package io.github.tebben.kist.core.engine.export

import io.github.tebben.kist.core.engine.AiSummaryText
import io.github.tebben.kist.core.engine.EventResolver
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.MemoryFile
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryMarkdown
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.PlaceLabels
import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale

/**
 * One memory as a plain Markdown file (ADR 0024): what the exporter writes and where. [folder] is relative to the
 * export root (`2026/12`), [noteName] and [media] live in that folder side by side, so the note links its files
 * by bare name and the set survives being moved anywhere.
 */
data class MarkdownExportEntry(
    val memoryId: Long,
    val folder: List<String>,
    val noteName: String,
    val markdown: String,
    /** Its photos and files in order, each with its name in the export; empty for a plain note, missing ones left out. */
    val media: List<ExportedFile>,
    /** Title for the index: the first line of the user's text, else the original file name, else the type. */
    val title: String,
    /** `YYYY-MM-DD HH:mm` the memory is filed under (the user's moved day when there is one). */
    val stamp: String
) {
    val notePath: String get() = (folder + noteName).joinToString("/")
}

/** One photo or file of a memory and the name it gets next to the note. */
data class ExportedFile(val file: MemoryFile, val name: String)

/**
 * Plain Markdown + media export (ADR 0024): the exit hatch next to the encrypted backup. Pure formatting, no I/O.
 *
 * Each memory becomes `YYYY/MM/YYYY-MM-DD-HHmm-<slug>.md` with YAML front matter (date, space, type, place, event,
 * tags, edits) and the user's own text as the body; its photo or file is copied next to it under the same base
 * name, numbered (`_1`, `_2`) when there are several. Dates are the ones the user sees: a day the user moved the memory to wins, the original save day goes in
 * `saved`. The AI summary and receipt facts are kept in the front matter as derived extras; OCR text is left out
 * because the original file travels with the note.
 */
object MarkdownExport {
    const val INDEX_NAME = "index.md"
    private const val MAX_SLUG = 48
    private const val MAX_TITLE = 72

    /**
     * Entries for [records] with file names unique per folder. [mediaExists] tells whether a vault file is
     * still on disk; a missing one is noted in the front matter instead of linked. [links] are the memories linked
     * to each other (ADR 0028), by id; each note lists its own as relative links.
     */
    fun entries(
        records: List<MemoryRecord>,
        today: LocalDate,
        links: Map<Long, List<Long>> = emptyMap(),
        mediaExists: (MemoryFile) -> Boolean = { true }
    ): List<MarkdownExportEntry> {
        val used = HashMap<String, MutableSet<String>>()
        // Every name first: a note can link to one that comes later.
        val places = LinkedHashMap<Long, NotePlace>()
        for (record in records) {
            val folder = folderFor(record)
            val taken = used.getOrPut(folder.joinToString("/")) { HashSet() }
            places[record.raw.id] = NotePlace(record, folder, uniqueBase(baseName(record), taken))
        }
        return places.values.map { place ->
            val linked = links[place.record.raw.id].orEmpty().mapNotNull(places::get)
            entry(place, linked, today, mediaExists)
        }
    }

    private class NotePlace(val record: MemoryRecord, val folder: List<String>, val base: String)

    /** Path of [to] as seen from the folder of [from]; both sides use `/` in every export. */
    private fun relativePath(from: NotePlace, to: NotePlace): String =
        if (from.folder == to.folder) "${to.base}.md"
        else "../".repeat(from.folder.size) + (to.folder + "${to.base}.md").joinToString("/")

    /** `2026-12-19-1430-lidl-bonnetje`: day and time it is filed under, then a slug of its title. */
    fun baseName(record: MemoryRecord): String {
        val time = record.raw.capturedTime.replace(":", "").take(4).ifEmpty { "0000" }
        val slug = slug(title(record)).ifEmpty { "memory" }
        return "${record.raw.capturedDate}-$time-$slug"
    }

    fun folderFor(record: MemoryRecord): List<String> {
        val date = record.raw.capturedDate
        val year = date.take(4).takeIf { it.length == 4 && it.all(Char::isDigit) } ?: "undated"
        val month = date.drop(5).take(2).takeIf { it.length == 2 && it.all(Char::isDigit) }
        return listOfNotNull(year, month)
    }

    /** What a person would call this memory: the first line of their text, else the file name, else its type. */
    fun title(record: MemoryRecord): String {
        val text = record.raw.text
        val line = if (CapturePlaceholders.isPlaceholder(text)) null else {
            MemoryMarkdown.toPlainText(text).lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
        }
        val fallback = record.raw.mediaName?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
            ?: record.mediaType?.label?.lowercase()?.replaceFirstChar { it.titlecase(Locale.ROOT) }
            ?: "Note"
        val title = line ?: fallback
        return if (title.length <= MAX_TITLE) title else title.take(MAX_TITLE - 1).trimEnd() + "…"
    }

    /** Lowercase ASCII kebab-case: `Café Ölstüb’n — 2x` → `cafe-olstubn-2x`. Safe on every file system. */
    fun slug(text: String): String {
        val ascii = Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        val words = ascii.lowercase(Locale.ROOT).replace(Regex("[’'`]"), "").split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        val out = StringBuilder()
        for (word in words) {
            val next = if (out.isEmpty()) word else "-$word"
            if (out.length + next.length > MAX_SLUG) break
            out.append(next)
        }
        return out.toString().ifEmpty { words.firstOrNull()?.take(MAX_SLUG).orEmpty() }
    }

    private fun uniqueBase(base: String, taken: MutableSet<String>): String {
        var candidate = base
        var n = 2
        while (!taken.add(candidate)) candidate = "$base-${n++}"
        return candidate
    }

    private fun entry(
        place: NotePlace,
        linked: List<NotePlace>,
        today: LocalDate,
        mediaExists: (MemoryFile) -> Boolean
    ): MarkdownExportEntry {
        val record = place.record
        val base = place.base
        val raw = record.raw
        val media = record.files.mapIndexedNotNull { index, file ->
            if (!mediaExists(file)) return@mapIndexedNotNull null
            val name = if (record.files.size == 1) base else "${base}_${index + 1}"
            val ext = file.extension ?: file.name?.substringAfterLast('.', "")?.lowercase()?.ifEmpty { null }
            ExportedFile(file, if (ext != null) "$name.$ext" else name)
        }
        val title = title(record)
        return MarkdownExportEntry(
            memoryId = raw.id,
            folder = place.folder,
            noteName = "$base.md",
            markdown = frontMatter(record, media, today, linked.map { it.record.raw.code }) +
                body(record, media, linked.map { "- [${linkText(title(it.record))}](${relativePath(place, it)})" }),
            media = media,
            title = title,
            stamp = "${raw.capturedDate} ${raw.capturedTime}"
        )
    }

    /** YAML front matter; only keys that have a value. */
    fun frontMatter(record: MemoryRecord, media: List<ExportedFile>, today: LocalDate, linkedCodes: List<String> = emptyList()): String {
        val raw = record.raw
        val derived = record.derived
        val y = YamlWriter()
        y.string("kist", raw.code)
        y.plain("date", raw.capturedDate)
        y.string("time", raw.capturedTime)
        if (raw.isRedated) y.string("saved", "${raw.originalDate} ${raw.originalTime ?: raw.capturedTime}".trim())
        y.plain("kind", kindName(raw.kind))
        record.mediaType?.let { y.plain("type", it.name.lowercase(Locale.ROOT)) }
        if (raw.userMediaType != null || raw.userKeepsNote) y.plain("type_set_by_you", "true")
        y.string("space", record.space.name)
        PlaceLabels.display(record)?.let { y.string("place", it) }
        record.location?.let { loc ->
            y.plain("latitude", String.format(Locale.ROOT, "%.6f", loc.latitude))
            y.plain("longitude", String.format(Locale.ROOT, "%.6f", loc.longitude))
        }
        if (raw.userEvent?.isNotEvent == true) {
            y.plain("event", "none")
            y.plain("event_set_by_you", "true")
        } else {
            EventResolver.resolve(record, today)?.let { event ->
                y.string("event", event.start.token)
                event.endDate?.let { y.plain("event_end", it.toString()) }
                if (event.isDue) y.plain("event_due", "true")
                event.venue?.let { y.string("event_venue", it) }
                if (event.isSetByUser) y.plain("event_set_by_you", "true")
            }
        }
        val tags = derived.tags.map { it.trim().removePrefix("#") }.filter { it.isNotBlank() }.distinct()
        if (tags.isNotEmpty()) y.list("tags", tags)
        if (linkedCodes.isNotEmpty()) y.list("linked", linkedCodes)
        if (raw.isEdited) {
            raw.editedAtIso?.let { y.string("edited", it.replace('T', ' ').take(16)) }
            y.string("original_text", raw.rawText)
        }
        if (record.files.size < 2) {
            raw.mediaName?.let { y.string("file_name", it) }
            media.firstOrNull()?.let { y.string("file", it.name) }
            if (record.files.isNotEmpty() && media.isEmpty()) y.plain("file_missing", "true")
        } else {
            record.files.mapNotNull { it.name }.takeIf { it.isNotEmpty() }?.let { y.list("file_names", it) }
            if (media.isNotEmpty()) y.list("files", media.map { it.name })
            (record.files.size - media.size).takeIf { it > 0 }?.let { y.plain("files_missing", it.toString()) }
        }
        derived.summary?.let { AiSummaryText.collapse(it) }?.takeIf { it.isNotBlank() }?.let { y.string("ai_summary", it) }
        derived.structuredFacts?.takeIf { it.isNotBlank() }?.let { y.string("receipt", it) }
        return "---\n" + y.text() + "---\n"
    }

    private fun body(record: MemoryRecord, media: List<ExportedFile>, linkedLines: List<String>): String {
        val text = record.raw.text.trim().takeUnless { CapturePlaceholders.isPlaceholder(it) }.orEmpty()
        val parts = mutableListOf<String>()
        if (text.isNotEmpty()) parts += text
        for ((file, name) in media) {
            parts += if (file.isImage) "![${linkText(title(record))}]($name)" else "[${linkText(file.name ?: name)}]($name)"
        }
        if (linkedLines.isNotEmpty()) parts += "## Linked\n\n" + linkedLines.joinToString("\n")
        return if (parts.isEmpty()) "" else "\n" + parts.joinToString("\n\n") + "\n"
    }

    /**
     * `index.md` at the export root: every memory newest first, grouped by month, linked by relative path.
     * [entries] are expected newest first (the Stream order).
     */
    fun index(entries: List<MarkdownExportEntry>, exportedAt: String, mediaCount: Int, appName: String = "Kist"): String =
        buildString {
            append("# $appName export\n\n")
            append("Exported $exportedAt · ${entries.size} memories · $mediaCount files.\n\n")
            append("Each memory is a Markdown file with its details in the front matter; ")
            append("its photos and files sit next to it under the same name.\n")
            var month: String? = null
            for (entry in entries) {
                val m = entry.stamp.take(7)
                if (m != month) {
                    month = m
                    append("\n## $m\n\n")
                }
                append("- ${entry.stamp} · [${linkText(entry.title)}](${entry.notePath})\n")
            }
        }

    private fun kindName(kind: MemoryKind): String = when (kind) {
        MemoryKind.FACT -> "note"
        MemoryKind.FILE -> "file"
        MemoryKind.PHOTO, MemoryKind.RECEIPT, MemoryKind.IMAGE -> "image"
    }

    private fun linkText(text: String): String =
        text.replace("\\", "\\\\").replace("[", "\\[").replace("]", "\\]").replace("\n", " ")

    /** Minimal YAML: strings double-quoted with escapes, so any user text stays valid. */
    private class YamlWriter {
        private val sb = StringBuilder()
        fun plain(key: String, value: String) { sb.append(key).append(": ").append(value).append('\n') }
        fun string(key: String, value: String) { sb.append(key).append(": ").append(quote(value)).append('\n') }
        fun list(key: String, values: List<String>) {
            sb.append(key).append(": [").append(values.joinToString(", ") { quote(it) }).append("]\n")
        }
        fun text(): String = sb.toString()

        private fun quote(value: String): String = buildString {
            append('"')
            for (ch in value) {
                when {
                    ch == '"' -> append("\\\"")
                    ch == '\\' -> append("\\\\")
                    ch == '\n' -> append("\\n")
                    ch == '\r' -> Unit
                    ch == '\t' -> append("\\t")
                    ch < ' ' -> append(String.format(Locale.ROOT, "\\x%02X", ch.code))
                    else -> append(ch)
                }
            }
            append('"')
        }
    }
}
