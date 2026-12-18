package io.github.tebben.kist.core.engine

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 2D coordinate in image pixel space. */
data class Point2D(
    val x: Float,
    val y: Float
)

/** Oriented quadrilateral (`tl -> tr -> br -> bl`) detected by DBNet. */
data class OcrQuad(
    val tl: Point2D,
    val tr: Point2D,
    val br: Point2D,
    val bl: Point2D,
    val score: Float
) {
    val minX: Float get() = minOf(tl.x, tr.x, br.x, bl.x)
    val maxX: Float get() = maxOf(tl.x, tr.x, br.x, bl.x)
    val minY: Float get() = minOf(tl.y, tr.y, br.y, bl.y)
    val maxY: Float get() = maxOf(tl.y, tr.y, br.y, bl.y)
    val centerX: Float get() = (tl.x + tr.x + br.x + bl.x) * 0.25f
    val centerY: Float get() = (tl.y + tr.y + br.y + bl.y) * 0.25f
    val width: Float get() = maxX - minX
    val height: Float get() = maxY - minY
}

/** Recognized text snippet paired with its image quad and CTC confidence. */
data class RecognizedTextBox(
    val quad: OcrQuad,
    val text: String,
    val confidence: Float
)

/**
 * Pure-JVM DBNet text-detection post-processor and reading-order line assembler
 * matching `PP-OCRv5_mobile_det_onnx` parameters without OpenCV JNI dependencies.
 */
object DbNetPostProcessor {

    private data class RectParams(
        val ux: Float,
        val uy: Float,
        val minU: Float,
        val maxU: Float,
        val minV: Float,
        val maxV: Float
    ) {
        val width: Float get() = maxU - minU
        val height: Float get() = maxV - minV
    }

    /**
     * Scales `(origWidth, origHeight)` so the longer side targets [limitSideLen] (default `960`),
     * rounding both dimensions to the nearest multiple of 32 (minimum `32`).
     */
    fun computeResizeDimensions(
        origWidth: Int,
        origHeight: Int,
        limitSideLen: Int = 960
    ): Pair<Int, Int> {
        require(origWidth > 0 && origHeight > 0) { "Image dimensions must be positive" }
        val longSide = max(origWidth, origHeight)
        val ratio = limitSideLen.toFloat() / longSide.toFloat()
        val detW = roundToMultipleOf32((origWidth * ratio).roundToInt())
        val detH = roundToMultipleOf32((origHeight * ratio).roundToInt())
        return detW to detH
    }

    /**
     * Extracts unclipped text quads from a DBNet `[mapHeight, mapWidth]` probability map
     * and scales coordinates into `(origWidth, origHeight)`.
     */
    fun detectBoxes(
        probMap: FloatArray,
        mapWidth: Int,
        mapHeight: Int,
        origWidth: Int,
        origHeight: Int,
        thresh: Float = 0.3f,
        boxThresh: Float = 0.6f,
        unclipRatio: Float = 1.5f,
        minSize: Float = 3f,
        maxCandidates: Int = 1000
    ): List<OcrQuad> {
        if (mapWidth <= 0 || mapHeight <= 0 || origWidth <= 0 || origHeight <= 0) return emptyList()
        val total = mapWidth * mapHeight
        if (probMap.size < total) return emptyList()

        val visited = BooleanArray(total)
        val queue = IntArray(total)
        val candidates = mutableListOf<OcrQuad>()
        val boundaryPoints = mutableListOf<Point2D>()

        for (startIdx in 0 until total) {
            if (visited[startIdx] || probMap[startIdx] <= thresh) continue

            visited[startIdx] = true
            var head = 0
            var tail = 0
            queue[tail++] = startIdx

            var minPx = Int.MAX_VALUE
            var maxPx = Int.MIN_VALUE
            var minPy = Int.MAX_VALUE
            var maxPy = Int.MIN_VALUE
            boundaryPoints.clear()

            while (head < tail) {
                val curr = queue[head++]
                val px = curr % mapWidth
                val py = curr / mapWidth
                if (px < minPx) minPx = px
                if (px > maxPx) maxPx = px
                if (py < minPy) minPy = py
                if (py > maxPy) maxPy = py

                var isBoundary = px == 0 || px == mapWidth - 1 || py == 0 || py == mapHeight - 1

                if (px > 0) {
                    val nb = curr - 1
                    if (probMap[nb] > thresh) {
                        if (!visited[nb]) { visited[nb] = true; queue[tail++] = nb }
                    } else {
                        isBoundary = true
                    }
                }
                if (px < mapWidth - 1) {
                    val nb = curr + 1
                    if (probMap[nb] > thresh) {
                        if (!visited[nb]) { visited[nb] = true; queue[tail++] = nb }
                    } else {
                        isBoundary = true
                    }
                }
                if (py > 0) {
                    val nb = curr - mapWidth
                    if (probMap[nb] > thresh) {
                        if (!visited[nb]) { visited[nb] = true; queue[tail++] = nb }
                    } else {
                        isBoundary = true
                    }
                }
                if (py < mapHeight - 1) {
                    val nb = curr + mapWidth
                    if (probMap[nb] > thresh) {
                        if (!visited[nb]) { visited[nb] = true; queue[tail++] = nb }
                    } else {
                        isBoundary = true
                    }
                }

                if (isBoundary) {
                    boundaryPoints += Point2D(px + 0.5f, py + 0.5f)
                }
            }

            if (tail < 4) continue

            val rect = computeMinAreaRect(boundaryPoints, minPx, maxPx, minPy, maxPy)
            if (min(rect.width, rect.height) < minSize) continue

            val boxScore = computeMeanScore(probMap, mapWidth, rect, minPx, maxPx, minPy, maxPy)
            if (boxScore < boxThresh) continue

            val quad = expandAndScaleQuad(
                rect = rect,
                unclipRatio = unclipRatio,
                scaleX = origWidth.toFloat() / mapWidth.toFloat(),
                scaleY = origHeight.toFloat() / mapHeight.toFloat(),
                origWidth = origWidth.toFloat(),
                origHeight = origHeight.toFloat(),
                score = boxScore
            )
            candidates += quad
        }

        return if (candidates.size <= maxCandidates) {
            candidates
        } else {
            candidates.sortedByDescending { it.score }.take(maxCandidates)
        }
    }

    /** Groups recognized boxes into horizontal reading-order rows (`top -> bottom`, `left -> right`). */
    fun assembleLines(boxes: List<RecognizedTextBox>): String {
        val valid = boxes.filter { it.text.isNotBlank() }.sortedBy { it.quad.centerY }
        if (valid.isEmpty()) return ""

        val rows = mutableListOf<MutableList<RecognizedTextBox>>()
        for (box in valid) {
            val targetRow = rows.lastOrNull { row ->
                val rowAvgY = row.map { it.quad.centerY }.average().toFloat()
                val rowAvgH = row.map { it.quad.height }.average().toFloat()
                val threshold = 0.5f * min(box.quad.height, rowAvgH).coerceAtLeast(1f)
                abs(box.quad.centerY - rowAvgY) <= threshold
            }
            if (targetRow != null) {
                targetRow += box
            } else {
                rows += mutableListOf(box)
            }
        }

        return rows
            .sortedBy { row -> row.map { it.quad.centerY }.average() }
            .joinToString("\n") { row ->
                row.sortedBy { it.quad.minX }.joinToString(" ") { it.text.trim() }
            }
    }

    private fun computeMinAreaRect(
        boundaryPoints: List<Point2D>,
        minPx: Int,
        maxPx: Int,
        minPy: Int,
        maxPy: Int
    ): RectParams {
        val hull = convexHull(boundaryPoints)
        if (hull.size < 3) {
            return RectParams(
                ux = 1f,
                uy = 0f,
                minU = minPx.toFloat(),
                maxU = maxPx + 1f,
                minV = minPy.toFloat(),
                maxV = maxPy + 1f
            )
        }

        var bestArea = Float.MAX_VALUE
        var bestRect: RectParams? = null

        for (i in hull.indices) {
            val a = hull[i]
            val b = hull[(i + 1) % hull.size]
            val dx = b.x - a.x
            val dy = b.y - a.y
            val len = hypot(dx, dy)
            if (len < 1e-5f) continue

            val ux = dx / len
            val uy = dy / len

            var minU = Float.MAX_VALUE
            var maxU = -Float.MAX_VALUE
            var minV = Float.MAX_VALUE
            var maxV = -Float.MAX_VALUE

            for (p in hull) {
                val u = p.x * ux + p.y * uy
                val v = -p.x * uy + p.y * ux
                if (u < minU) minU = u
                if (u > maxU) maxU = u
                if (v < minV) minV = v
                if (v > maxV) maxV = v
            }

            // Expand by half pixel on each face so pixel extent reflects raster coverage.
            val eMinU = minU - 0.5f
            val eMaxU = maxU + 0.5f
            val eMinV = minV - 0.5f
            val eMaxV = maxV + 0.5f
            val area = (eMaxU - eMinU) * (eMaxV - eMinV)
            if (area < bestArea) {
                bestArea = area
                bestRect = RectParams(ux, uy, eMinU, eMaxU, eMinV, eMaxV)
            }
        }

        return bestRect ?: RectParams(
            ux = 1f,
            uy = 0f,
            minU = minPx.toFloat(),
            maxU = maxPx + 1f,
            minV = minPy.toFloat(),
            maxV = maxPy + 1f
        )
    }

    private fun computeMeanScore(
        probMap: FloatArray,
        mapWidth: Int,
        rect: RectParams,
        minPx: Int,
        maxPx: Int,
        minPy: Int,
        maxPy: Int
    ): Float {
        var sum = 0.0
        var count = 0
        val eps = 1e-4f
        for (py in minPy..maxPy) {
            val y = py + 0.5f
            val rowOffset = py * mapWidth
            for (px in minPx..maxPx) {
                val x = px + 0.5f
                val u = x * rect.ux + y * rect.uy
                val v = -x * rect.uy + y * rect.ux
                if (u >= rect.minU - eps && u <= rect.maxU + eps &&
                    v >= rect.minV - eps && v <= rect.maxV + eps
                ) {
                    sum += probMap[rowOffset + px]
                    count++
                }
            }
        }
        return if (count > 0) (sum / count).toFloat() else 0f
    }

    private fun expandAndScaleQuad(
        rect: RectParams,
        unclipRatio: Float,
        scaleX: Float,
        scaleY: Float,
        origWidth: Float,
        origHeight: Float,
        score: Float
    ): OcrQuad {
        val w = rect.width
        val h = rect.height
        val d = if (w + h > 0f) (w * h * unclipRatio) / (2f * (w + h)) else 0f

        val u0 = rect.minU - d
        val u1 = rect.maxU + d
        val v0 = rect.minV - d
        val v1 = rect.maxV + d

        val rawCorners = listOf(
            toScaledPoint(u0, v0, rect, scaleX, scaleY, origWidth, origHeight),
            toScaledPoint(u1, v0, rect, scaleX, scaleY, origWidth, origHeight),
            toScaledPoint(u1, v1, rect, scaleX, scaleY, origWidth, origHeight),
            toScaledPoint(u0, v1, rect, scaleX, scaleY, origWidth, origHeight)
        )
        return orderQuad(rawCorners, score)
    }

    private fun toScaledPoint(
        u: Float,
        v: Float,
        rect: RectParams,
        scaleX: Float,
        scaleY: Float,
        origWidth: Float,
        origHeight: Float
    ): Point2D {
        val xMap = u * rect.ux - v * rect.uy
        val yMap = u * rect.uy + v * rect.ux
        return Point2D(
            x = (xMap * scaleX).coerceIn(0f, origWidth),
            y = (yMap * scaleY).coerceIn(0f, origHeight)
        )
    }

    private fun orderQuad(corners: List<Point2D>, score: Float): OcrQuad {
        val byX = corners.sortedWith(compareBy<Point2D> { it.x }.thenBy { it.y })
        val left = byX.subList(0, 2).sortedBy { it.y }
        val tl = left[0]
        val bl = left[1]

        val right = byX.subList(2, 4).sortedBy { p ->
            val dx = p.x - tl.x
            val dy = p.y - tl.y
            dx * dx + dy * dy
        }
        val tr = right[0]
        val br = right[1]
        return OcrQuad(tl = tl, tr = tr, br = br, bl = bl, score = score)
    }

    private fun convexHull(points: List<Point2D>): List<Point2D> {
        if (points.size <= 3) return points
        val sorted = points.sortedWith(compareBy<Point2D> { it.x }.thenBy { it.y })
        val lower = mutableListOf<Point2D>()
        for (p in sorted) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0f) {
                lower.removeAt(lower.size - 1)
            }
            lower += p
        }
        val upper = mutableListOf<Point2D>()
        for (p in sorted.asReversed()) {
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0f) {
                upper.removeAt(upper.size - 1)
            }
            upper += p
        }
        lower.removeAt(lower.size - 1)
        upper.removeAt(upper.size - 1)
        return lower + upper
    }

    private fun cross(o: Point2D, a: Point2D, b: Point2D): Float =
        (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)

    private fun roundToMultipleOf32(value: Int): Int =
        ((value + 16) / 32 * 32).coerceAtLeast(32)
}
