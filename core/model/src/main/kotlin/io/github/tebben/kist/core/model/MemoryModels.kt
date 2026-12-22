package io.github.tebben.kist.core.model

/**
 * What the user captured, stored immutably in `raw_memories.kind`.
 *
 * New image captures are always [IMAGE] and small files (PDF, plain text, Markdown) are [FILE]: the user
 * never says what they are, and their [MediaType] is detected during enrichment. [PHOTO] and [RECEIPT] are
 * legacy explicit captures from before automatic detection; a legacy [RECEIPT] stays a receipt, a legacy
 * [PHOTO] is re-detected like [IMAGE].
 */
enum class MemoryKind {
    FACT,
    PHOTO,
    RECEIPT,
    IMAGE,
    FILE
}

/**
 * Detected content type of an image or file memory, stored in the rebuildable
 * `derived_enrichments.media_type`. Images can be any type; files are [TICKET], [RECEIPT], [RECIPE], or
 * [DOCUMENT]; notes are plain (`null`) or [RECIPE].
 */
enum class MediaType(val label: String, val tag: String) {
    /** Camera photo of a scene, object, or person with little readable text. */
    PHOTO("PHOTO", "#photo"),

    /** Screen capture of an app, website, or chat. */
    SCREENSHOT("SCREENSHOT", "#screenshot"),

    /** Paper or digital purchase receipt; drives deterministic receipt fact extraction. */
    RECEIPT("RECEIPT", "#receipt"),

    /** Event, travel, or boarding ticket (e-ticket PDF, boarding pass, concert or train ticket). */
    TICKET("TICKET", "#ticket"),

    /** Cooking or baking recipe: a pasted recipe or recipe link, a cookbook page, or a saved recipe file. */
    RECIPE("RECIPE", "#recipe"),

    /** Text-dense image or file that is not a receipt or screenshot (letter, manual, label, note file). */
    DOCUMENT("DOCUMENT", "#document");

    companion object {
        /**
         * Effective type of a memory: for notes `null` (plain note) or [RECIPE], the legacy explicit choice for
         * [MemoryKind.RECEIPT], otherwise the [detected] type. Not yet detected, an image shows as [PHOTO] and a
         * file as [DOCUMENT].
         */
        fun resolve(kind: MemoryKind, detected: MediaType?): MediaType? = when (kind) {
            MemoryKind.FACT -> detected?.takeIf { it in NOTE_TYPES }
            MemoryKind.RECEIPT -> RECEIPT
            MemoryKind.PHOTO, MemoryKind.IMAGE -> detected ?: PHOTO
            MemoryKind.FILE -> detected ?: DOCUMENT
        }

        /** Types a note can have besides plain note. */
        val NOTE_TYPES: List<MediaType> = listOf(RECIPE)

        /**
         * The user's pick for [raw] (including "keep as plain note"), otherwise [resolve] of the [detected] type. A
         * pick that files added or removed later made impossible is passed over: only a note is kept plain, and only
         * a picture is a photo or a screenshot.
         */
        fun effective(raw: RawMemory, detected: MediaType?): MediaType? {
            if (raw.userKeepsNote && raw.kind == MemoryKind.FACT) return null
            val isPicture = raw.kind != MemoryKind.FACT && raw.kind != MemoryKind.FILE
            return raw.userMediaType?.takeIf { isPicture || (it != PHOTO && it != SCREENSHOT) } ?: resolve(raw.kind, detected)
        }

        /** Value stored in `memory_user_types.media_type` when the user keeps a note plain. */
        const val USER_TYPE_NOTE = "NOTE"

        fun fromName(name: String?): MediaType? = entries.firstOrNull { it.name == name }

        /**
         * Types a user may pick for a [kind] when detection got it wrong. For notes this is only [RECIPE]; the
         * Inspector adds a NOTE choice that keeps a note plain (see [RawMemory.userKeepsNote]).
         */
        fun choicesFor(kind: MemoryKind): List<MediaType> = when (kind) {
            MemoryKind.FACT -> NOTE_TYPES
            MemoryKind.FILE -> listOf(RECEIPT, TICKET, RECIPE, DOCUMENT)
            MemoryKind.PHOTO, MemoryKind.RECEIPT, MemoryKind.IMAGE -> entries
        }
    }
}

/** Default `raw_text` stored when a capture has no user-typed text. */
object CapturePlaceholders {
    const val NOTE = "Saved note"
    const val IMAGE = "Captured image"
    const val FILE = "Saved file"
    val all = setOf(NOTE, IMAGE, FILE, "Captured photo", "Captured receipt")

    fun forKind(kind: MemoryKind): String = when (kind) {
        MemoryKind.FACT -> NOTE
        MemoryKind.PHOTO -> "Captured photo"
        MemoryKind.RECEIPT -> "Captured receipt"
        MemoryKind.IMAGE -> IMAGE
        MemoryKind.FILE -> FILE
    }

    /** True when [text] is a generated placeholder rather than something the user typed. */
    fun isPlaceholder(text: String): Boolean = all.any { it.equals(text.trim(), ignoreCase = true) }
}

/** Background indexing lifecycle of derived enrichments. */
enum class EnrichmentStatus {
    PENDING,
    INDEXED,
    OCR_INDEXED,
    /** Enriched by the local LLM/VLM (caption, summary, tags) on top of OCR/embedding indexing. */
    LLM_INDEXED,
    /** The first read (OCR / file text, type, search vectors) failed; see [EnrichmentFailure]. */
    FAILED
}

/** Which enrichment step failed: the read that makes a memory searchable, or the local AI pass on top of it. */
enum class EnrichmentStage {
    /** OCR or file text, type detection, facts, dates and search vectors. */
    INDEX,
    /** Local LLM/VLM caption, summary and tags. */
    AI;

    companion object {
        fun fromName(name: String?): EnrichmentStage? = entries.firstOrNull { it.name == name }
    }
}

/**
 * Last failed enrichment step of one memory, kept in the rebuildable `enrichment_failures` table until that step
 * succeeds (the next pass, the memory's RE-INDEX key, or **Re-index vault**). [reason] is short and for humans.
 */
data class EnrichmentFailure(
    val stage: EnrichmentStage,
    val reason: String,
    val failedAtIso: String
)

/** Logical archive bucket used to organize memories and future chat scopes. */
data class Space(
    val id: Long,
    val code: String,
    val name: String,
    val description: String = "",
    val colorHex: Long
)

/**
 * Immutable user-captured raw truth plus an optional user-authored text overlay.
 *
 * [rawText] is the original capture and is never rewritten. [editedText] lives in the separate
 * `memory_user_edits` table; it is written only by explicit user edits and never by enrichment or
 * re-indexing. Everything that displays or indexes memory content should read [text].
 */
data class RawMemory(
    val id: Long,
    val code: String,
    val kind: MemoryKind,
    val rawText: String,
    val mediaRelPath: String?,
    val capturedAtIso: String,
    val capturedDate: String,
    val capturedTime: String,
    val exifLocation: String?,
    val editedText: String? = null,
    val editedAtIso: String? = null,
    /** Original file name of an attached image or file (e.g. `factuur-2026-1234.pdf`), when known. */
    val mediaName: String? = null,
    /**
     * Type the user picked in the Inspector (`memory_user_types` overlay, never written by enrichment);
     * overrides detection. `null` means "use the detected type".
     */
    val userMediaType: MediaType? = null,
    /**
     * The user marked this note as a plain note in the Inspector (`memory_user_types.media_type = 'NOTE'`), so a
     * detected [MediaType.RECIPE] is ignored.
     */
    val userKeepsNote: Boolean = false,
    /**
     * The day the memory was saved, when the user moved it to another day in the Inspector
     * (`memory_user_dates` overlay, ADR 0022). [capturedDate] / [capturedTime] then hold the user's pick, which
     * Stream order, Vault, Ask and the header all read; `raw_memories` keeps the original. `null` when not moved.
     */
    val originalDate: String? = null,
    val originalTime: String? = null,
    /** Last-modified time the sharing app reported for the attached file (`YYYY-MM-DDTHH:mm:ss`), when known. */
    val mediaModifiedIso: String? = null,
    /** The user's fix of this memory's event (ADR 0023), or `null` to let Kist decide. */
    val userEvent: UserEvent? = null
) {
    /** Current user-facing content: the latest user edit, otherwise the original capture. */
    val text: String get() = editedText ?: rawText

    /** Lowercase extension of [mediaRelPath] (`pdf`, `txt`, `md`, `jpg`, ...), or `null` without media. */
    val mediaExtension: String? get() = mediaRelPath?.substringAfterLast('.', "")?.lowercase()?.ifEmpty { null }

    val isEdited: Boolean get() = editedText != null

    /** True when the user moved this memory to another day (see [originalDate]). */
    val isRedated: Boolean get() = originalDate != null

    /** The day the memory was saved on, whether or not it was moved since. */
    val savedDate: String get() = originalDate ?: capturedDate
}

/** Re-indexable AI/OCR metadata derived from a [RawMemory]. */
data class DerivedEnrichment(
    val memoryId: Long,
    val spaceId: Long,
    val isSpaceUserLocked: Boolean = false,
    val ocrText: String?,
    val summary: String?,
    val structuredFacts: String?,
    val tags: List<String>,
    val pipelineVersion: Int,
    val modelId: String,
    val status: EnrichmentStatus,
    /** Detected image content type; `null` for notes and for images not yet enriched. */
    val mediaType: MediaType? = null,
    /** SHA-256 of the vault media file, for exact-duplicate checks. */
    val mediaSha256: String? = null,
    /** Dates (and times) mentioned in the memory's text, oldest first as found. */
    val eventDates: List<EventDate> = emptyList(),
    /** Last enrichment step that failed and has not succeeded since, or `null`. */
    val failure: EnrichmentFailure? = null
)

/** Joined view combining immutable raw truth, derived index metadata, and assigned [Space]. */
data class MemoryRecord(
    val raw: RawMemory,
    val derived: DerivedEnrichment,
    val space: Space,
    /** Coordinates recorded at capture (EXIF or opt-in device location), if any. */
    val location: MemoryLocation? = null,
    /** Rebuildable place labels for [location]; see [PlaceLabels]. */
    val place: MemoryPlace? = null,
    /** Every photo and file in the user's order (ADR 0030); [RawMemory.mediaRelPath] and its name are the first one's. */
    val files: List<MemoryFile> = MemoryFile.of(raw)
) {
    /** Effective type: the user's pick, otherwise detection (see [MediaType.resolve]); `null` for plain notes. */
    val mediaType: MediaType? get() = MediaType.effective(raw, derived.mediaType)

    /** Names of all its files, for search; `null` when none has one. */
    val fileNames: String?
        get() = if (files.size < 2) raw.mediaName else files.mapNotNull { it.name }.distinct().joinToString(" ").ifEmpty { null }

    /** Descriptions of the photos one by one, when there are several. */
    val photoCaptions: List<String> get() = files.mapNotNull { it.reading?.caption }
}

/** Grounded reference linking an answer citation back to a raw memory. */
data class SourceCitation(
    val memoryId: Long,
    val memoryCode: String,
    val title: String,
    val capturedDate: String,
    val space: Space,
    val kind: MemoryKind,
    val mediaRelPath: String?
)

/** Final output of the deterministic hybrid recall harness. */
data class AskResult(
    val question: String,
    val answer: String,
    val citations: List<SourceCitation>,
    val usedDateMath: Boolean,
    val usedModelId: String
)

/** Aggregated vault footprint shown in Settings and Vault headers. */
data class VaultStats(
    val memoryCount: Int,
    val totalSizeBytes: Long,
    val pipelineVersion: Int,
    val vectorDimensions: Int,
    val activeEmbeddingModelId: String = "",
    val staleVectorCount: Int = 0,
    /** Image memories not yet read by the real OCR model. */
    val pendingImageOcrCount: Int = 0,
    /** Image / file memories never typed by media-type detection (captured before it existed). */
    val undetectedMediaCount: Int = 0,
    val pendingLlmEnrichmentCount: Int = 0,
    /** Memories whose last read or AI pass failed (see [EnrichmentFailure]). */
    val failedCount: Int = 0
)

/** Location counts for the Places page in Settings. */
data class PlaceStats(
    /** Memories with coordinates. */
    val locatedCount: Int = 0,
    /** Located memories inside a known place (never geocoded, kept out of search). */
    val inKnownPlaceCount: Int = 0,
    /** Located memories outside known places that the Android Geocoder has not named yet. */
    val geocodableCount: Int = 0
)

/** Built-in Inbox fallback Space; users define all custom Spaces themselves. */
object DefaultSpaces {
    val Inbox = Space(
        id = 1L,
        code = "INBOX",
        name = "Inbox",
        description = "Uncategorized captures",
        colorHex = 0xFF62605AL
    )
}

/** Field Index swatch palette offered when creating a new user Space. */
object SpaceColorPalette {
    val options: List<Long> = listOf(
        0xFFE84C1EL,
        0xFF2B5B84L,
        0xFF2E6F4EL,
        0xFFB58318L,
        0xFF7B4B94L,
        0xFF62605AL,
        0xFFC2407AL,
        0xFF2A8C88L,
        0xFF4A7FD0L,
        0xFF8FA126L,
        0xFF9A5B36L,
        0xFF5B5FC7L
    )
}

/** Vault filter chips next to the Space chips. */
enum class VaultFilter(val label: String) {
    NOTES("NOTES"),
    PHOTOS("PHOTOS"),
    SCREENSHOTS("SCREENSHOTS"),
    RECEIPTS("RECEIPTS"),
    TICKETS("TICKETS"),
    RECIPES("RECIPES"),
    DOCUMENTS("DOCUMENTS");

    fun matches(record: MemoryRecord, today: java.time.LocalDate): Boolean = when (this) {
        NOTES -> record.mediaType == null
        PHOTOS -> record.mediaType == MediaType.PHOTO
        SCREENSHOTS -> record.mediaType == MediaType.SCREENSHOT
        RECEIPTS -> record.mediaType == MediaType.RECEIPT
        TICKETS -> record.mediaType == MediaType.TICKET
        RECIPES -> record.mediaType == MediaType.RECIPE
        DOCUMENTS -> record.mediaType == MediaType.DOCUMENT
    }
}

/** Why [record] looks like a duplicate of the memory being inspected. */
data class DuplicateMatch(val record: MemoryRecord, val reason: Reason) {
    enum class Reason(val label: String) {
        /** Byte-identical media file. */
        SAME_FILE("SAME FILE"),

        /** Same date and total, compatible store: e.g. the paper receipt and the emailed PDF. */
        SAME_RECEIPT("SAME STORE, TOTAL & DATE")
    }
}
