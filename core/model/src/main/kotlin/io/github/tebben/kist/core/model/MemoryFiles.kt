package io.github.tebben.kist.core.model

/**
 * One photo or file of a memory (ADR 0030), as it was when it was added. A memory holds up to [MAX_PER_MEMORY] of
 * them in the order the user sees; the first one decides what the memory is.
 */
data class MemoryFile(
    /** `memory_files.id`; `0` for a file that only exists in a hand-made record. */
    val id: Long,
    val position: Int,
    /** [MemoryKind.IMAGE] or [MemoryKind.FILE]. */
    val kind: MemoryKind,
    val relPath: String,
    /** Original file name, when the sharing app gave one. */
    val name: String? = null,
    val modifiedIso: String? = null,
    /** When the photo was taken, from its own EXIF tags. */
    val takenAtIso: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    /**
     * What Kist read from this file. Records carry it only when the memory has more than one file: for a single file
     * [DerivedEnrichment] says the same.
     */
    val reading: FileReading? = null
) {
    val isImage: Boolean get() = kind != MemoryKind.FILE

    /** Lowercase extension of the vault copy (`pdf`, `jpg`, ...), or `null`. */
    val extension: String? get() = relPath.substringAfterLast('.', "").lowercase().ifEmpty { null }

    companion object {
        const val MAX_PER_MEMORY = 20

        /** Longest text all files of one memory keep together, so its row stays readable in one query. */
        const val MAX_MERGED_CHARS = 80_000

        /** The one file a record made without a file list has, from its [raw] columns. */
        fun of(raw: RawMemory): List<MemoryFile> = listOfNotNull(
            raw.mediaRelPath?.let { path ->
                MemoryFile(
                    id = 0,
                    position = 0,
                    kind = if (raw.kind == MemoryKind.FILE) MemoryKind.FILE else MemoryKind.IMAGE,
                    relPath = path,
                    name = raw.mediaName,
                    modifiedIso = raw.mediaModifiedIso
                )
            }
        )

        /**
         * What a memory captured as [captured] is with the [files] it has now: files can be added to a note, and the
         * last one taken off a photo leaves its words, a note. [hadFile] says it was captured with one.
         */
        fun kindOf(captured: MemoryKind, files: List<MemoryFile>, hadFile: Boolean): MemoryKind {
            val first = files.firstOrNull() ?: return if (hadFile) MemoryKind.FACT else captured
            // The kinds of old versions (PHOTO, RECEIPT) say more than "an image", so they stay while they are true.
            val stillTrue = captured != MemoryKind.FACT && (captured == MemoryKind.FILE) == (first.kind == MemoryKind.FILE)
            return if (stillTrue) captured else first.kind
        }

        /** The text of several files as one, in their order; each gives way equally when together they are too long. */
        fun mergeTexts(texts: List<String?>, maxChars: Int = MAX_MERGED_CHARS): String? {
            val kept = texts.filterNotNull().filter { it.isNotBlank() }
            if (kept.size < 2) return kept.firstOrNull()
            val separator = "\n\n"
            val room = maxChars - separator.length * (kept.size - 1)
            val whole = kept.sumOf { it.length } <= room
            return kept.joinToString(separator) { if (whole) it else it.take(room / kept.size) }
        }
    }
}

/** What Kist read from one file: rebuildable, stored in `memory_file_readings`. */
data class FileReading(
    val ocrText: String? = null,
    /** The local AI's description of this photo. */
    val caption: String? = null,
    val mediaType: MediaType? = null,
    val sha256: String? = null,
    /** OCR model that read [ocrText], or `null` when none was needed or none was installed. */
    val ocrModelId: String? = null,
    /** `true` once the file was really read, even if it holds no text; an unread one is read on the next pass. */
    val isComplete: Boolean = false
)
