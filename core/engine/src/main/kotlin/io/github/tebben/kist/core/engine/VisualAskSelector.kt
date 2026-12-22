package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.MemoryFile
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord

/** Selected image record and its absolute file path for query-time VLM inspection in Ask. */
data class VisualAttachment(
    val record: MemoryRecord,
    val imagePath: String,
    val photo: MemoryFile
)

/**
 * Decides whether Ask should attach a single retrieved image for Gemma's vision encoder.
 * Pure text, note, file, and spending-sum questions return `null` so they never pay vision-encoder latency.
 */
object VisualAskSelector {

    private val IMAGE_KINDS = setOf(MemoryKind.IMAGE, MemoryKind.PHOTO, MemoryKind.RECEIPT)
    private const val SPARSE_TEXT_MAX_CHARS = 30

    private val VISUAL_CUE_PATTERN = Regex(
        """(?i)\b(?:photos?|pictures?|pics?|images?|screenshots?|colou?rs?|wear|wearing|wore|looks?\s+like|""" +
            """background|foreground|label|sticker|read|what'?s\s+on|what\s+is\s+on|show|showing|shown|visible|""" +
            """see\s+in|pictured|depicted|holding|written\s+on|printed\s+on|whiteboard|""" +
            """foto'?s|foto|afbeeldingen?|plaatje|schermafbeelding|kleuren?|draag|draagt|droeg|""" +
            """aan\s+had|aanheeft|ziet\s+eruit|eruit\s+ziet|eruitziet|achtergrond|voorgrond|etiket|""" +
            """lees|lezen|wat\s+staat\s+(?:er\s+)?op|laat\s+zien|te\s+zien|zichtbaar|geschreven\s+op|gedrukt\s+op)\b"""
    )

    fun isVisualQuestion(question: String): Boolean = VISUAL_CUE_PATTERN.containsMatchIn(question)

    fun hasSparseText(record: MemoryRecord): Boolean =
        record.derived.ocrText.isNullOrBlank() &&
            (CapturePlaceholders.isPlaceholder(record.raw.text) || record.raw.text.trim().length <= SPARSE_TEXT_MAX_CHARS)

    /**
     * Picks at most one image candidate to attach to Gemma's interactive prompt, or `null` when
     * vision inspection is not warranted. Of a memory with several photos it is the one in [matched], else the first.
     */
    fun select(
        question: String,
        candidates: List<MemoryRecord>,
        imageHitIds: Set<Long>,
        hasSpendingSummary: Boolean,
        resolveMediaPath: (String?) -> String?,
        /** The photo or file the question is about, by memory id ([MatchedFile]). */
        matched: Map<Long, MemoryFile> = emptyMap()
    ): VisualAttachment? {
        if (hasSpendingSummary || candidates.isEmpty()) return null

        fun resolveEligible(rec: MemoryRecord): VisualAttachment? {
            if (rec.raw.kind !in IMAGE_KINDS && rec.files.size < 2) return null
            val photo = matched[rec.raw.id]?.takeIf { it.isImage } ?: rec.files.firstOrNull { it.isImage } ?: return null
            val path = resolveMediaPath(photo.relPath)?.takeIf { it.isNotBlank() } ?: return null
            return VisualAttachment(rec, path, photo)
        }

        val visualQuestion = isVisualQuestion(question)
        val top = candidates.first()
        resolveEligible(top)?.let { eligibleTop ->
            if (visualQuestion || top.raw.id in imageHitIds || hasSparseText(top)) {
                return eligibleTop
            }
        }
        if (visualQuestion) {
            return candidates.firstNotNullOfOrNull(::resolveEligible)
        }
        if (imageHitIds.isNotEmpty()) {
            return candidates.take(2).firstOrNull { it.raw.id in imageHitIds }?.let(::resolveEligible)
        }
        return null
    }
}
