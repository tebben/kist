package io.github.tebben.kist.core.model

/** Supported capture silhouettes for Kist memories. */
enum class MemoryKind {
    FACT,
    PHOTO,
    RECEIPT
}

/** Background indexing lifecycle of derived enrichments. */
enum class EnrichmentStatus {
    PENDING,
    INDEXED,
    OCR_INDEXED,
    FAILED
}

/** Logical archive bucket used to organize memories and future chat scopes. */
data class Space(
    val id: Long,
    val code: String,
    val name: String,
    val description: String = "",
    val colorHex: Long
)

/**
 * Immutable user-captured raw truth.
 * Background enrichment and model re-indexing must never overwrite these fields.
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
    val exifLocation: String?
)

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
    val status: EnrichmentStatus
)

/** Joined view combining immutable raw truth, derived index metadata, and assigned [Space]. */
data class MemoryRecord(
    val raw: RawMemory,
    val derived: DerivedEnrichment,
    val space: Space
)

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

/** Runtime role for on-device FOSS models managed in the Local Engine sheet. */
enum class ModelRole {
    LLM_VISION,
    EMBEDDING,
    OCR
}

/** Runtime lifecycle state of an on-device model. */
enum class ModelStatus {
    NOT_DOWNLOADED,
    DOWNLOADED,
    ACTIVE
}

/** Metadata describing a local FOSS model entry in the Local Engine hardware sheet. */
data class LocalModelInfo(
    val id: String,
    val displayName: String,
    val role: ModelRole,
    val runtimeLabel: String,
    val sizeBytes: Long,
    val license: String,
    val details: String,
    val status: ModelStatus
)

/** Aggregated vault footprint shown in Local Engine and Vault headers. */
data class VaultStats(
    val memoryCount: Int,
    val totalSizeBytes: Long,
    val pipelineVersion: Int,
    val vectorDimensions: Int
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
        0xFF62605AL
    )
}
