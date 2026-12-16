package io.github.tebben.kist.core.model

/** Runtime role for on-device FOSS models managed in the Local Engine sheet. */
enum class ModelRole {
    LLM_VISION,
    EMBEDDING,
    OCR
}

/** Runtime lifecycle state of an on-device model. */
enum class ModelStatus {
    NOT_DOWNLOADED,
    DOWNLOADING,
    DOWNLOADED,
    ACTIVE,
    ERROR
}

/** RAM residency policy governing mutual exclusion and idle eviction. */
enum class ModelMemoryTier {
    WARM,
    HEAVY
}

/** Origin of locally installed model artifact weights. */
enum class ModelInstallSource {
    NONE,
    HUGGING_FACE,
    SIDELOAD
}

/** OS memory pressure tier mapped from Android ComponentCallbacks2 trim levels. */
enum class MemoryPressureLevel {
    BACKGROUND,
    MODERATE,
    CRITICAL
}

/** Expected artifact file required for a runnable local model bundle. */
data class ModelArtifactSpec(
    val localFileName: String,
    val downloadUrl: String,
    val expectedBytes: Long,
    val expectedSha256: String? = null,
    val allowedExtensions: Set<String> = setOf(
        localFileName.substringAfterLast('.', "").lowercase()
    ).filter { it.isNotEmpty() }.toSet()
)

/** Streaming progress snapshot during model download or SAF sideloading. */
data class ModelTransferProgress(
    val bytesTransferred: Long,
    val totalBytes: Long,
    val currentFileName: String,
    val fileIndex: Int,
    val fileCount: Int
) {
    val fraction: Float
        get() = if (totalBytes <= 0L) 0f else (bytesTransferred.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
}

/** Verified artifact file persisted on disk inside a model's directory. */
data class InstalledArtifactRecord(
    val localFileName: String,
    val sizeBytes: Long,
    val sha256: String
)

/** Manifest record for a completely installed model bundle. */
data class InstalledModelRecord(
    val modelId: String,
    val source: ModelInstallSource,
    val installedAtIso: String,
    val artifacts: List<InstalledArtifactRecord>
) {
    val totalBytes: Long
        get() = artifacts.sumOf { it.sizeBytes }

    val primarySha256: String?
        get() = artifacts.firstOrNull()?.sha256
}

/** Explicit failure modes surfaced cleanly in the Local Engine hardware sheet. */
sealed interface ModelTransferFailure {
    val userMessage: String

    data class AuthRequired(val modelName: String) : ModelTransferFailure {
        override val userMessage: String =
            "$modelName is gated on Hugging Face. Accept its license and add an HF token, or use IMPORT FILE."
    }

    data class NotFound(val fileName: String) : ModelTransferFailure {
        override val userMessage: String =
            "Remote file not found ($fileName). Check repo availability or use IMPORT FILE."
    }

    data class NetworkError(val detail: String) : ModelTransferFailure {
        override val userMessage: String = "Download failed: $detail"
    }

    data class ChecksumMismatch(
        val fileName: String,
        val expected: String,
        val actual: String
    ) : ModelTransferFailure {
        override val userMessage: String =
            "SHA-256 verification failed for $fileName (expected ${expected.take(12)}, got ${actual.take(12)})."
    }

    data class InvalidArtifact(
        val fileName: String,
        val reason: String
    ) : ModelTransferFailure {
        override val userMessage: String = reason
    }

    data class IoError(val detail: String) : ModelTransferFailure {
        override val userMessage: String = "Storage error: $detail"
    }

    data object Cancelled : ModelTransferFailure {
        override val userMessage: String = "Transfer cancelled."
    }

    data class UnknownModel(val modelId: String) : ModelTransferFailure {
        override val userMessage: String = "Unknown model catalog ID: $modelId"
    }
}

/** Outcome of a Hugging Face download or offline SAF import attempt. */
sealed interface ModelTransferResult {
    data class Success(val record: InstalledModelRecord) : ModelTransferResult
    data class PartialImport(
        val importedFiles: List<String>,
        val missingFiles: List<String>
    ) : ModelTransferResult
    data class Failure(val failure: ModelTransferFailure) : ModelTransferResult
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
    val status: ModelStatus,
    val memoryTier: ModelMemoryTier = if (role == ModelRole.EMBEDDING) ModelMemoryTier.WARM else ModelMemoryTier.HEAVY,
    val artifacts: List<ModelArtifactSpec> = emptyList(),
    val requiresHfToken: Boolean = false,
    val installedBytes: Long = 0L,
    val verifiedSha256: String? = null,
    val installSource: ModelInstallSource = ModelInstallSource.NONE,
    val transferProgress: ModelTransferProgress? = null,
    val errorMessage: String? = null,
    val partialArtifactNames: List<String> = emptyList(),
    val isSelectedForRole: Boolean = false,
    val recommendationBadge: String? = null,
    val isRuntimeWired: Boolean = false
)
