package com.lensora.app.model.camera_detector

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Ring statistics around a candidate: contrast plus dark/bright surround fractions. */
internal data class RingStats(val contrast: Float, val darkFraction: Float, val brightFraction: Float)

/**
 * Real, frame-derived measurements shared by the optical detectors.
 * Everything here operates on the actual pixel data; nothing is synthesised.
 */
internal object FrameStats {

    fun integralImage(gray: ByteArray, width: Int, height: Int): LongArray {
        val stride = width + 1
        val integral = LongArray(stride * (height + 1))
        for (y in 0 until height) {
            var rowSum = 0L
            val srcRow = y * width
            val dstRow = (y + 1) * stride
            val prevRow = y * stride
            for (x in 0 until width) {
                rowSum += gray[srcRow + x].toInt() and 0xFF
                integral[dstRow + x + 1] = integral[prevRow + x + 1] + rowSum
            }
        }
        return integral
    }

    fun boxMean(
        integral: LongArray,
        width: Int,
        height: Int,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int
    ): Double {
        val stride = width + 1
        val xa = x0.coerceIn(0, width - 1)
        val ya = y0.coerceIn(0, height - 1)
        val xb = x1.coerceIn(0, width - 1)
        val yb = y1.coerceIn(0, height - 1)
        val sum = integral[(yb + 1) * stride + (xb + 1)] -
            integral[ya * stride + (xb + 1)] -
            integral[(yb + 1) * stride + xa] +
            integral[ya * stride + xa]
        val count = ((xb - xa + 1) * (yb - ya + 1)).coerceAtLeast(1)
        return sum.toDouble() / count
    }

    fun stdDev(gray: ByteArray, size: Int, mean: Float): Double {
        if (size <= 0) return 0.0
        var acc = 0.0
        for (i in 0 until size) {
            val d = (gray[i].toInt() and 0xFF) - mean
            acc += d * d
        }
        return sqrt(acc / size)
    }

    fun meanInBox(
        gray: ByteArray,
        width: Int,
        minX: Int,
        minY: Int,
        maxX: Int,
        maxY: Int,
        includeOnly: ByteArray? = null
    ): Float {
        var sum = 0.0
        var count = 0
        for (y in minY..maxY) {
            val row = y * width
            for (x in minX..maxX) {
                if (includeOnly != null && includeOnly[row + x].toInt() == 0) continue
                sum += gray[row + x].toInt() and 0xFF
                count++
            }
        }
        return if (count == 0) 0f else (sum / count).toFloat()
    }

    fun ringStats(
        gray: ByteArray,
        width: Int,
        height: Int,
        minX: Int,
        minY: Int,
        maxX: Int,
        maxY: Int,
        pad: Int,
        blobMean: Float
    ): RingStats {
        var sum = 0.0
        var count = 0
        var dark = 0
        var bright = 0
        val x0 = max(0, minX - pad)
        val y0 = max(0, minY - pad)
        val x1 = min(width - 1, maxX + pad)
        val y1 = min(height - 1, maxY + pad)
        for (y in y0..y1) {
            for (x in x0..x1) {
                if (x in minX..maxX && y in minY..maxY) continue
                val v = gray[y * width + x].toInt() and 0xFF
                sum += v
                count++
                if (v < blobMean - 25f) dark++
                if (v > blobMean + 25f) bright++
            }
        }
        if (count == 0) return RingStats(0f, 0f, 0f)
        val ringMean = (sum / count).toFloat()
        return RingStats(
            contrast = blobMean - ringMean,
            darkFraction = dark.toFloat() / count,
            brightFraction = bright.toFloat() / count
        )
    }

    /**
     * Mean gradient magnitude on the real boundary of [blob] (mask pixels with
     * a background 4-neighbour). Sampling the bounding-box border instead would
     * miss the actual contour of a circular shape.
     */
    fun boundaryEdgeStrength(
        gray: ByteArray,
        mask: ByteArray,
        width: Int,
        height: Int,
        blob: Blob
    ): Float {
        var total = 0.0
        var count = 0
        for (y in blob.minY..blob.maxY) {
            for (x in blob.minX..blob.maxX) {
                val i = y * width + x
                if (mask[i].toInt() != 1) continue
                val isBoundary =
                    (x == 0 || mask[i - 1].toInt() == 0) ||
                        (x == width - 1 || mask[i + 1].toInt() == 0) ||
                        (y == 0 || mask[i - width].toInt() == 0) ||
                        (y == height - 1 || mask[i + width].toInt() == 0)
                if (!isBoundary) continue
                val xl = if (x > 0) gray[i - 1].toInt() and 0xFF else gray[i].toInt() and 0xFF
                val xr = if (x < width - 1) gray[i + 1].toInt() and 0xFF else gray[i].toInt() and 0xFF
                val yt = if (y > 0) gray[i - width].toInt() and 0xFF else gray[i].toInt() and 0xFF
                val yb = if (y < height - 1) gray[i + width].toInt() and 0xFF else gray[i].toInt() and 0xFF
                total += (abs(xr - xl) + abs(yb - yt)) / 2.0
                count++
            }
        }
        return if (count == 0) 0f else (total / count).toFloat()
    }

    /**
     * Compactness measured by radial distance standard deviation. A perfect
     * circle has constant radial distance (ratio -> 1); thin or elongated
     * shapes have high variance (ratio -> low).
     */
    fun radialCompactness(mask: ByteArray, width: Int, blob: Blob): Float {
        var sum = 0.0
        var sumSq = 0.0
        val cx = blob.cx
        val cy = blob.cy
        for (y in blob.minY..blob.maxY) {
            for (x in blob.minX..blob.maxX) {
                if (mask[y * width + x].toInt() == 1) {
                    val dx = x - cx
                    val dy = y - cy
                    val d = sqrt((dx * dx + dy * dy).toDouble())
                    sum += d
                    sumSq += d * d
                }
            }
        }
        if (blob.area == 0) return 0f
        val mean = sum / blob.area
        if (mean <= 1e-6) return 1f
        val variance = (sumSq / blob.area - mean * mean).coerceAtLeast(0.0)
        val std = sqrt(variance)
        return (1.0 - std / mean).toFloat().coerceIn(0f, 1f)
    }

    fun saturationAt(rgb: IntArray, width: Int, x: Int, y: Int): Float {
        val idx = y * width + x
        if (idx !in rgb.indices) return 0f
        val c = rgb[idx]
        val r = (c shr 16) and 0xFF
        val g = (c shr 8) and 0xFF
        val b = c and 0xFF
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        return if (maxC == 0) 0f else (maxC - minC).toFloat() / maxC
    }
}
