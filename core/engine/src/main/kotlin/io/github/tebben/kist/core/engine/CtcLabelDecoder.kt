package io.github.tebben.kist.core.engine

import kotlin.math.exp

/** Decoded text line and mean token probability from CTC greedy decoding. */
data class CtcDecodedLine(
    val text: String,
    val confidence: Float
)

/**
 * PaddleOCR-compatible CTC greedy label decoder.
 * Index `0` is reserved for the CTC blank token, `1..N` map to [characterDict], and
 * trailing space class `N + 1` is aligned dynamically with the model output class count.
 */
class CtcLabelDecoder(
    private val characterDict: List<String>,
    private val useSpaceChar: Boolean = true,
    expectedNumClasses: Int? = null
) {
    private val tokens: List<String> = buildList(characterDict.size + 2) {
        add("") // index 0 = CTC blank
        addAll(characterDict)
        val appendSpace = when (expectedNumClasses) {
            characterDict.size + 2 -> true
            characterDict.size + 1 -> false
            else -> useSpaceChar
        }
        if (appendSpace) {
            add(" ")
        }
    }

    /**
     * Decodes a flattened `[timeSteps, numClasses]` CTC logit or probability buffer.
     * Supports both already-softmaxed outputs (`[0, 1]`) and raw unnormalized logits.
     */
    fun decode(output: FloatArray, timeSteps: Int, numClasses: Int): CtcDecodedLine {
        if (timeSteps <= 0 || numClasses <= 0 || output.size < timeSteps * numClasses) {
            return CtcDecodedLine(text = "", confidence = 0f)
        }

        val sb = StringBuilder()
        var prevIdx = -1
        var confSum = 0.0
        var confCount = 0

        for (t in 0 until timeSteps) {
            val rowOffset = t * numClasses
            var bestIdx = 0
            var maxVal = output[rowOffset]
            var minVal = maxVal

            for (c in 1 until numClasses) {
                val v = output[rowOffset + c]
                if (v > maxVal) {
                    maxVal = v
                    bestIdx = c
                }
                if (v < minVal) {
                    minVal = v
                }
            }

            if (bestIdx != 0 && bestIdx != prevIdx) {
                val token = resolveToken(bestIdx, numClasses)
                if (token != null) {
                    sb.append(token)
                    val prob = computeConfidence(output, rowOffset, numClasses, maxVal, minVal)
                    confSum += prob
                    confCount++
                }
            }
            prevIdx = bestIdx
        }

        val text = sb.toString().trim()
        val meanConf = if (confCount > 0) (confSum / confCount).toFloat() else 0f
        return CtcDecodedLine(text = text, confidence = meanConf)
    }

    private fun resolveToken(index: Int, numClasses: Int): String? {
        if (index in tokens.indices) {
            return tokens[index]
        }
        if (index == characterDict.size + 1 && numClasses == characterDict.size + 2) {
            return " "
        }
        return null
    }

    private fun computeConfidence(
        output: FloatArray,
        rowOffset: Int,
        numClasses: Int,
        maxVal: Float,
        minVal: Float
    ): Float {
        if (minVal >= -0.001f && maxVal <= 1.001f) {
            return maxVal.coerceIn(0f, 1f)
        }
        var expSum = 0.0
        for (c in 0 until numClasses) {
            expSum += exp((output[rowOffset + c] - maxVal).toDouble())
        }
        return if (expSum > 0.0) (1.0 / expSum).toFloat().coerceIn(0f, 1f) else 0f
    }
}
