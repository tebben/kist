package io.github.tebben.kist.core.engine

import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max

/** One `rec.onnx` call: the boxes it reads (indices into the detection list) and the shared padded tensor width. */
data class RecognitionBatch(
    val boxIndices: List<Int>,
    val tensorWidth: Int
)

/**
 * Groups detected text boxes into mini-batches for `rec.onnx`, the way PaddleOCR's own `predict_rec` does:
 * boxes are sorted by width-to-height ratio so each batch holds crops of similar width, and every crop in a
 * batch is right-padded to the widest one. A receipt with 60 boxes takes 8 runs instead of 60.
 *
 * A batch also closes once its widest crop would be more than [MAX_WIDTH_SPREAD] times its narrowest, so a
 * single long line never makes a batch of short prices pay for its padding.
 */
object RecognitionBatcher {

    const val DEFAULT_MAX_BATCH = 8

    /** Widest / narrowest crop width allowed within one batch. */
    const val MAX_WIDTH_SPREAD = 2.5f

    /**
     * Width-to-height ratio of [quad] as `rec.onnx` will see it. Tall boxes (height over 1,5× width) are read
     * rotated, so their ratio is height over width. Mirrors `PaddleOcrImagePrep.buildRecInputTensor`.
     */
    fun aspectRatio(quad: OcrQuad): Float {
        val edgeW = max(
            hypot(quad.tr.x - quad.tl.x, quad.tr.y - quad.tl.y),
            hypot(quad.br.x - quad.bl.x, quad.br.y - quad.bl.y)
        )
        val edgeH = max(
            hypot(quad.bl.x - quad.tl.x, quad.bl.y - quad.tl.y),
            hypot(quad.br.x - quad.tr.x, quad.br.y - quad.tr.y)
        )
        return if (isVertical(edgeW, edgeH)) edgeH / edgeW.coerceAtLeast(1f) else edgeW / edgeH.coerceAtLeast(1f)
    }

    fun isVertical(edgeW: Float, edgeH: Float): Boolean = edgeH > 1.5f * edgeW

    /** Crop width at height [recH] for [aspect], before padding. */
    fun resizedWidth(aspect: Float, recH: Int, maxRecW: Int): Int =
        ceil((recH * aspect).toDouble()).toInt().coerceIn(1, maxRecW)

    /**
     * Plans the batches for boxes with the given [aspects]. Every box index appears in exactly one batch.
     * [maxBatch] of 1 gives the old one-box-per-run behaviour.
     */
    fun plan(
        aspects: List<Float>,
        recH: Int,
        minRecW: Int,
        maxRecW: Int,
        maxBatch: Int = DEFAULT_MAX_BATCH
    ): List<RecognitionBatch> {
        if (aspects.isEmpty()) return emptyList()
        val limit = maxBatch.coerceAtLeast(1)
        val widths = aspects.map { resizedWidth(it, recH, maxRecW) }
        val order = aspects.indices.sortedBy { widths[it] }

        val batches = mutableListOf<RecognitionBatch>()
        var current = mutableListOf<Int>()
        fun close() {
            if (current.isEmpty()) return
            val widest = current.maxOf { widths[it] }
            batches += RecognitionBatch(current.toList(), max(minRecW, widest))
            current = mutableListOf()
        }
        for (index in order) {
            val narrowest = current.firstOrNull()?.let { widths[it] }
            val tooWide = narrowest != null && widths[index] > narrowest * MAX_WIDTH_SPREAD &&
                widths[index] > minRecW
            if (current.size >= limit || tooWide) close()
            current += index
        }
        close()
        return batches
    }
}

/**
 * Upside-down check for PaddleOCR. Phone photos of receipts and letters sometimes arrive rotated 180° (or 90°
 * the wrong way) with no EXIF hint; `rec.onnx` then reads garbage with low confidence. When the first read
 * looks like that, the engine reads the image again turned 180° and keeps whichever read is more confident.
 *
 * The thresholds are first guesses and need checking against real receipts on the phone.
 */
object OcrOrientationPolicy {

    /** Below this length-weighted mean confidence the first read is suspicious. */
    const val SUSPICIOUS_CONFIDENCE = 0.80f

    /** Fewer readable boxes than this share of all detected boxes is suspicious too. */
    const val MIN_KEPT_SHARE = 0.5f

    /** Too little text to judge; a flipped retry would cost more than it could win. */
    const val MIN_BOXES = 3

    /** Summary of one read: every decoded box, kept or not. */
    data class ReadQuality(
        val detectedBoxes: Int,
        val keptBoxes: Int,
        val weightedConfidence: Float
    )

    fun quality(decoded: List<CtcDecodedLine>, minConfidence: Float): ReadQuality {
        val nonBlank = decoded.filter { it.text.isNotBlank() }
        val totalChars = nonBlank.sumOf { it.text.length }
        val weighted = if (totalChars == 0) {
            0f
        } else {
            nonBlank.sumOf { it.confidence.toDouble() * it.text.length }.toFloat() / totalChars
        }
        return ReadQuality(
            detectedBoxes = decoded.size,
            keptBoxes = nonBlank.count { it.confidence >= minConfidence },
            weightedConfidence = weighted
        )
    }

    fun shouldTryFlipped(read: ReadQuality): Boolean {
        if (read.detectedBoxes < MIN_BOXES) return false
        val keptShare = read.keptBoxes.toFloat() / read.detectedBoxes
        return read.weightedConfidence < SUSPICIOUS_CONFIDENCE || keptShare < MIN_KEPT_SHARE
    }

    /** True when [flipped] is clearly the better read; ties keep the original orientation. */
    fun preferFlipped(original: ReadQuality, flipped: ReadQuality): Boolean =
        flipped.keptBoxes > 0 &&
            flipped.weightedConfidence > original.weightedConfidence + MIN_GAIN &&
            flipped.keptBoxes >= original.keptBoxes

    private const val MIN_GAIN = 0.05f
}
