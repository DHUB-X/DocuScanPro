package com.docuscan.pro.engine

import android.graphics.Bitmap
import android.graphics.PointF
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class QuadCorners(
    val topLeft: PointF,
    val topRight: PointF,
    val bottomRight: PointF,
    val bottomLeft: PointF,
    val confidence: Float = 0f
) {
    fun asList(): List<PointF> = listOf(topLeft, topRight, bottomRight, bottomLeft)

    companion object {
        fun defaultInset(margin: Float = 0.06f): QuadCorners = QuadCorners(
            topLeft = PointF(margin, margin),
            topRight = PointF(1f - margin, margin),
            bottomRight = PointF(1f - margin, 1f - margin),
            bottomLeft = PointF(margin, 1f - margin),
            confidence = 0f
        )

        fun fullFrame(): QuadCorners = QuadCorners(
            topLeft = PointF(0.01f, 0.01f),
            topRight = PointF(0.99f, 0.01f),
            bottomRight = PointF(0.99f, 0.99f),
            bottomLeft = PointF(0.01f, 0.99f),
            confidence = 1f
        )
    }
}

/**
 * Clean-room, fast (~20-35ms) 4-corner document edge detector.
 * Combines two complementary cues:
 * 1. Adaptive bright-paper region segmentation + boundary line fitting (best for paper on dark/wood desks).
 * 2. Sobel edge gradient scanning from frame borders inward + RANSAC-like line fitting (best for light desks).
 * Always validates convexity, area ratio, and corner angles to avoid twisted or crooked cuts.
 */
object DocumentDetector {

    fun detectDocumentCorners(source: Bitmap): QuadCorners {
        val maxDim = 320
        val scale = min(maxDim.toFloat() / source.width, maxDim.toFloat() / source.height).coerceAtMost(1f)
        val w = (source.width * scale).roundToInt().coerceAtLeast(64)
        val h = (source.height * scale).roundToInt().coerceAtLeast(64)

        val small = Bitmap.createScaledBitmap(source, w, h, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        small.recycle()

        val luma = IntArray(w * h)
        val chroma = IntArray(w * h)
        for (i in px.indices) {
            val p = px[i]
            val r = (p ushr 16) and 0xFF
            val g = (p ushr 8) and 0xFF
            val b = p and 0xFF
            luma[i] = (r * 77 + g * 150 + b * 29) ushr 8
            chroma[i] = max(r, max(g, b)) - min(r, min(g, b))
        }

        // Strategy 1: Paper-vs-Background bright region detector
        val paperQuad = detectByPaperMask(luma, chroma, w, h)
        if (paperQuad != null && paperQuad.confidence >= 0.55f) {
            return paperQuad
        }

        // Strategy 2: Sobel Gradient Edge Boundary detector
        val edgeQuad = detectBySobelBoundaries(luma, w, h)
        if (edgeQuad != null && edgeQuad.confidence >= 0.45f) {
            return edgeQuad
        }

        return paperQuad ?: edgeQuad ?: QuadCorners.defaultInset(0.05f)
    }

    private fun detectByPaperMask(luma: IntArray, chroma: IntArray, w: Int, h: Int): QuadCorners? {
        // Estimate border background brightness from outer 5% ring
        var borderSum = 0L
        var borderCnt = 0
        val ring = max(3, min(w, h) / 24)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if (x < ring || x >= w - ring || y < ring || y >= h - ring) {
                    borderSum += luma[row + x]
                    borderCnt++
                }
            }
        }
        val borderMean = if (borderCnt > 0) (borderSum / borderCnt).toInt() else 100

        // Estimate center document brightness from middle 40% box
        var centerSum = 0L
        var centerCnt = 0
        for (y in (h * 3 / 10) until (h * 7 / 10)) {
            val row = y * w
            for (x in (w * 3 / 10) until (w * 7 / 10)) {
                centerSum += luma[row + x]
                centerCnt++
            }
        }
        val centerMean = if (centerCnt > 0) (centerSum / centerCnt).toInt() else 180

        // Need noticeable brightness separation between paper and table
        if (centerMean - borderMean < 18) return null

        val threshold = (borderMean + ((centerMean - borderMean) * 0.48f)).toInt().coerceIn(70, 215)

        // Build binary paper mask
        val mask = BooleanArray(w * h)
        var fgCount = 0
        for (i in mask.indices) {
            val isPaper = luma[i] >= threshold && chroma[i] < 72
            mask[i] = isPaper
            if (isPaper) fgCount++
        }

        val areaRatio = fgCount.toFloat() / (w * h)
        if (areaRatio < 0.14f || areaRatio > 0.95f) return null

        // Keep only the largest 4-connected component (seeded near center or highest-area blob)
        val visited = BooleanArray(w * h)
        val queue = IntArray(w * h)
        var bestComponent = IntArray(0)
        var bestSize = 0

        for (startY in 2 until h - 2 step 2) {
            for (startX in 2 until w - 2 step 2) {
                val startIdx = startY * w + startX
                if (!mask[startIdx] || visited[startIdx]) continue
                var head = 0
                var tail = 0
                queue[tail++] = startIdx
                visited[startIdx] = true

                while (head < tail) {
                    val cur = queue[head++]
                    val cx = cur % w
                    val cy = cur / w
                    if (cx > 0) {
                        val n = cur - 1
                        if (mask[n] && !visited[n]) { visited[n] = true; queue[tail++] = n }
                    }
                    if (cx < w - 1) {
                        val n = cur + 1
                        if (mask[n] && !visited[n]) { visited[n] = true; queue[tail++] = n }
                    }
                    if (cy > 0) {
                        val n = cur - w
                        if (mask[n] && !visited[n]) { visited[n] = true; queue[tail++] = n }
                    }
                    if (cy < h - 1) {
                        val n = cur + w
                        if (mask[n] && !visited[n]) { visited[n] = true; queue[tail++] = n }
                    }
                }

                if (tail > bestSize) {
                    bestSize = tail
                    bestComponent = queue.copyOf(tail)
                }
            }
        }

        val compArea = bestSize.toFloat() / (w * h)
        if (compArea < 0.14f || compArea > 0.96f) return null

        // Mark best component & extract boundary points
        val inBest = BooleanArray(w * h)
        for (idx in bestComponent) inBest[idx] = true

        // Collect outermost extreme points for TL (min x+y), TR (max x-y), BR (max x+y), BL (min x-y)
        var tlX = w; var tlY = h; var minSum = Int.MAX_VALUE
        var brX = 0; var brY = 0; var maxSum = Int.MIN_VALUE
        var trX = 0; var trY = h; var maxDiff = Int.MIN_VALUE
        var blX = w; var blY = 0; var minDiff = Int.MAX_VALUE

        for (idx in bestComponent) {
            val x = idx % w
            val y = idx / w
            val sum = x + y
            val diff = x - y
            if (sum < minSum) { minSum = sum; tlX = x; tlY = y }
            if (sum > maxSum) { maxSum = sum; brX = x; brY = y }
            if (diff > maxDiff) { maxDiff = diff; trX = x; trY = y }
            if (diff < minDiff) { minDiff = diff; blX = x; blY = y }
        }

        // Refine corners by fitting straight lines along the 4 edges of the component
        val refined = refineQuadWithEdgeLines(inBest, w, h, tlX, tlY, trX, trY, brX, brY, blX, blY)
        val candidate = refined ?: QuadCorners(
            topLeft = PointF(tlX.toFloat() / w, tlY.toFloat() / h),
            topRight = PointF(trX.toFloat() / w, trY.toFloat() / h),
            bottomRight = PointF(brX.toFloat() / w, brY.toFloat() / h),
            bottomLeft = PointF(blX.toFloat() / w, blY.toFloat() / h),
            confidence = 0.7f
        )

        return if (isValidDocumentQuad(candidate)) {
            candidate.copy(confidence = ((centerMean - borderMean) / 90f).coerceIn(0.55f, 0.95f))
        } else {
            null
        }
    }

    /**
     * Fits 4 straight boundary lines to the outer edge pixels of the blob and intersects them
     * to recover crisp corners even when a finger slightly covers a corner or the page curves.
     */
    private fun refineQuadWithEdgeLines(
        mask: BooleanArray,
        w: Int,
        h: Int,
        tlX: Int, tlY: Int,
        trX: Int, trY: Int,
        brX: Int, brY: Int,
        blX: Int, blY: Int
    ): QuadCorners? {
        val topPts = mutableListOf<PointF>()
        val botPts = mutableListOf<PointF>()
        val leftPts = mutableListOf<PointF>()
        val rightPts = mutableListOf<PointF>()

        val xMin = min(tlX, blX)
        val xMax = max(trX, brX)
        val yMin = min(tlY, trY)
        val yMax = max(blY, brY)

        val xMargin = ((xMax - xMin) * 0.14f).toInt()
        val yMargin = ((yMax - yMin) * 0.14f).toInt()

        // Scan columns for top & bottom edges (middle 72% avoids corner noise)
        for (x in (xMin + xMargin).coerceAtLeast(1) until (xMax - xMargin).coerceAtMost(w - 1) step 2) {
            for (y in 0 until h) {
                if (mask[y * w + x]) {
                    topPts.add(PointF(x.toFloat(), y.toFloat()))
                    break
                }
            }
            for (y in h - 1 downTo 0) {
                if (mask[y * w + x]) {
                    botPts.add(PointF(x.toFloat(), y.toFloat()))
                    break
                }
            }
        }

        // Scan rows for left & right edges
        for (y in (yMin + yMargin).coerceAtLeast(1) until (yMax - yMargin).coerceAtMost(h - 1) step 2) {
            val row = y * w
            for (x in 0 until w) {
                if (mask[row + x]) {
                    leftPts.add(PointF(x.toFloat(), y.toFloat()))
                    break
                }
            }
            for (x in w - 1 downTo 0) {
                if (mask[row + x]) {
                    rightPts.add(PointF(x.toFloat(), y.toFloat()))
                    break
                }
            }
        }

        val topLine = fitRobustLineYofX(topPts) ?: return null
        val botLine = fitRobustLineYofX(botPts) ?: return null
        val leftLine = fitRobustLineXofY(leftPts) ?: return null
        val rightLine = fitRobustLineXofY(rightPts) ?: return null

        val pTL = intersectHV(topLine, leftLine) ?: return null
        val pTR = intersectHV(topLine, rightLine) ?: return null
        val pBR = intersectHV(botLine, rightLine) ?: return null
        val pBL = intersectHV(botLine, leftLine) ?: return null

        fun norm(p: PointF) = PointF(
            (p.x / w).coerceIn(0.01f, 0.99f),
            (p.y / h).coerceIn(0.01f, 0.99f)
        )

        val quad = QuadCorners(norm(pTL), norm(pTR), norm(pBR), norm(pBL), 0.85f)
        return if (isValidDocumentQuad(quad)) quad else null
    }

    private fun detectBySobelBoundaries(luma: IntArray, w: Int, h: Int): QuadCorners? {
        // Compute Sobel gradient magnitude
        val mag = IntArray(w * h)
        var maxMag = 1
        for (y in 1 until h - 1) {
            val row = y * w
            val up = (y - 1) * w
            val down = (y + 1) * w
            for (x in 1 until w - 1) {
                val gx = -luma[up + x - 1] + luma[up + x + 1] -
                    2 * luma[row + x - 1] + 2 * luma[row + x + 1] -
                    luma[down + x - 1] + luma[down + x + 1]
                val gy = -luma[up + x - 1] - 2 * luma[up + x] - luma[up + x + 1] +
                    luma[down + x - 1] + 2 * luma[down + x] + luma[down + x + 1]
                val m = abs(gx) + abs(gy)
                mag[row + x] = m
                if (m > maxMag) maxMag = m
            }
        }

        val edgeThresh = (maxMag * 0.22f).toInt().coerceIn(55, 220)
        val topPts = mutableListOf<PointF>()
        val botPts = mutableListOf<PointF>()
        val leftPts = mutableListOf<PointF>()
        val rightPts = mutableListOf<PointF>()

        // Scan inward from 4 outer sides to find first strong document border edge
        for (x in (w / 6) until (w * 5 / 6) step 3) {
            for (y in 3 until h / 2) {
                if (mag[y * w + x] >= edgeThresh) { topPts.add(PointF(x.toFloat(), y.toFloat())); break }
            }
            for (y in h - 4 downTo h / 2) {
                if (mag[y * w + x] >= edgeThresh) { botPts.add(PointF(x.toFloat(), y.toFloat())); break }
            }
        }
        for (y in (h / 6) until (h * 5 / 6) step 3) {
            val row = y * w
            for (x in 3 until w / 2) {
                if (mag[row + x] >= edgeThresh) { leftPts.add(PointF(x.toFloat(), y.toFloat())); break }
            }
            for (x in w - 4 downTo w / 2) {
                if (mag[row + x] >= edgeThresh) { rightPts.add(PointF(x.toFloat(), y.toFloat())); break }
            }
        }

        val topLine = fitRobustLineYofX(topPts) ?: return null
        val botLine = fitRobustLineYofX(botPts) ?: return null
        val leftLine = fitRobustLineXofY(leftPts) ?: return null
        val rightLine = fitRobustLineXofY(rightPts) ?: return null

        val pTL = intersectHV(topLine, leftLine) ?: return null
        val pTR = intersectHV(topLine, rightLine) ?: return null
        val pBR = intersectHV(botLine, rightLine) ?: return null
        val pBL = intersectHV(botLine, leftLine) ?: return null

        fun norm(p: PointF) = PointF(
            (p.x / w).coerceIn(0.01f, 0.99f),
            (p.y / h).coerceIn(0.01f, 0.99f)
        )

        val quad = QuadCorners(norm(pTL), norm(pTR), norm(pBR), norm(pBL), 0.6f)
        return if (isValidDocumentQuad(quad)) quad else null
    }

    // Line y = a*x + b fitted robustly (2-pass IRLS rejecting outliers like fingers or shadows)
    private fun fitRobustLineYofX(pts: List<PointF>): Pair<Float, Float>? {
        if (pts.size < 6) return null
        var active = pts
        var slope = 0f
        var intercept = 0f
        repeat(2) {
            if (active.size < 4) return null
            val meanX = active.sumOf { it.x.toDouble() }.toFloat() / active.size
            val meanY = active.sumOf { it.y.toDouble() }.toFloat() / active.size
            var num = 0f
            var den = 0f
            for (p in active) {
                val dx = p.x - meanX
                num += dx * (p.y - meanY)
                den += dx * dx
            }
            if (abs(den) < 1e-4f) return null
            slope = (num / den).coerceIn(-0.6f, 0.6f)
            intercept = meanY - slope * meanX

            val residuals = active.map { abs(it.y - (slope * it.x + intercept)) }.sorted()
            val medianErr = residuals[residuals.size / 2].coerceAtLeast(3f)
            active = active.filter { abs(it.y - (slope * it.x + intercept)) <= medianErr * 2.2f }
        }
        return Pair(slope, intercept)
    }

    // Line x = a*y + b fitted robustly
    private fun fitRobustLineXofY(pts: List<PointF>): Pair<Float, Float>? {
        if (pts.size < 6) return null
        var active = pts
        var slope = 0f
        var intercept = 0f
        repeat(2) {
            if (active.size < 4) return null
            val meanY = active.sumOf { it.y.toDouble() }.toFloat() / active.size
            val meanX = active.sumOf { it.x.toDouble() }.toFloat() / active.size
            var num = 0f
            var den = 0f
            for (p in active) {
                val dy = p.y - meanY
                num += dy * (p.x - meanX)
                den += dy * dy
            }
            if (abs(den) < 1e-4f) return null
            slope = (num / den).coerceIn(-0.6f, 0.6f)
            intercept = meanX - slope * meanY

            val residuals = active.map { abs(it.x - (slope * it.y + intercept)) }.sorted()
            val medianErr = residuals[residuals.size / 2].coerceAtLeast(3f)
            active = active.filter { abs(it.x - (slope * it.y + intercept)) <= medianErr * 2.2f }
        }
        return Pair(slope, intercept)
    }

    // Intersect horizontal line (y = a1*x + b1) with vertical line (x = a2*y + b2)
    private fun intersectHV(hLine: Pair<Float, Float>, vLine: Pair<Float, Float>): PointF? {
        val (a1, b1) = hLine
        val (a2, b2) = vLine
        val denom = 1f - a1 * a2
        if (abs(denom) < 1e-4f) return null
        val x = (a2 * b1 + b2) / denom
        val y = a1 * x + b1
        return PointF(x, y)
    }

    fun isValidDocumentQuad(q: QuadCorners): Boolean {
        val pts = q.asList()
        // 1. Shoelace area check (in normalized [0..1]^2 space)
        var area2 = 0f
        for (i in 0 until 4) {
            val p1 = pts[i]
            val p2 = pts[(i + 1) % 4]
            area2 += (p1.x * p2.y - p2.x * p1.y)
        }
        val area = abs(area2) * 0.5f
        if (area < 0.12f || area > 0.99f) return false

        // 2. Convexity & corner angle check (every corner must be between 48° and 132°)
        var sign = 0f
        for (i in 0 until 4) {
            val prev = pts[(i + 3) % 4]
            val curr = pts[i]
            val next = pts[(i + 1) % 4]
            val v1x = prev.x - curr.x
            val v1y = prev.y - curr.y
            val v2x = next.x - curr.x
            val v2y = next.y - curr.y
            val cross = v1x * v2y - v1y * v2x
            if (abs(cross) < 1e-5f) return false
            if (sign == 0f) sign = cross else if (sign * cross < 0f) return false

            val len1 = hypot(v1x, v1y)
            val len2 = hypot(v2x, v2y)
            if (len1 < 0.15f || len2 < 0.15f) return false
            val cosAng = ((v1x * v2x + v1y * v2y) / (len1 * len2)).coerceIn(-1f, 1f)
            val deg = Math.toDegrees(acos(cosAng.toDouble()))
            if (deg < 48.0 || deg > 132.0) return false
        }
        return true
    }

    /**
     * Computes clean non-distorted output dimensions for perspective warp from normalized corners.
     */
    fun computeRectifiedSize(srcW: Int, srcH: Int, q: QuadCorners, maxDim: Int = 1680): Pair<Int, Int> {
        val wTop = hypot((q.topRight.x - q.topLeft.x) * srcW, (q.topRight.y - q.topLeft.y) * srcH)
        val wBot = hypot((q.bottomRight.x - q.bottomLeft.x) * srcW, (q.bottomRight.y - q.bottomLeft.y) * srcH)
        val hLeft = hypot((q.bottomLeft.x - q.topLeft.x) * srcW, (q.bottomLeft.y - q.topLeft.y) * srcH)
        val hRight = hypot((q.bottomRight.x - q.topRight.x) * srcW, (q.bottomRight.y - q.topRight.y) * srcH)

        var outW = max(wTop, wBot)
        var outH = max(hLeft, hRight)
        val scale = (maxDim / max(outW, outH).coerceAtLeast(1f)).coerceAtMost(1f)
        outW = (outW * scale).coerceIn(300f, maxDim.toFloat())
        outH = (outH * scale).coerceIn(300f, maxDim.toFloat())
        return Pair(outW.roundToInt(), outH.roundToInt())
    }
}
