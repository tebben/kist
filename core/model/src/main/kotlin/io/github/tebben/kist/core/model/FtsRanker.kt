package io.github.tebben.kist.core.model

import kotlin.math.ln

/**
 * Relevance score for one FTS4 match from its `matchinfo(memory_fts, 'pcnx')` blob, so word search returns the
 * best matches instead of the first rows SQLite happens to find (FTS4 has no built-in ranking).
 *
 * BM25-style: per query term and column, a saturating term frequency times the term's inverse document
 * frequency, weighted per column. Pure Kotlin so it is tested on the JVM.
 */
object FtsRanker {

    /** Term-frequency saturation (BM25 `k1`); a 10th occurrence adds little over the 3rd. */
    private const val K1 = 1.2

    /**
     * [matchinfo] is the `pcnx` array: phrase count `p`, column count `c`, row count `n`, then for each phrase and
     * column three values: hits in this row, hits in all rows, rows with at least one hit.
     * [columnWeights] are indexed by FTS column; missing entries weigh 1.
     */
    fun score(matchinfo: IntArray, columnWeights: DoubleArray): Double {
        if (matchinfo.size < 3) return 0.0
        val phrases = matchinfo[0]
        val columns = matchinfo[1]
        val rows = matchinfo[2].coerceAtLeast(1)
        if (matchinfo.size < 3 + phrases * columns * 3) return 0.0
        var score = 0.0
        for (p in 0 until phrases) {
            for (c in 0 until columns) {
                val base = 3 + (p * columns + c) * 3
                val hitsHere = matchinfo[base]
                if (hitsHere == 0) continue
                val docsWithHit = matchinfo[base + 2]
                val idf = ln(1.0 + (rows - docsWithHit + 0.5) / (docsWithHit + 0.5))
                val tf = hitsHere * (K1 + 1) / (hitsHere + K1)
                score += columnWeights.getOrElse(c) { 1.0 } * tf * idf
            }
        }
        return score
    }

    /** Decodes SQLite's matchinfo blob: 32-bit unsigned integers in the device's byte order (little-endian on Android). */
    fun decode(blob: ByteArray): IntArray {
        val count = blob.size / 4
        return IntArray(count) { i ->
            val o = i * 4
            (blob[o].toInt() and 0xff) or
                ((blob[o + 1].toInt() and 0xff) shl 8) or
                ((blob[o + 2].toInt() and 0xff) shl 16) or
                ((blob[o + 3].toInt() and 0xff) shl 24)
        }
    }
}
