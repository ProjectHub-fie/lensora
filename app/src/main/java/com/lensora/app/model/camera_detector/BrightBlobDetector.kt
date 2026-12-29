package com.lensora.app.model.camera_detector

import kotlin.math.PI
import kotlin.math.sqrt

/** Tuning parameters for the optical lens-reflection detector. */
data class OpticalParams(
    val minBrightness: Int = 185,
    val minAreaRatio: Float = 0.00008f,
    val maxAreaRatio: Float = 0.06f,
    val minCircularity: Float = 0.6f,
    val minFillRatio: Float = 0.4f
)

/** A lens-like reflection candidate in normalized image coordinates. */
data class LensCandidate(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val centerX: Float,
    val centerY: Float,
    val radius: Float,
    val areaPx: Int,
    val circularity: Float,
    val fillRatio: Float,
    val meanBrightness: Float,
    val score: Float
)

/**
 * Bright circular reflection candidate detector.
 *
 * Pipeline:
 *  1. Adaptive (Otsu) brightness threshold over the grayscale frame.
 *  2. Connected-component labelling of bright regions.
 *  3. Geometric filtering: size bounds, circularity (4*pi*A/P^2), fill ratio.
 *  4. Heuristic confidence score combining brightness, circularity and fill ratio.
 *
 * A candidate is only a visual hint - it never proves a hidden camera exists.
 */
class BrightBlobDetector(private val params: OpticalParams = OpticalParams()) {

    fun detect(gray: ByteArray, width: Int, height: Int): List<LensCandidate> {
        val size = width * height
        if (size == 0 || gray.size < size) return emptyList()
        val threshold = otsuThreshold(gray).coerceAtLeast(params.minBrightness)
        val mask = ByteArray(size)
        for (i in 0 until size) {
            if ((gray[i].toInt() and 0xFF) >= threshold) mask[i] = 1
        }
        val blobs = BlobOps.label(mask, gray, width, height)
        val minArea = (params.minAreaRatio * size).coerceAtLeast(2f)
        val maxArea = params.maxAreaRatio * size
        val minDim = minOf(width, height).toFloat()
        val fourPi = (4f * PI.toFloat())

        val out = ArrayList<LensCandidate>()
        for (b in blobs) {
            if (b.area < minArea || b.area > maxArea) continue
            val circularity = radialCompactness(mask, width, height, b)
            val bboxArea = (b.width * b.height).toFloat()
            val fillRatio = if (bboxArea > 0f) b.area / bboxArea else 0f
            if (circularity < params.minCircularity) continue
            if (fillRatio < params.minFillRatio) continue

            val brightness = (b.meanIntensity / 255f).coerceIn(0f, 1f)
            val score = (0.5f * brightness + 0.3f * circularity.coerceIn(0f, 1f) +
                0.2f * fillRatio.coerceIn(0f, 1f)).coerceIn(0f, 1f)
            val radius = sqrt(b.area / PI.toFloat()) / minDim

            out.add(
                LensCandidate(
                    left = b.minX / width.toFloat(),
                    top = b.minY / height.toFloat(),
                    right = (b.maxX + 1).coerceAtMost(width) / width.toFloat(),
                    bottom = (b.maxY + 1).coerceAtMost(height) / height.toFloat(),
                    centerX = b.cx / width.toFloat(),
                    centerY = b.cy / height.toFloat(),
                    radius = radius,
                    areaPx = b.area,
                    circularity = circularity,
                    fillRatio = fillRatio,
                    meanBrightness = b.meanIntensity,
                    score = score
                )
            )
        }
        return out.sortedByDescending { it.score }
    }

    /**
     * Compactness measured by radial distance standard deviation. A perfect
     * circle has constant radial distance (ratio -> 1); thin or elongated
     * shapes have high variance (ratio -> low). Robust for small blobs where
     * perimeter-based circularity is distorted by pixel discretisation.
     */
    private fun radialCompactness(mask: ByteArray, width: Int, height: Int, b: Blob): Float {
        var sum = 0.0
        var sumSq = 0.0
        val cx = b.cx
        val cy = b.cy
        for (y in b.minY..b.maxY) {
            for (x in b.minX..b.maxX) {
                if (mask[y * width + x].toInt() == 1) {
                    val dx = x - cx
                    val dy = y - cy
                    val d = kotlin.math.sqrt(dx * dx + dy * dy).toDouble()
                    sum += d
                    sumSq += d * d
                }
            }
        }
        if (b.area == 0) return 0f
        val mean = sum / b.area
        if (mean <= 1e-6) return 1f
        val variance = (sumSq / b.area - mean * mean).coerceAtLeast(0.0)
        val std = kotlin.math.sqrt(variance)
        return (1.0 - std / mean).toFloat().coerceIn(0f, 1f)
    }

    /** Otsu's method: threshold minimizing within-class variance. */
    fun otsuThreshold(gray: ByteArray): Int {
        if (gray.isEmpty()) return 128
        val hist = IntArray(256)
        for (v in gray) hist[v.toInt() and 0xFF]++
        val total = gray.size
        var sum = 0L
        for (t in 0 until 256) sum += t.toLong() * hist[t]
        var sumB = 0L
        var wB = 0
        var best = 0
        var bestVariance = -1.0
        for (t in 0 until 256) {
            wB += hist[t]
            if (wB == 0 || wB == total) continue
            val wF = total - wB
            sumB += t.toLong() * hist[t]
            val mB = sumB.toDouble() / wB
            val mF = (sum - sumB).toDouble() / wF
            val variance = wB.toDouble() * wF.toDouble() * (mB - mF) * (mB - mF)
            if (variance > bestVariance) {
                bestVariance = variance
                best = t
            }
        }
        return best
    }
}
