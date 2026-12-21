package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.MemoryMarkdown

/**
 * Builds the text a memory is embedded from, with each piece of information once.
 *
 * Mean-pooled embeddings weigh repeated text more heavily, and the embedder keeps only its first 512 tokens,
 * so a note that also appears in the summary would both skew the vector toward the note and push later
 * fields (tags, place, OCR) out of the window. Short, high-signal parts go first; long OCR text goes last.
 */
object EmbeddingDocument {

    data class Parts(
        /** The user's own text (effective text, including edits); a "Captured image" placeholder is left out. */
        val note: String?,
        val fileName: String? = null,
        /** VLM description of the image. */
        val caption: String? = null,
        /** LLM summary of what the memory adds; never the deterministic fallback, which only repeats [note]. */
        val aiSummary: String? = null,
        /** Deterministic receipt facts; other memories' facts are an excerpt of the note or OCR. */
        val receiptFacts: String? = null,
        val tags: List<String> = emptyList(),
        val location: String? = null,
        val ocrText: String? = null
    )

    fun build(parts: Parts): String {
        // Nearly every photo without a note would share these words, which pulls their vectors together.
        val note = parts.note?.takeUnless(CapturePlaceholders::isPlaceholder)
        return join(parts.copy(note = note)).ifEmpty { parts.note.orEmpty() }
    }

    private fun join(parts: Parts): String {
        val kept = mutableListOf<String>()
        val seen = StringBuilder(" ")
        // Markdown symbols carry no meaning for the embedder; the words do.
        listOfNotNull(
            parts.note?.let(MemoryMarkdown::toPlainText),
            parts.fileName,
            parts.caption?.let(MemoryMarkdown::toPlainText),
            parts.aiSummary?.let(MemoryMarkdown::toPlainText),
            parts.receiptFacts,
            parts.tags.joinToString(" ").ifBlank { null },
            parts.location,
            parts.ocrText
        ).forEach { part ->
            val text = part.trim()
            val norm = normalize(text)
            if (norm.isEmpty() || seen.contains(" $norm ")) return@forEach
            kept += text
            seen.append(norm).append(' ')
        }
        return kept.joinToString("\n")
    }

    private fun normalize(text: String): String =
        text.lowercase().replace(Regex("""[^\p{L}\p{N}#]+"""), " ").trim()
}
