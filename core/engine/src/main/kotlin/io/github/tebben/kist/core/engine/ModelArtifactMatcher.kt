package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.LocalModelInfo
import io.github.tebben.kist.core.model.ModelArtifactSpec
import io.github.tebben.kist.core.model.ModelRole

/** Outcome of mapping a user-selected SAF filename onto a model's expected artifact spec. */
sealed interface ArtifactMatchResult {
    data class Matched(val spec: ModelArtifactSpec) : ArtifactMatchResult
    data class Rejected(val reason: String) : ArtifactMatchResult
}

/** Validates and routes sideloaded files to canonical artifact filenames per model bundle. */
object ModelArtifactMatcher {

    fun match(model: LocalModelInfo, incomingFileName: String): ArtifactMatchResult {
        val cleanName = incomingFileName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
        if (cleanName.isEmpty()) {
            return ArtifactMatchResult.Rejected("Selected file has no filename.")
        }

        val ext = cleanName.substringAfterLast('.', "").lowercase()
        val exact = model.artifacts.firstOrNull { it.localFileName.equals(cleanName, ignoreCase = true) }
        if (exact != null) {
            return ArtifactMatchResult.Matched(exact)
        }

        if (model.artifacts.size == 1) {
            val single = model.artifacts.first()
            if (ext in single.allowedExtensions) {
                return ArtifactMatchResult.Matched(single)
            }
        } else {
            val mapped = matchMultiArtifact(model, cleanName.lowercase(), ext)
            if (mapped != null) {
                return ArtifactMatchResult.Matched(mapped)
            }
        }

        val expectedNames = model.artifacts.joinToString(", ") { it.localFileName }
        return ArtifactMatchResult.Rejected(
            "Unsupported file '$cleanName' for ${model.displayName}. Expected: $expectedNames"
        )
    }

    private fun matchMultiArtifact(
        model: LocalModelInfo,
        lowerName: String,
        ext: String
    ): ModelArtifactSpec? {
        return when (model.role) {
            ModelRole.OCR -> when {
                ext == "onnx" && "det" in lowerName ->
                    model.artifacts.firstOrNull { it.localFileName == "det.onnx" }
                ext == "onnx" && "rec" in lowerName ->
                    model.artifacts.firstOrNull { it.localFileName == "rec.onnx" }
                ext in setOf("yml", "yaml", "txt") ->
                    model.artifacts.firstOrNull { it.localFileName == "rec_config.yml" }
                else -> null
            }

            ModelRole.EMBEDDING -> when (ext) {
                "onnx_data" -> model.artifacts.firstOrNull { it.localFileName == "model_q4.onnx_data" }
                "onnx" -> model.artifacts.firstOrNull { it.localFileName == "model_q4.onnx" }
                "json" -> model.artifacts.firstOrNull { it.localFileName == "tokenizer.json" }
                else -> null
            }

            ModelRole.LLM_VISION -> null
        }
    }
}
